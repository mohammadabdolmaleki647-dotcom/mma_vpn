package com.mlmvpn.scanner.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.Text
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mlmvpn.core.firewall.AppFirewall
import com.mlmvpn.core.firewall.AppFirewallService
import com.mlmvpn.core.firewall.BlockedPacketObserver
import com.mlmvpn.scanner.utils.SafeStart
import com.mlmvpn.scanner.utils.tr

/** A standalone block-only mode, not the existing VPN's split tunnel. */
@Composable
fun AppFirewallScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val state by AppFirewall.state.collectAsState()
    var selected by remember { mutableStateOf(AppFirewall.packages(context)) }
    var picking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var observeBlocked by remember { mutableStateOf(false) }
    val observations by BlockedPacketObserver.state.collectAsState()
    val active = state is AppFirewall.State.Active || state is AppFirewall.State.Starting
    val (apps, loading) = rememberInstalledApps(selected, everyNetworkApp = true, includeSharedUidPeers = true)
    BackHandler(enabled = picking) { picking = false }

    fun launchService() {
        if (selected.isEmpty()) { message = tr("ابتدا برنامه انتخاب کنید.", "Select apps first."); return }
        if (AppFirewall.otherVpnActive(context)) {
            message = tr("ابتدا VPN فعال را قطع کنید؛ فایروال مستقل است.", "Disconnect the active VPN first; this firewall is standalone.")
            return
        }
        message = ""
        AppFirewall.mutableState.value = AppFirewall.State.Starting
        try {
            ContextCompat.startForegroundService(context, Intent(context, AppFirewallService::class.java).setAction(AppFirewallService.START).putExtra("observe_blocked", observeBlocked))
        } catch (_: Exception) {
            AppFirewall.mutableState.value = AppFirewall.State.Error("start_failed")
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) launchService()
        else message = tr("مجوز VPN داده نشد.", "VPN permission was not granted.")
    }

    if (picking) {
        AppPickerPage(apps = apps.filterNot { it.packageName == context.packageName }, isLoading = loading,
            selected = selected, backLabel = tr("فایروال", "Firewall"), onBack = { picking = false },
            title = tr("برنامه‌های مسدود", "Blocked apps"), onToggle = { pkg ->
                selected = if (pkg in selected) selected - pkg else selected + pkg
                AppFirewall.save(context, selected)
            })
        return
    }

    IosScreen(title = tr("فایروال برنامه‌ها", "App firewall"), onBack = onBack) {
        SettingsSectionHeader(tr("مسدودسازی مستقل", "Standalone blocking"))
        SettingsGroup {
            SettingsRow(title = tr("انتخاب برنامه‌ها", "Choose apps"), icon = Icons.Default.Apps,
                tint = Ios.Orange, value = selected.size.toString(), onClick = if (active) null else ({ picking = true }))
        }
        if (!active && selected.isNotEmpty()) {
            TextButton(onClick = { selected = emptySet(); AppFirewall.save(context, selected) }) {
                Text(tr("پاک‌کردن انتخاب‌ها", "Clear selection"))
            }
        }
        SettingsFooter(tr("فقط برنامه‌های انتخابی به VPN محلی بدون خروجی فرستاده می‌شوند و بقیه مستقیماً به شبکه می‌روند. این فایروال نمی‌تواند هم‌زمان با VPN دیگری کار کند؛ ابتدا VPN فعال را قطع کنید. راه‌اندازی اتصال MMA فایروال را متوقف می‌کند. تغییر انتخاب‌ها پس از توقف ممکن است.",
            "Only selected apps enter a local VPN with no forwarding; other apps use the network directly. This firewall cannot run with another VPN; disconnect it first. Starting an MMA connection stops the firewall. Stop before changing the selection."))
        SettingsFooter(tr("برای برنامه‌های دارای شناسهٔ مشترک، باید همهٔ بسته‌های آن شناسه را انتخاب کنید؛ در غیر این صورت فایروال شروع نمی‌شود. بعضی ترافیک‌های سیستمی یا واسطه‌ای ممکن است خارج از این کنترل باشند. در قطع سرویس، تعویض VPN، راه‌اندازی مجدد یا توقف برنامه، مسدودسازی ممکن است متوقف شود؛ این قابلیت قفل دائمی یا تضمین بدون نشت نیست.",
            "For packages sharing a UID, all packages with that UID must be selected or the firewall will not start. Some system or intermediary traffic may be outside this control. Blocking can stop if the service dies, another VPN takes over, the device reboots, or the app is stopped; this is not a permanent lock or leak-proof guarantee."))
        Row(modifier = Modifier.padding(horizontal = 12.dp)) {
            Checkbox(checked = if (active) observations.enabled else observeBlocked, onCheckedChange = { observeBlocked = it }, enabled = !active)
            Text(tr("نمونه‌برداری از فرادادهٔ بسته‌های مسدود", "Sample blocked-packet metadata"), modifier = Modifier.padding(top = 14.dp), color = Ios.Label)
        }
        SettingsFooter(tr("اختیاری: فقط IP مقصد، پروتکل، پورت و اندازهٔ بعضی بسته‌های مسدودشده در حافظه نمایش داده می‌شود و با توقف پاک می‌شود. محتوای بسته ذخیره یا ارسال نمی‌شود. شناسهٔ برنامه، دامنه و ترافیک مجاز یا VPN دیگر دیده نمی‌شوند؛ این PCAPdroid یا ضبط کامل نیست. نشانی‌ها اطلاعات حساس‌اند.",
            "Optional: only destination IP, protocol, port and size of some blocked packets are shown in memory and cleared on stop. Payload is not stored or sent. App identity, domain names, allowed traffic and other VPN traffic are not shown; this is not PCAPdroid or a complete capture. Addresses are sensitive."))
        if (observations.enabled) {
            Text(if (observations.available) tr("نمونه‌های اخیر بسته‌های مسدود:", "Recent blocked packet samples:") else tr("مشاهدهٔ بسته در دسترس نیست؛ مسدودسازی مستقل ادامه دارد.", "Packet observation unavailable; blocking continues independently."), modifier = Modifier.padding(horizontal = 20.dp), color = Ios.Label)
            observations.entries.take(40).forEach { entry ->
                Text("${entry.protocol} ${entry.destination}${entry.port?.let { ":$it" } ?: ""} · ${entry.size} B", modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = Ios.SecondaryLabel)
            }
        }
        Text(when (val s = state) {
            AppFirewall.State.Idle -> tr("خاموش", "Off")
            AppFirewall.State.Starting -> tr("در حال راه‌اندازی…", "Starting…")
            is AppFirewall.State.Active -> tr("فعال برای ${s.count} برنامه", "Active for ${s.count} apps")
            is AppFirewall.State.Error -> tr("فایروال فعال نیست: ", "Firewall is not active: ") + when (s.reason) {
                "vpn_active" -> tr("VPN دیگری فعال است", "another VPN is active")
                "empty" -> tr("برنامه‌ای انتخاب نشده", "no apps selected")
                "missing_app" -> tr("یک برنامه نصب نیست؛ انتخاب‌ها را پاک و دوباره تنظیم کنید", "a selected app is not installed; clear the selection and choose again")
                "own_uid" -> tr("برنامه‌ای شناسهٔ مشترک با MMA دارد؛ انتخاب‌ها را تغییر دهید", "an app shares MMA's UID; change the selection")
                "shared_uid" -> tr("همهٔ برنامه‌های دارای شناسهٔ مشترک انتخاب نشده‌اند", "not all packages sharing a UID are selected")
                "uid_unknown" -> tr("شناسهٔ برنامه قابل بررسی نیست", "could not verify the app's UID")
                "permission" -> tr("مجوز VPN موجود نیست", "VPN permission is missing")
                "revoked" -> tr("مجوز یا کنترل VPN لغو شد", "VPN control was revoked")
                else -> tr("راه‌اندازی ناموفق", "start failed")
            }
        }, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = Ios.Label)
        if (message.isNotBlank()) Text(message, modifier = Modifier.padding(horizontal = 20.dp), color = Ios.Orange)
        if (active) {
            TextButton(onClick = {
                if (!SafeStart.service(context, Intent(context, AppFirewallService::class.java).setAction(AppFirewallService.STOP)))
                    message = tr("توقف سرویس ممکن نشد.", "Could not stop the service.")
            }) { Text(tr("توقف فایروال", "Stop firewall")) }
        } else {
            TextButton(onClick = {
                if (selected.isEmpty()) { message = tr("ابتدا برنامه انتخاب کنید.", "Select apps first."); return@TextButton }
                if (AppFirewall.otherVpnActive(context)) {
                    message = tr("ابتدا VPN فعال را قطع کنید.", "Disconnect the active VPN first.")
                    return@TextButton
                }
                try {
                    val consent = VpnService.prepare(context)
                    if (consent == null) launchService() else permission.launch(consent)
                } catch (_: Exception) { message = tr("درخواست مجوز ممکن نشد.", "Could not request VPN permission.") }
            }) { Text(tr("شروع فایروال", "Start firewall")) }
        }
    }
}
