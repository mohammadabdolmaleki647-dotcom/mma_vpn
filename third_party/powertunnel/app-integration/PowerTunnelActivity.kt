package com.mlmvpn.scanner.powertunnel

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mlmvpn.core.firewall.AppFirewall
import com.mlmvpn.scanner.ui.settings.Ios
import com.mlmvpn.scanner.ui.settings.IosScreen
import com.mlmvpn.scanner.ui.settings.SettingsFooter
import com.mlmvpn.scanner.ui.settings.SettingsSectionHeader
import com.mlmvpn.scanner.utils.SafeStart
import com.mlmvpn.scanner.utils.tr

/** User-initiated experimental TCP-only PowerTunnel mode. */
class PowerTunnelActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { PowerTunnelScreen(onBack = { finish() }) } }
    }
}

@Composable
private fun PowerTunnelScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val status by PowerTunnelVpnService.status.collectAsState()
    var message by remember { mutableStateOf("") }
    val running = status.phase == PowerTunnelVpnService.Phase.STARTING ||
        status.phase == PowerTunnelVpnService.Phase.ROUTING_REQUESTED ||
        status.phase == PowerTunnelVpnService.Phase.STOPPING

    fun start() {
        if (AppFirewall.otherVpnActive(context)) {
            message = tr("ابتدا VPN یا فایروال فعال را قطع کنید.", "Disconnect the active VPN or firewall first.")
            return
        }
        try {
            ContextCompat.startForegroundService(context, Intent(context, PowerTunnelVpnService::class.java)
                .setAction(PowerTunnelVpnService.START))
            message = ""
        } catch (_: Exception) {
            message = tr("شروع سرویس ممکن نشد.", "Could not start the service.")
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) start()
        else message = tr("مجوز VPN داده نشد.", "VPN permission was not granted.")
    }

    IosScreen(title = "PowerTunnel · experimental", onBack = onBack) {
        SettingsSectionHeader(tr("حالت آزمایشی", "Experimental mode"))
        SettingsFooter(tr(
            "این قابلیت آزمایشی است و نتیجهٔ اتصال تضمین نمی‌شود. PowerTunnel تلاش می‌کند بخشی از فیلترینگ را دور بزند، اما IP شما را تغییر نمی‌دهد. درخواست مسیر به معنی موفقیت اتصال نیست.",
            "This feature is experimental and connectivity is not guaranteed. PowerTunnel may evade some filtering but does not change your IP. Routing requested does not mean connectivity has been verified."
        ))
        SettingsFooter(tr(
            "فقط TCP پشتیبانی می‌شود؛ UDP و QUIC ممکن است کار نکنند. ترافیک خود MMA برای جلوگیری از حلقه خارج از این VPN است. DNS نهایی رمزگذاری تضمین‌شده ندارد. VPNهای دیگر باید خاموش باشند. در قطع سرویس، حفاظت دائمی یا جلوگیری از نشت تضمین نمی‌شود.",
            "TCP only; UDP and QUIC may fail. MMA's own traffic bypasses this VPN to avoid loops. Final DNS resolution is not guaranteed to be encrypted. Other VPNs must be off. Persistent protection or leak prevention is not guaranteed if the service stops."
        ))
        Text(when (status.phase) {
            PowerTunnelVpnService.Phase.OFF -> tr("خاموش", "Off")
            PowerTunnelVpnService.Phase.STARTING -> tr("در حال شروع…", "Starting…")
            PowerTunnelVpnService.Phase.ROUTING_REQUESTED -> tr("درخواست مسیر ثبت شد؛ اتصال تأیید نشده", "Routing requested; connectivity unverified")
            PowerTunnelVpnService.Phase.STOPPING -> tr("در حال توقف…", "Stopping…")
            PowerTunnelVpnService.Phase.FAILED -> tr("ناموفق: ", "Failed: ") + (status.reason ?: "unknown")
        }, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = Ios.Label)
        if (message.isNotBlank()) Text(message, modifier = Modifier.padding(horizontal = 20.dp), color = Ios.Orange)
        if (running) {
            TextButton(onClick = {
                if (!SafeStart.service(context, Intent(context, PowerTunnelVpnService::class.java)
                        .setAction(PowerTunnelVpnService.STOP))) {
                    message = tr("توقف سرویس ممکن نشد.", "Could not stop the service.")
                }
            }, enabled = status.phase != PowerTunnelVpnService.Phase.STOPPING) {
                Text(tr("توقف", "Stop"))
            }
        } else {
            TextButton(onClick = {
                if (AppFirewall.otherVpnActive(context)) {
                    message = tr("ابتدا VPN یا فایروال فعال را قطع کنید.", "Disconnect the active VPN or firewall first.")
                    return@TextButton
                }
                try {
                    val request = VpnService.prepare(context)
                    if (request == null) start() else consent.launch(request)
                } catch (_: Exception) {
                    message = tr("درخواست مجوز VPN ممکن نشد.", "Could not request VPN permission.")
                }
            }) { Text(tr("شروع آزمایشی", "Start experimental")) }
        }
    }
}
