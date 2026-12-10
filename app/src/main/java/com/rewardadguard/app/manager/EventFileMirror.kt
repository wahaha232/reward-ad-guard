package com.rewardadguard.app.manager

import android.util.Log
import com.rewardadguard.app.data.EventRecord
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Copies every guard event, as it is written to the database, into one CSV
 * file per day under the app's external files dir:
 * `/sdcard/Android/data/com.rewardadguard.app/files/guard_logs/guard_yyyyMMdd.csv`.
 *
 * Why (2026-12-10): the database keeps only the newest [AppSettings.maxLogEvents]
 * rows (500) and the UI can only hand an export to share targets (LINE, Drive,
 * Gmail), so an escaped redirect from the morning was already gone by the
 * afternoon. These files need no permission, survive the trim, and can be read
 * with `adb pull`. Files older than [retentionDays] are deleted.
 *
 * Called only from the logger's single writer coroutine, so writes never race.
 */
class EventFileMirror(
    private val dirProvider: () -> File?,
    private val retentionDays: Int = RETENTION_DAYS,
    private val clock: () -> Long = System::currentTimeMillis
) {

    private var lastPruneDay: String? = null

    fun append(record: EventRecord) {
        val dir = runCatching { dirProvider() }.getOrNull() ?: return
        try {
            if (!dir.exists() && !dir.mkdirs()) return
            val day = dayOf(record.timestamp)
            val file = File(dir, "$PREFIX$day$SUFFIX")
            val isNew = !file.exists()
            file.appendText(
                (if (isNew) HEADER + "\n" else "") + line(record) + "\n",
                Charsets.UTF_8
            )
            val today = dayOf(clock())
            if (lastPruneDay != today) {
                lastPruneDay = today
                prune(dir)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "mirror write failed", t)
        }
    }

    /** Deletes this mirror's files older than [retentionDays]; other files stay. */
    fun prune(dir: File) {
        val oldestKept = dayOf(clock() - (retentionDays - 1).coerceAtLeast(0) * DAY_MILLIS)
        dir.listFiles()?.forEach { f ->
            val day = dayFromName(f.name) ?: return@forEach
            if (day < oldestKept) f.delete()
        }
    }

    companion object {
        private const val TAG = "EventFileMirror"
        const val DIR_NAME = "guard_logs"
        const val RETENTION_DAYS = 7
        private const val PREFIX = "guard_"
        private const val SUFFIX = ".csv"
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000

        const val HEADER =
            "timestamp,sessionId,eventType,category,sourcePackage,destinationPackage," +
                "detectionMethod,action,result,message,error"

        fun dayOf(millis: Long): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(millis))

        fun dayFromName(name: String): String? {
            if (!name.startsWith(PREFIX) || !name.endsWith(SUFFIX)) return null
            val day = name.removePrefix(PREFIX).removeSuffix(SUFFIX)
            return day.takeIf { it.length == 8 && it.all(Char::isDigit) }
        }

        fun line(e: EventRecord): String = listOf(
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(e.timestamp)),
            e.sessionId,
            e.eventType,
            e.category,
            e.sourcePackage.orEmpty(),
            e.destinationPackage.orEmpty(),
            e.detectionMethod.orEmpty(),
            e.action.orEmpty(),
            e.result.orEmpty(),
            e.message.orEmpty(),
            e.error.orEmpty()
        ).joinToString(",") { csv(it) }

        /** RFC 4180 quoting; one event stays one line (newlines become spaces). */
        fun csv(value: String): String {
            if (value.isEmpty()) return ""
            val flat = value.replace('\r', ' ').replace('\n', ' ')
            val needsQuotes = flat.any { it == ',' || it == '"' }
            return if (needsQuotes) "\"" + flat.replace("\"", "\"\"") + "\"" else flat
        }
    }
}
