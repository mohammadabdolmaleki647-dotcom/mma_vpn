package com.mlmvpn.scanner.ui.diagnostics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.ui.theme.novaSurface
import com.mlmvpn.scanner.utils.SecretRedactor
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** Log sources are deliberately named; shared tunnel logs are not presented as per-engine logs. */
private fun engineLog(id: String, context: android.content.Context): List<String>? = when (id) {
    "tor" -> com.mlmvpn.core.tunnel.ConnectionLog.snapshot().filter { it.substringAfter("  ", "").startsWith("TorManager ") || it.substringAfter("  ", "").startsWith("Tor:") }
    "psiphon" -> com.mlmvpn.core.tunnel.ConnectionLog.snapshot().filter { it.substringAfter("  ", "").startsWith("Psiphon") }
    "game" -> listOfNotNull(com.mlmvpn.scanner.engines.game.booster.session.GameBoostController.state.value.error?.let { "Game Boost error: $it" })
    "argo" -> com.mlmvpn.scanner.engines.argo.ArgoEngine.log.value
    "geph" -> com.mlmvpn.core.geph.GephEngine.logs()
    "warp" -> com.mlmvpn.core.warp.CfWarpEngine.logs()
    "aether" -> com.mlmvpn.core.aether.AetherEngine.get(context).logSnapshot()
    "lantern" -> com.mlmvpn.core.lantern.LanternEngine.live.value.let { it.log + listOfNotNull(it.error) }
    "urnetwork" -> com.mlmvpn.core.urnetwork.UrnetworkEngine.live.value.let { it.log + listOfNotNull(it.error) }
    "github" -> com.mlmvpn.scanner.engines.github.GtEngine.state.value.log
    "lan" -> com.mlmvpn.scanner.diagnostics.LanDiagnostics.snapshot()
    "flux" -> com.mlmvpn.scanner.engines.flux.FluxLog.snapshot()
    "direct" -> listOfNotNull((com.mlmvpn.scanner.engines.direct.DirectEngine.state.value as? com.mlmvpn.scanner.engines.direct.DirectEngine.State.Failed)?.error)
    "hysteria2" -> listOfNotNull((com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine.state.value as? com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine.State.Failed)?.error)
    "fenix" -> listOfNotNull((com.mlmvpn.scanner.engines.fenix.FenixEngine.conn.value as? com.mlmvpn.scanner.engines.fenix.FenixEngine.Conn.Failed)?.why?.name)
    "outline" -> listOfNotNull((com.mlmvpn.scanner.engines.outline.OutlineEngine.connect.value as? com.mlmvpn.scanner.engines.outline.OutlineConnect.Failed)?.reason?.name)
    else -> null
}

/** Only logs with an explicit owner. Untagged service/logcat/crash data must not leak across pages. */
fun hasEngineLog(id: String): Boolean = id in setOf(
    "tor", "psiphon", "game", "argo", "geph", "warp", "aether", "lantern", "urnetwork",
    "github", "lan", "flux", "direct", "hysteria2", "fenix", "outline")

fun scopedEngineLog(id: String, context: android.content.Context): List<String> {
    val important = Regex("(?i)error|fail|warn|unable|could not|refus|timeout|timed out|stall|lost|disconnect|reconnect|connected|connecting|bootstrap|trying|starting|started|missing|exited|crash|denied|failed|ready")
    val redactor = SecretRedactor.Stream()
    return engineLog(id, context).orEmpty().filter { id in setOf("direct", "hysteria2", "fenix", "outline") || important.containsMatchIn(it) }
        .takeLast(100).map { redactor.redact(it).take(30_000) }
}

@Composable
fun LogPanelButton(screen: String, modifier: Modifier = Modifier) {
    if (!hasEngineLog(screen)) return
    var open by remember(screen) { mutableStateOf(false) }
    var body by remember(screen) { mutableStateOf("") }
    val label = stringResource(R.string.diagnostic_logs)
    val empty = stringResource(R.string.diagnostic_empty)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current.applicationContext
    Box(modifier.size(40.dp).novaSurface(CircleShape, raised = true).clickable { open = true },
        contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Info, contentDescription = label, tint = Color(0xFFF1C878), modifier = Modifier.size(19.dp))
    }
    if (open) {
        LaunchedEffect(screen) {
            while (isActive) {
                body = runInterruptible(Dispatchers.IO) {
                    scopedEngineLog(screen, context).ifEmpty { listOf(empty) }.joinToString("\n")
                }
                delay(3_000)
            }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = Color(0xFF201C17),
            titleContentColor = Color(0xFFF4E7C6),
            textContentColor = Color(0xFFE0D6C5),
            title = { Text(label) },
            text = {
                Column {
                    Text(stringResource(R.string.diagnostic_privacy), fontSize = 12.sp, lineHeight = 17.sp)
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 380.dp).verticalScroll(rememberScrollState())) {
                        Text(body, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { clipboard.setText(AnnotatedString(body)) }) { Text(stringResource(R.string.diagnostic_copy)) } },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.diagnostic_close)) } },
        )
    }
}
