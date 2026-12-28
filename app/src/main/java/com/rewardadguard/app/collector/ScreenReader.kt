package com.rewardadguard.app.collector

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** A screenshot plus how long taking it took, or why it failed. */
data class ScreenCapture(val bitmap: Bitmap?, val elapsedMillis: Long, val error: String?)

/** A [Snapshot] together with the pixels it came from (debug entry point only). */
data class ScreenReading(val snapshot: Snapshot, val bitmap: Bitmap?)

/**
 * A reading with the corner template results the ad handler needs. The caller
 * owns [bitmap] and must close this object, which recycles it.
 */
class ScreenAnalysis(
    val snapshot: Snapshot,
    val bitmap: Bitmap?,
    val corners: List<GlyphHit>,
    val backArrow: GlyphHit?
) : java.io.Closeable {
    private var closed = false

    /** Safe to call more than once (afterReward closes early, then in finally). */
    override fun close() {
        if (closed) return
        closed = true
        bitmap?.recycle()
    }
}

/**
 * Reads the current screen into a [Snapshot].
 *
 * Two sources, in this order:
 *  1. the accessibility node tree - BitWalk is Flutter and exposes semantics, so
 *     "可兌換 50 個印章" is readable without waiting for the screen to settle;
 *  2. ML Kit Chinese OCR on a screenshot, as a fallback for ad SDKs that draw
 *     their text into a canvas/WebView where no node exists.
 *
 * Heavy work (a screenshot binder call plus OCR) happens only when the
 * collector asks for it. Nothing here is wired into `onAccessibilityEvent`; the
 * plan's "cheap callbacks" rule still holds.
 *
 * OCR is Android 11+ only (`AccessibilityService.takeScreenshot`). On older
 * devices the node tree is used alone and [isOcrSupported] stays false, which
 * the UI is expected to surface as "此裝置不支援 OCR".
 */
class ScreenReader(private val service: AccessibilityService) {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private var recognizerCreated = false

    /**
     * Delivers screenshot callbacks off the main looper: `onSuccess` copies a
     * full-screen hardware buffer into an ARGB bitmap (~10+ MB), which is far
     * too heavy to do on the service's main thread on every ad frame.
     */
    private val screenshotPool: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "collector-screenshot").apply { isDaemon = true }
        }
    }
    private var screenshotPoolCreated = false

    /** Loaded once: decoding the three template PNGs per ad frame would be waste. */
    private val cornerDetector by lazy { CornerGlyphDetector(service) }

    @Volatile
    private var lastScreenshotAt = -1L

    fun isOcrSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /**
     * Reads the screen. The caller owns the returned bitmap in [ScreenReading];
     * [read] is the convenience wrapper that recycles it.
     */
    suspend fun readDetailed(
        foregroundPackage: String? = null,
        foregroundActivity: String? = null,
        includeOcr: Boolean = true
    ): ScreenReading {
        val capture = if (includeOcr && isOcrSupported()) captureScreen() else null
        val bitmap = capture?.bitmap
        // Ownership: this function holds the screenshot until it returns it in
        // the ScreenReading; any failure or cancellation on the way recycles it
        // (2026-11-23 review: a node-tree exception or a cancelled OCR leaked
        // a full-screen bitmap, ~13 MB).
        try {
            return buildReading(capture, bitmap, foregroundPackage, foregroundActivity, includeOcr)
        } catch (t: Throwable) {
            bitmap?.recycle()
            throw t
        }
    }

    private suspend fun buildReading(
        capture: ScreenCapture?,
        bitmap: Bitmap?,
        foregroundPackage: String?,
        foregroundActivity: String?,
        includeOcr: Boolean
    ): ScreenReading {
        val disabledNodes = ArrayList<Box>()
        val nodes = withContext(Dispatchers.Default) { collectNodeBoxes(disabledNodes) }

        var ocrBoxes: List<TextBox> = emptyList()
        var ocrMillis = 0L
        var ocrError = capture?.error
        if (includeOcr && !isOcrSupported()) {
            // The UI shows this verbatim, hence the zh-TW string: "this device
            // does not support OCR". The node tree still works.
            ocrError = "此裝置不支援 OCR（需要 Android 11 以上）"
        }
        if (bitmap != null) {
            val started = SystemClock.elapsedRealtime()
            try {
                ocrBoxes = withContext(Dispatchers.Default) { recognize(bitmap) }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                ocrError = "mlkit: ${t::class.java.simpleName}: ${t.message}"
            }
            ocrMillis = SystemClock.elapsedRealtime() - started
        }

        val metrics = service.resources.displayMetrics
        val width = bitmap?.width ?: metrics.widthPixels
        val height = bitmap?.height ?: metrics.heightPixels
        // The window actually on screen wins over the event-derived guess. On
        // 2026-11-12 a Back left LINE for HAHAGO without a window-state event,
        // the reported package stayed LINE, and the lottery wait pressed Back
        // and looked for X buttons on HAHAGO for four minutes.
        val rootPackage = runCatching { service.rootInActiveWindow?.packageName?.toString() }
            .getOrNull()
        val packageName = ForegroundResolver.packageName(rootPackage, foregroundPackage)
        val activityName = if (packageName == foregroundPackage) foregroundActivity else null

        if (bitmap != null && ocrBoxes.isNotEmpty()) {
            // Off unless the user switched on OCR calibration (2026-11-16).
            OcrCalibration.maybeSave(service, bitmap, ocrBoxes, packageName)
        }

        val snapshot = Snapshot(
            width = width,
            height = height,
            capturedAt = System.currentTimeMillis(),
            foregroundPackage = packageName,
            foregroundActivity = activityName,
            ocrSupported = isOcrSupported(),
            // The floating 暫停/停止 panel is ours, not the app's content.
            boxes = FloatingControls.withoutPanel(nodes + ocrBoxes),
            ocrMillis = ocrMillis,
            ocrError = ocrError,
            disabled = disabledNodes,
            // One coarse HSV sample per grid cell: enough to tell a grey done
            // button from an orange one without keeping another bitmap.
            shade = bitmap?.let { sampleShade(it) }
        )
        return ScreenReading(snapshot, bitmap)
    }

    /** Samples [bitmap] every [ShadeMap.DEFAULT_STEP] pixels, one screen row at a time. */
    private fun sampleShade(bitmap: Bitmap): ShadeMap {
        val step = ShadeMap.DEFAULT_STEP
        val width = bitmap.width
        val height = bitmap.height
        val columns = (width + step - 1) / step
        val rows = (height + step - 1) / step
        val saturation = ByteArray(columns * rows)
        val value = ByteArray(columns * rows)
        val rowPixels = IntArray(width)
        for (row in 0 until rows) {
            val y = minOf(row * step, height - 1)
            bitmap.getPixels(rowPixels, 0, width, 0, y, width, 1)
            for (column in 0 until columns) {
                val color = rowPixels[minOf(column * step, width - 1)]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF
                val hi = maxOf(r, maxOf(g, b))
                val lo = minOf(r, minOf(g, b))
                val hsvSaturation = if (hi == 0) 0.0 else (hi - lo).toDouble() / hi
                val index = row * columns + column
                saturation[index] = (hsvSaturation * 255.0).roundToInt().toByte()
                value[index] = hi.toByte()
            }
        }
        return ShadeMap(width, height, step, saturation, value)
    }

    /** [readDetailed] and frees the screenshot; use this on the production path. */
    suspend fun read(
        foregroundPackage: String? = null,
        foregroundActivity: String? = null,
        includeOcr: Boolean = true
    ): Snapshot {
        val reading = readDetailed(foregroundPackage, foregroundActivity, includeOcr)
        reading.bitmap?.recycle()
        return reading.snapshot
    }

    /**
     * A reading plus the corner template matches, for the ad handler.
     *
     * [backArrowRegion] is evaluated on the snapshot and, when it returns a box,
     * the install-card "←" template is searched there. The caller must close the
     * result; that recycles the screenshot.
     */
    suspend fun analyze(
        foregroundPackage: String? = null,
        foregroundActivity: String? = null,
        backArrowRegion: ((Snapshot) -> Box?)? = null
    ): ScreenAnalysis {
        val reading = readDetailed(foregroundPackage, foregroundActivity)
        val bitmap = reading.bitmap ?: return ScreenAnalysis(reading.snapshot, null, emptyList(), null)
        try {
            val corners = cornerDetector.find(bitmap)
            val region = backArrowRegion?.invoke(reading.snapshot)
            val back = region?.let { cornerDetector.findBackArrow(bitmap, it) }
            return ScreenAnalysis(reading.snapshot, bitmap, corners, back)
        } catch (t: Throwable) {
            bitmap.recycle()
            throw t
        }
    }

    /** The X of LINE 散步趣's event popup on a fresh screenshot, or null. */
    suspend fun findEventPopupClose(): GlyphHit? {
        val bitmap = captureScreen().bitmap ?: return null
        try {
            return withContext(Dispatchers.Default) { cornerDetector.findEventPopupClose(bitmap) }
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Takes one screenshot. Every failure path returns a capture with a null
     * bitmap and a readable [ScreenCapture.error] instead of throwing: an ad
     * screen is exactly where the system is allowed to say "not now" (rate
     * limit) and the collector must fall back to the node tree, not crash.
     */
    suspend fun captureScreen(): ScreenCapture {
        if (!isOcrSupported()) {
            return ScreenCapture(null, 0L, "takeScreenshot needs Android 11 (API 30)")
        }
        // Android accepts one accessibility screenshot per ~333 ms and answers
        // a faster request with ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT. Two
        // reads in a row (tab settle, then popup check) hit that on 2026-11-12:
        // the second reading had no OCR at all and BITWALK's 賺取 tab was
        // judged "no reward" on 12 nodes alone. Space requests out, and retry
        // once if the system still says too soon.
        ScreenshotPacing.waitMillis(lastScreenshotAt, SystemClock.elapsedRealtime()).let { wait ->
            if (wait > 0L) delay(wait)
        }
        var capture = captureOnce()
        if (capture.error?.contains("INTERVAL_TIME_SHORT") == true) {
            delay(ScreenshotPacing.MIN_INTERVAL_MILLIS)
            capture = captureOnce()
        }
        return capture
    }

    private suspend fun captureOnce(): ScreenCapture {
        lastScreenshotAt = SystemClock.elapsedRealtime()
        return withContext(Dispatchers.Main) {
            // The system normally reports a rate limit through onFailure, but a
            // callback that never arrives would freeze the whole run forever
            // (observed 2026-11-12: no events after the first snapshot). A hard
            // timeout turns that into a node-only reading the engine can use.
            withTimeoutOrNull(SCREENSHOT_TIMEOUT_MILLIS) {
                // A dimmed screen is a black overlay over everything: read the
                // app's own window instead (Android 14+).
                if (ScreenDimmer.isDimmed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    takeWindowScreenshot()
                } else {
                    takeScreenshotCompat()
                }
            } ?: ScreenCapture(
                bitmap = null,
                elapsedMillis = SCREENSHOT_TIMEOUT_MILLIS,
                error = "screenshot callback timed out after ${SCREENSHOT_TIMEOUT_MILLIS}ms"
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun takeScreenshotCompat(): ScreenCapture {
        val started = SystemClock.elapsedRealtime()
        screenshotPoolCreated = true
        val resumed = AtomicBoolean(false)
        return suspendCancellableCoroutine { continuation ->
            // After the 5-second timeout cancels this wait, a late onSuccess
            // still copies a full-screen bitmap (~13 MB). Nobody would ever
            // receive it, so it is recycled instead of leaked (review P2-9).
            continuation.invokeOnCancellation { resumed.set(true) }
            fun finish(capture: ScreenCapture) {
                if (resumed.compareAndSet(false, true)) {
                    continuation.resume(capture)
                } else {
                    capture.bitmap?.recycle()
                }
            }
            try {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotPool,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            val bitmap = try {
                                Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                    ?.copy(Bitmap.Config.ARGB_8888, false)
                            } catch (t: Throwable) {
                                null
                            } finally {
                                runCatching { result.hardwareBuffer.close() }
                            }
                            finish(
                                ScreenCapture(
                                    bitmap = bitmap,
                                    elapsedMillis = SystemClock.elapsedRealtime() - started,
                                    error = if (bitmap == null) "screenshot could not be copied to a bitmap" else null
                                )
                            )
                        }

                        override fun onFailure(errorCode: Int) {
                            finish(
                                ScreenCapture(
                                    bitmap = null,
                                    elapsedMillis = SystemClock.elapsedRealtime() - started,
                                    error = describeScreenshotError(errorCode)
                                )
                            )
                        }
                    }
                )
            } catch (t: Throwable) {
                finish(
                    ScreenCapture(
                        bitmap = null,
                        elapsedMillis = SystemClock.elapsedRealtime() - started,
                        error = "takeScreenshot failed: ${t::class.java.simpleName}: ${t.message}"
                    )
                )
            }
        }
    }

    /**
     * The active window only, drawn at its place on a black screen-sized
     * bitmap so every coordinate stays a screen coordinate. Other windows (a
     * system sheet over the app) are not in it; the node tree still is.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun takeWindowScreenshot(): ScreenCapture {
        val started = SystemClock.elapsedRealtime()
        val root = runCatching { service.rootInActiveWindow }.getOrNull()
            ?: return ScreenCapture(null, 0L, "window screenshot: no active window")
        val windowId = root.windowId
        val bounds = android.graphics.Rect().also { root.getBoundsInScreen(it) }
        screenshotPoolCreated = true
        val resumed = AtomicBoolean(false)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { resumed.set(true) }
            fun finish(capture: ScreenCapture) {
                if (resumed.compareAndSet(false, true)) continuation.resume(capture) else capture.bitmap?.recycle()
            }
            try {
                service.takeScreenshotOfWindow(
                    windowId,
                    screenshotPool,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            var window: Bitmap? = null
                            val bitmap = try {
                                window = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                    ?.copy(Bitmap.Config.ARGB_8888, false)
                                window?.let { placeOnScreen(it, bounds) }
                            } catch (t: Throwable) {
                                window?.recycle()
                                null
                            } finally {
                                runCatching { result.hardwareBuffer.close() }
                            }
                            finish(
                                ScreenCapture(
                                    bitmap = bitmap,
                                    elapsedMillis = SystemClock.elapsedRealtime() - started,
                                    error = if (bitmap == null) "window screenshot could not be copied" else null
                                )
                            )
                        }

                        override fun onFailure(errorCode: Int) {
                            finish(
                                ScreenCapture(
                                    bitmap = null,
                                    elapsedMillis = SystemClock.elapsedRealtime() - started,
                                    error = "window " + describeScreenshotError(errorCode)
                                )
                            )
                        }
                    }
                )
            } catch (t: Throwable) {
                finish(
                    ScreenCapture(
                        bitmap = null,
                        elapsedMillis = SystemClock.elapsedRealtime() - started,
                        error = "takeScreenshotOfWindow failed: ${t::class.java.simpleName}: ${t.message}"
                    )
                )
            }
        }
    }

    /** The window bitmap at [bounds] on a black screen-sized one; recycles the input when copied. */
    private fun placeOnScreen(window: Bitmap, bounds: android.graphics.Rect): Bitmap {
        val metrics = service.resources.displayMetrics
        val (w, h) = runCatching {
            val m = service.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
            m.width() to m.height()
        }.getOrDefault(metrics.widthPixels to metrics.heightPixels)
        if (bounds.left == 0 && bounds.top == 0 && window.width == w && window.height == h) return window
        val screen = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(screen).apply {
            drawColor(android.graphics.Color.BLACK)
            drawBitmap(window, bounds.left.toFloat(), bounds.top.toFloat(), null)
        }
        window.recycle()
        return screen
    }

    private fun describeScreenshotError(errorCode: Int): String = when (errorCode) {
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
            "ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT (system rate limit)"
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR ->
            "ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR"
        AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS ->
            "ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS"
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY ->
            "ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY"
        else -> "ERROR_TAKE_SCREENSHOT code=$errorCode"
    }

    /** ML Kit's known Traditional Chinese misreads ([OcrCorrections]). */
    private val corrections: List<Pair<String, String>> by lazy { OcrCorrections.load(service) }

    private suspend fun recognize(bitmap: Bitmap): List<TextBox> {
        recognizerCreated = true
        val image = InputImage.fromBitmap(bitmap, 0)
        val text = withTimeoutOrNull(OCR_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine<com.google.mlkit.vision.text.Text> { continuation ->
                recognizer.process(image)
                    .addOnSuccessListener { result -> continuation.resume(result) }
                    .addOnFailureListener { error -> continuation.resumeWith(Result.failure(error)) }
            }
        } ?: throw IllegalStateException("OCR timed out after ${OCR_TIMEOUT_MILLIS}ms")
        return text.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val rect = line.boundingBox ?: return@mapNotNull null
                val value = OcrCorrections.apply(line.text?.trim().orEmpty(), corrections)
                if (value.isEmpty()) return@mapNotNull null
                TextBox(value, Box(rect.left, rect.top, rect.right, rect.bottom), TextSource.OCR)
            }
        }
    }

    /** Walks the active window and turns visible labelled nodes into boxes. */
    private fun collectNodeBoxes(disabled: MutableList<Box>): List<TextBox> {
        val root = runCatching { service.rootInActiveWindow }.getOrNull() ?: return emptyList()
        val metrics = service.resources.displayMetrics
        val screenArea = metrics.widthPixels.toLong() * metrics.heightPixels
        val result = ArrayList<TextBox>(64)
        val seen = HashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        var visited = 0
        val rect = Rect()

        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            try {
                val visible = node.isVisibleToUser
                if (visible && !node.isEnabled && (node.isClickable || node.text != null)) {
                    node.getBoundsInScreen(rect)
                    if (rect.width() > 0 && rect.height() > 0 &&
                        rect.width().toLong() * rect.height() <= screenArea * MAX_NODE_AREA_RATIO
                    ) {
                        disabled.add(Box(rect.left, rect.top, rect.right, rect.bottom))
                    }
                }
                if (visible) {
                    val text = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                        ?: node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    if (!text.isNullOrEmpty()) {
                        node.getBoundsInScreen(rect)
                        val box = Box(rect.left, rect.top, rect.right, rect.bottom)
                        val area = box.area.toLong()
                        // Zero-size nodes are placeholders; near-full-screen
                        // nodes are containers whose text is already covered by
                        // their children, and their centre is not a tap target.
                        val usable = box.width > 0 && box.height > 0 &&
                            area <= screenArea * MAX_NODE_AREA_RATIO
                        if (usable && seen.add("$text|$box")) {
                            result.add(TextBox(text, box, TextSource.NODE))
                        }
                    }
                }
                for (index in 0 until node.childCount) {
                    runCatching { node.getChild(index) }.getOrNull()?.let { queue.addLast(it) }
                }
            } catch (t: Throwable) {
                // A window can disappear mid-walk; keep whatever was collected.
                continue
            }
        }
        return result
    }

    fun close() {
        if (recognizerCreated) runCatching { recognizer.close() }
        recognizerCreated = false
        if (screenshotPoolCreated) runCatching { screenshotPool.shutdownNow() }
        screenshotPoolCreated = false
    }

    companion object {
        /** Stops a hostile or enormous tree from taking seconds. */
        const val MAX_NODES = 1_500

        /** Containers covering most of the window are not text boxes. */
        const val MAX_NODE_AREA_RATIO = 0.9

        /** A screenshot callback must not hang a collection run. */
        const val SCREENSHOT_TIMEOUT_MILLIS = 5_000L

        /** ML Kit on a full screenshot is normally well under a second. */
        const val OCR_TIMEOUT_MILLIS = 15_000L
    }
}

/**
 * Spacing between accessibility screenshots. The platform rejects requests
 * closer than 333 ms (AccessibilityService.takeScreenshot); 350 ms leaves a
 * little room for clock jitter.
 */
object ScreenshotPacing {
    const val MIN_INTERVAL_MILLIS = 350L

    /** How long to wait before the next request; 0 when none was made yet. */
    fun waitMillis(lastAt: Long, now: Long): Long {
        if (lastAt < 0L) return 0L
        val since = now - lastAt
        return if (since >= MIN_INTERVAL_MILLIS || since < 0L) 0L else MIN_INTERVAL_MILLIS - since
    }
}

/** Which package a reading belongs to. */
object ForegroundResolver {
    /**
     * The active window's package when there is one, else the package the
     * accessibility events last reported. Events can miss a return to an app
     * that was already running; the window tree cannot.
     */
    fun packageName(rootPackage: String?, eventPackage: String?): String? =
        rootPackage?.trim()?.takeIf { it.isNotEmpty() } ?: eventPackage
}
