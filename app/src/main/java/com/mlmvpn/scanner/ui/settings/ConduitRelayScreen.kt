package com.mlmvpn.scanner.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mlmvpn.core.conduit.ConduitRelayService
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.delay

/** Manual volunteer relay; status messages are reported by the isolated relay process. */
@Composable
fun ConduitRelayScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var remote by remember { mutableStateOf<Messenger?>(null) }
    var phase by remember { mutableStateOf("off") }
    var reason by remember { mutableStateOf("") }
    var announcing by remember { mutableStateOf(0) }
    var connected by remember { mutableStateOf(0) }
    var upload by remember { mutableStateOf(0L) }
    var download by remember { mutableStateOf(0L) }
    val reply = remember {
        Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (msg.what == ConduitRelayService.MSG_STATE) {
                phase = msg.data.getString("phase", "off")
                reason = msg.data.getString("reason", "")
                announcing = msg.data.getInt("announcing")
                connected = msg.data.getInt("connected")
                upload = msg.data.getLong("upload")
                download = msg.data.getLong("download")
            }
            true
        })
    }
    DisposableEffect(context) {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                remote = binder?.let { Messenger(it) }
            }
            override fun onServiceDisconnected(name: ComponentName?) { remote = null; phase = "unavailable" }
            override fun onBindingDied(name: ComponentName?) { remote = null; phase = "unavailable" }
            override fun onNullBinding(name: ComponentName?) { remote = null; phase = "unavailable" }
        }
        val bound = runCatching {
            context.bindService(Intent(context, ConduitRelayService::class.java), connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) phase = "unavailable"
        onDispose { if (bound) runCatching { context.unbindService(connection) }; remote = null }
    }
    LaunchedEffect(remote) {
        val current = remote ?: return@LaunchedEffect
        while (true) {
            val query = Message.obtain(null, ConduitRelayService.MSG_QUERY).apply { replyTo = reply }
            if (runCatching { current.send(query) }.isFailure) { remote = null; phase = "unavailable"; break }
            delay(2000)
        }
    }

    IosScreen(title = tr("رلهٔ داوطلبانه Conduit", "Conduit volunteer relay"), onBack = onBack) {
        SettingsSectionHeader(tr("آزمایشی و داوطلبانه", "Experimental and voluntary"))
        SettingsFooter(tr(
            "با شروع، گوشی شما بخشی از اینترنت و باتری خود را برای انتقال ترافیک رمزگذاری‌شدهٔ کاربران Psiphon مصرف می‌کند. نشانی IP ایستگاه و ترافیک شبکه برای طرف‌های شبکه قابل مشاهده‌اند. از شبکه و سهمیه‌ای استفاده کن که اجازهٔ اشتراک آن را داری.",
            "Starting lets your phone donate bandwidth and battery to relay encrypted Psiphon user traffic. The station IP and network traffic are visible to network parties. Use a connection and data plan you are allowed to share."
        ))
        SettingsFooter(tr(
            "محدودیت درخواستی: ۳ کاربر و حدود ۱ مگابیت‌برثانیه در هر جهت؛ اعمال واقعی آن هنوز تأیید نشده است. سقف مصرف ماهانه ندارد. ممکن است از اینترنت موبایل یا VPN فعال استفاده کند. خودکار شروع نمی‌شود.",
            "Requested limits: 3 users and about 1 Mbit/s in each direction; actual enforcement is not verified. There is no monthly data cap. It may use mobile data or an active VPN. It never starts automatically."
        ))
        SettingsFooter(tr(
            "این ادغام غیررسمی از تنظیمات شبکهٔ منتشرشده در CLI رسمی استفاده می‌کند، توسط Psiphon تأیید نشده و ممکن است ناسازگار یا از کار افتاده باشد. «در حال شروع» یعنی اتصال به کارگزار هنوز تأیید نشده است.",
            "This unofficial integration uses network configuration distributed in the official CLI. It is not endorsed by Psiphon and may be incompatible or stop working. Starting does not mean the broker connection has been verified."
        ))
        val status = when (phase) {
            "off" -> tr("خاموش", "Off")
            "starting" -> tr("در حال شروع؛ وضعیت کارگزار نامشخص", "Starting; broker status unverified")
            "announcing" -> tr("گزارش کارگزار: در حال اعلام یا اتصال", "Broker activity: announcing or connecting")
            "stopping" -> tr("در حال توقف", "Stopping")
            "failed" -> tr("ناموفق: ", "Failed: ") + when (reason) {
                "network_config_missing" -> tr("پیکربندی شبکه در این بیلد موجود نیست", "network configuration is not included in this build")
                "upgrade_required" -> tr("نسخهٔ موتور باید ارتقا یابد", "the core needs an upgrade")
                "foreground_start_failed" -> tr("سرویس پیش‌زمینه شروع نشد", "foreground service could not start")
                "controller_exited" -> tr("موتور رله متوقف شد", "relay controller exited")
                else -> tr("شروع رله ممکن نشد", "could not start relay")
            }
            else -> tr("سرویس در دسترس نیست", "Service unavailable")
        }
        Text(status, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = Ios.Label)
        if (phase == "announcing") {
            Text(tr("اعلام‌ها: $announcing · کاربران متصل: $connected", "Announcing: $announcing · connected: $connected"), modifier = Modifier.padding(horizontal = 20.dp), color = Ios.Label)
            Text(tr("ارسال: $upload بایت · دریافت: $download بایت", "Sent: $upload bytes · received: $download bytes"), modifier = Modifier.padding(horizontal = 20.dp), color = Ios.Label)
        }
        if (phase in setOf("starting", "announcing", "stopping")) {
            TextButton(enabled = phase != "stopping", onClick = {
                runCatching { context.startService(Intent(context, ConduitRelayService::class.java).setAction(ConduitRelayService.ACTION_STOP)) }
                    .onFailure { phase = "failed"; reason = "stop_failed" }
            }) { Text(tr("توقف رله", "Stop relay")) }
        } else {
            TextButton(enabled = remote != null, onClick = {
                phase = "starting"; reason = ""
                runCatching { ContextCompat.startForegroundService(context, Intent(context, ConduitRelayService::class.java).setAction(ConduitRelayService.ACTION_START)) }
                    .onFailure { phase = "failed"; reason = "foreground_start_failed" }
            }) { Text(tr("شروع داوطلبانه", "Start volunteering")) }
        }
    }
}
