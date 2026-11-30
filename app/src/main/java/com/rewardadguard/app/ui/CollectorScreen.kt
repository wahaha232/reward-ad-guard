package com.rewardadguard.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rewardadguard.app.R
import com.rewardadguard.app.collector.AppProfile
import com.rewardadguard.app.collector.CollectorController
import com.rewardadguard.app.collector.CollectorLimits
import com.rewardadguard.app.collector.CollectorProfiles
import com.rewardadguard.app.collector.CustomApps
import kotlinx.coroutines.delay

/**
 * Phase 5's "自動收取" tab.
 *
 * The screen only edits options and calls [CollectorController]; the actual run
 * lives in the controller so rotating or leaving the app cannot kill a
 * collection that is already driving the phone.
 */
@Composable
fun CollectorScreen(
    state: CollectorController.State,
    serviceEnabled: Boolean,
    onStart: (List<AppProfile>, Int, Boolean) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onExport: () -> Unit,
    padding: PaddingValues
) {
    var selected by rememberSaveable { mutableStateOf(CollectorProfiles.default.map { it.key }.toSet()) }
    var unlimited by rememberSaveable { mutableStateOf(true) }
    var limitText by rememberSaveable { mutableStateOf("30") }
    // Off by default (2026-11-14): with it on by default the user pressed
    // 開始 twice and the runs only looked, which read as "nothing happens".
    var dryRun by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var showTelegram by remember { mutableStateOf(false) }
    var showAppList by remember { mutableStateOf(false) }
    // Recompose when the app list is edited (CollectorProfiles.all reads these).
    val hiddenApps by CustomApps.hidden.collectAsState()
    val customApps by CustomApps.custom.collectAsState()
    val profiles = remember(hiddenApps, customApps) { CollectorProfiles.all }

    // Ticks only while a run is active so 經過時間 means elapsed collection time,
    // not time since the screen was opened.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.running, state.startedAt) {
        while (state.running) {
            now = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val elapsedMillis = if (state.startedAt > 0L) {
        (now - state.startedAt).coerceAtLeast(0L)
    } else {
        0L
    }

    val context = LocalContext.current
    var calibration by remember { mutableStateOf(com.rewardadguard.app.collector.OcrCalibration.isEnabled(context)) }
    val dimmer = com.rewardadguard.app.collector.ScreenDimmer
    var screenOff by remember { mutableStateOf(dimmer.isEnabled(context)) }
    var showAllRecent by rememberSaveable { mutableStateOf(false) }

    val statusColor = when {
        state.paused -> Color(0xFFB26A00)
        state.running -> Color(0xFF1B7F3B)
        else -> MaterialTheme.colorScheme.secondary
    }
    val statusText = when {
        state.paused -> stringResource(R.string.collector_paused)
        state.running -> stringResource(R.string.collector_running)
        else -> stringResource(R.string.collector_idle)
    }

    // The whole tab scrolls cleanly with grouped cards and collapsible low-frequency sections.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 24.dp)
    ) {
        if (!serviceEnabled) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(
                    stringResource(R.string.collector_service_missing),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        // 1. Live status + key metrics + primary Start/Pause/Stop CTA at the top.
        SectionCard(
            title = stringResource(R.string.collector_title),
            subtitle = stringResource(R.string.collector_subtitle)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill(statusText, statusColor)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = state.appName ?: "已選 ${selected.size} 個 App",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = formatElapsed(elapsedMillis),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = state.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatTile(
                    label = stringResource(R.string.collector_reward_count),
                    value = state.rewards.toString(),
                    modifier = Modifier.weight(1f),
                    accent = Color(0xFF1B7F3B)
                )
                StatTile(
                    label = "廣告",
                    value = state.ads.toString(),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "點擊",
                    value = state.taps.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
            if (dryRun || state.dryRun) {
                Spacer(Modifier.height(8.dp))
                InlineWarning("⚠ 乾跑模式已開啟：只判斷不點擊，不會收到任何獎勵")
            }
            if (state.manual.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "需要手動收取（${state.manual.size}）",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleSmall
                )
                state.manual.forEach { line ->
                    Text("・$line", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (!state.running) {
                Button(
                    onClick = {
                        val chosen = profiles.filter { it.key in selected }
                        if (chosen.isEmpty()) {
                            error = "no_apps"
                            return@Button
                        }
                        error = null
                        val limit = if (unlimited) {
                            CollectorLimits.UNLIMITED
                        } else {
                            limitText.toIntOrNull()?.takeIf { it > 0 } ?: 30
                        }
                        onStart(chosen, limit, dryRun)
                    },
                    enabled = serviceEnabled,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.collector_start)) }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.paused) {
                        Button(onClick = onResume, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.collector_resume))
                        }
                    } else {
                        OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.collector_pause))
                        }
                    }
                    OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.collector_stop))
                    }
                }
            }
            if (error == "no_apps") {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.collector_no_apps),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // 2. App selection card.
        SectionCard(
            title = stringResource(R.string.collector_apps),
            subtitle = "已選擇 ${selected.size} 個目標 App"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val allKeys = profiles.filter { it.includeInAll }.map { it.key }.toSet()
                Checkbox(
                    checked = selected.containsAll(allKeys),
                    onCheckedChange = { checked ->
                        selected = if (checked) allKeys else emptySet()
                    }
                )
                Text(
                    stringResource(R.string.collector_all_apps, allKeys.size),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showAppList = true }) { Text("編輯清單") }
            }
            if (showAppList) AppListDialog(onDismiss = { showAppList = false })
            for (profile in profiles) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = profile.key in selected,
                        onCheckedChange = { checked ->
                            selected = if (checked) selected + profile.key else selected - profile.key
                        }
                    )
                    Text(profile.name, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${profile.rewardTerms.firstOrNull() ?: ""}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 3. Collapsible advanced options.
        val advancedSummary = buildList {
            add(if (unlimited) "不限數量" else "上限 ${limitText.ifEmpty { "30" }}")
            if (dryRun) add("⚠ 乾跑")
            if (screenOff) add("關螢幕")
            if (calibration) add("OCR校正")
        }.joinToString("・")
        ExpandableSectionCard(
            title = "進階收取選項",
            subtitle = advancedSummary,
            initiallyExpanded = dryRun
        ) {
            SwitchRow(
                title = stringResource(R.string.collector_unlimited),
                checked = unlimited,
                onCheckedChange = { unlimited = it }
            )
            if (!unlimited) {
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { limitText = it.filter(Char::isDigit).take(4) },
                    label = { Text(stringResource(R.string.collector_limit)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
            }
            SwitchRow(
                title = stringResource(R.string.collector_dry_run),
                description = "僅偵測畫面不實際點擊",
                checked = dryRun,
                onCheckedChange = { dryRun = it }
            )
            SwitchRow(
                title = "收取時關閉螢幕",
                description = if (dimmer.isSupported()) {
                    "開始 3 秒後變黑（仍在收取、不鎖定）；點螢幕或按音量鍵即亮"
                } else {
                    "需要 Android 14 以上"
                },
                checked = screenOff,
                enabled = dimmer.isSupported(),
                onCheckedChange = {
                    screenOff = it
                    dimmer.setEnabled(context, it)
                }
            )
            SwitchRow(
                title = "OCR 校正模式",
                description = "收取時保存截圖與辨識文字（每天最多 ${com.rewardadguard.app.collector.OcrCalibration.DAILY_LIMIT} 張，留 3 天）",
                checked = calibration,
                onCheckedChange = {
                    calibration = it
                    com.rewardadguard.app.collector.OcrCalibration.setEnabled(context, it)
                }
            )
        }

        // 4. Collapsible schedule / reminders / periodic scan.
        ExpandableSectionCard(
            title = "排程、重置提醒與定期掃描",
            subtitle = "自動排程時間、每日重置通知與餘量掃描"
        ) {
            ScheduleSection()
            Spacer(Modifier.height(10.dp))
            ReminderSection()
            Spacer(Modifier.height(10.dp))
            ScanSection()
        }

        // 5. Export & Telegram tools.
        SectionCard(
            title = "紀錄匯出與回報",
            subtitle = "正式版紀錄同時存於外部目錄，可直接匯出或透過 Telegram 傳送"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onExport,
                    enabled = !state.running,
                    modifier = Modifier.weight(1f)
                ) { Text("匯出最新紀錄", maxLines = 1) }
                OutlinedButton(
                    onClick = { showTelegram = true },
                    modifier = Modifier.weight(1f)
                ) { Text("Telegram 設定", maxLines = 1) }
            }
            if (showTelegram) TelegramSettingsDialog(onDismiss = { showTelegram = false })
        }

        // 6. Recent activity log.
        if (state.recent.isNotEmpty()) {
            SectionCard(
                title = stringResource(R.string.collector_recent),
                subtitle = "最近 ${state.recent.size} 筆即時動態"
            ) {
                val visible = if (showAllRecent) state.recent else state.recent.take(8)
                Column(Modifier.fillMaxWidth()) {
                    visible.forEach { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
                if (state.recent.size > 8) {
                    TextButton(
                        onClick = { showAllRecent = !showAllRecent },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(if (showAllRecent) "收合訊息" else "顯示全部 ${state.recent.size} 筆")
                    }
                }
            }
        }
    }
}

private fun formatElapsed(millis: Long): String {
    val totalSeconds = millis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
