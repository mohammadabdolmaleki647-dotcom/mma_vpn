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
import com.mlmvpn.scanner.engines.i2p.I2pRouterService
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.delay

/** Status is native startup only, never a promise that I2P bootstrap or anonymity succeeded. */
@Composable
fun I2pRouterControls(onUseBuiltInPort: () -> Unit) {
    val context = LocalContext.current
    var remote by remember { mutableStateOf<Messenger?>(null) }
    var phase by remember { mutableStateOf("off") }
    var reason by remember { mutableStateOf("") }
    val reply = remember {
        Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (msg.what == I2pRouterService.STATE) {
                phase = msg.data.getString("phase", "off")
                reason = msg.data.getString("reason", "")
            }
            true
        })
    }
    DisposableEffect(context) {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) { remote = binder?.let { Messenger(it) } }
            override fun onServiceDisconnected(name: ComponentName?) { remote = null; phase = "unavailable" }
            override fun onBindingDied(name: ComponentName?) { remote = null; phase = "unavailable" }
            override fun onNullBinding(name: ComponentName?) { remote = null; phase = "unavailable" }
        }
        val bound = runCatching { context.bindService(Intent(context, I2pRouterService::class.java), connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) phase = "unavailable"
        onDispose { if (bound) runCatching { context.unbindService(connection) }; remote = null }
    }
    LaunchedEffect(remote) {
        val current = remote ?: return@LaunchedEffect
        while (true) {
            val query = Message.obtain(null, I2pRouterService.QUERY).apply { replyTo = reply }
            if (runCatching { current.send(query) }.isFailure) { remote = null; phase = "unavailable"; break }
            delay(2000)
        }
    }

    SettingsSectionHeader(tr("روتر داخلی آزمایشی", "Experimental built-in router"))
    SettingsFooter(tr(
        "روتر داخلی i2pd فقط با فرمان شما اجرا می‌شود و بسته به مسیر شبکه ممکن است از VPN عبور کند یا نکند؛ همتاهای I2P ممکن است نشانی IP مسیر آن را ببینند. شروع روتر اثبات اتصال به شبکه یا ناشناسی نیست. راه‌اندازی شبکه ممکن است زمان ببرد. فقط HTTP proxy روی 127.0.0.1:4444 روشن می‌شود و برنامه‌های دیگر گوشی هم ممکن است به آن دسترسی داشته باشند یا جای آن را بگیرند. پورت ۴۴۴۴ ممکن است با سرویس دیگری تداخل کند؛ از مورداعتمادبودن پراکسی مطمئن شوید.",
        "The built-in i2pd router starts only on your request and may or may not use a VPN depending on network routing; I2P peers may see its route’s IP address. Starting the router does not prove network bootstrap or anonymity; bootstrap may take time. Only an HTTP proxy on 127.0.0.1:4444 is enabled, and other apps on this device may be able to use or impersonate it. Port 4444 can conflict with another local service; check which proxy you trust."
    ))
    val status = when (phase) {
        "off" -> tr("روتر خاموش", "Router off")
        "starting" -> tr("در حال شروع روتر", "Starting router")
        "started" -> tr("روتر شروع شده؛ اتصال شبکه تأیید نشده", "Router started; network bootstrap unverified")
        "stopping" -> tr("در حال توقف روتر", "Stopping router")
        "failed" -> tr("شروع ناموفق: ", "Start failed: ") + when (reason) {
            "port_in_use" -> tr("پورت ۴۴۴۴ اشغال است", "port 4444 is already in use")
            "runtime_missing" -> tr("فایل‌های روتر در این بیلد نیستند", "router files are missing from this build")
            "foreground_start_failed" -> tr("سرویس پیش‌زمینه شروع نشد", "foreground service could not start")
            else -> tr("روتر یا وابستگی بومی در دسترس نیست", "router or native dependency is unavailable")
        }
        else -> tr("روتر در دسترس نیست", "Router unavailable")
    }
    Text(status, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = Ios.Label)
    if (phase in setOf("starting", "started", "stopping", "failed")) {
        TextButton(enabled = phase != "stopping", onClick = {
            runCatching { context.startService(Intent(context, I2pRouterService::class.java).setAction(I2pRouterService.STOP)) }
                .onFailure { phase = "unavailable" }
        }) { Text(if (phase == "failed") tr("بازنشانی روتر", "Reset router") else tr("توقف روتر", "Stop router")) }
        if (phase == "started") TextButton(onClick = onUseBuiltInPort) { Text(tr("استفاده از پورت داخلی ۴۴۴۴", "Use built-in port 4444")) }
    } else {
        TextButton(enabled = remote != null, onClick = {
            onUseBuiltInPort(); phase = "starting"; reason = ""
            runCatching { ContextCompat.startForegroundService(context, Intent(context, I2pRouterService::class.java).setAction(I2pRouterService.START)) }
                .onFailure { phase = "failed"; reason = "foreground_start_failed" }
        }) { Text(tr("شروع روتر", "Start router")) }
    }
}
