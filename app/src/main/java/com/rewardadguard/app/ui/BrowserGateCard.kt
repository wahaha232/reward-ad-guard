package com.rewardadguard.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rewardadguard.app.guard.BrowserGateStore

/**
 * 「禁止廣告開啟瀏覽器」(2026-12-14). Works only while the guard is the
 * default browser, so the card shows that state and the way to set it.
 */
@Composable
fun BrowserGateCard() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(BrowserGateStore.isEnabled(context)) }
    var isDefault by remember { mutableStateOf(BrowserGateStore.isDefaultBrowser(context)) }
    var blockedToday by remember { mutableIntStateOf(BrowserGateStore.blockedToday(context)) }
    var browsers by remember { mutableStateOf(BrowserGateStore.installedBrowsers(context)) }
    var forward by remember { mutableStateOf(BrowserGateStore.forwardBrowser(context)) }

    fun refresh() {
        isDefault = BrowserGateStore.isDefaultBrowser(context)
        blockedToday = BrowserGateStore.blockedToday(context)
        browsers = BrowserGateStore.installedBrowsers(context)
        forward = BrowserGateStore.forwardBrowser(context)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refresh()
        if (!isDefault) BrowserGateStore.openDefaultAppsSettings(context)
    }

    SectionCard(
        title = "禁止廣告開啟瀏覽器",
        subtitle = "把守衛設成預設瀏覽器後，獎勵 App 的廣告連結會直接丟掉，不再開 Chrome、也不會累積分頁；其他 App 的連結照常交給下面選的瀏覽器。"
    ) {
        SwitchRow(
            title = "擋下廣告開啟的網頁",
            description = "今天已擋下 $blockedToday 次",
            checked = enabled,
            onCheckedChange = {
                BrowserGateStore.setEnabled(context, it)
                enabled = it
            }
        )
        if (isDefault) {
            Text("✓ 守衛已是預設瀏覽器", style = MaterialTheme.typography.bodySmall)
        } else {
            InlineWarning("守衛還不是預設瀏覽器，這個功能目前沒有作用。")
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                val request = BrowserGateStore.roleRequestIntent(context)
                if (request != null) {
                    runCatching { roleLauncher.launch(request) }
                        .onFailure { BrowserGateStore.openDefaultAppsSettings(context) }
                } else {
                    BrowserGateStore.openDefaultAppsSettings(context)
                }
            }) { Text("設為預設瀏覽器") }
        }
        Spacer(Modifier.height(8.dp))
        Text("一般連結改用：", style = MaterialTheme.typography.bodySmall)
        if (browsers.isEmpty()) {
            InlineWarning("找不到其他瀏覽器，一般連結會無法開啟。")
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                browsers.take(4).forEach { pkg ->
                    FilterChip(
                        selected = forward == pkg,
                        onClick = {
                            BrowserGateStore.setPreferredBrowser(context, pkg)
                            forward = pkg
                        },
                        label = { Text(BrowserGateStore.label(context, pkg)) }
                    )
                }
            }
        }
        if (isDefault) {
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = { BrowserGateStore.openDefaultAppsSettings(context) }) {
                Text("改回其他預設瀏覽器")
            }
        }
    }
}
