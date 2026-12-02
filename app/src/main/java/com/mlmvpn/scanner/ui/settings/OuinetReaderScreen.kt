package com.mlmvpn.scanner.ui.settings

import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import android.text.Html
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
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
import com.mlmvpn.scanner.engines.ouinet.OuinetReaderService
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.delay

/** A deliberately small reader, not Ceno browser or a general device VPN. */
@Composable
fun OuinetReaderScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var address by remember { mutableStateOf("https://ouinet.work/") }
    var publicCache by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    val reply = remember {
        Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (msg.what == OuinetReaderService.RESULT) {
                running = false
                val code = msg.data.getString("error", "network_or_start_failed")
                val status = msg.data.getInt("status")
                result = when (code) {
                    "ok" -> "HTTP $status · " + msg.data.getString("source", "")
                    "invalid_url" -> tr("فقط نشانی HTTPS عمومی و بدون حساب یا IP مجاز است", "Enter a public HTTPS URL without credentials or an IP address")
                    "redirect" -> tr("تغییرمسیر خودکار غیرفعال است", "Automatic redirects are disabled") + " (HTTP $status)"
                    "too_large" -> tr("پاسخ بیش از حد بزرگ است", "Response is too large")
                    "unsupported_type" -> tr("پاسخ از نوع متن نیست", "Response is not text")
                    "unsupported_android" -> tr("به اندروید ۸ یا بالاتر نیاز دارد", "Android 8 or newer is required")
                    "busy" -> tr("درخواست قبلی هنوز متوقف نشده است؛ دوباره تلاش کنید", "Previous request is still stopping; try again")
                    "cancelled" -> tr("متوقف شد", "Cancelled")
                    else -> tr("دریافت یا راه‌اندازی ناموفق بود؛ شبکه و تنظیمات ممکن است در دسترس نباشند", "Start or retrieval failed; network or configuration may be unavailable")
                }
                val raw = msg.data.getString("text", "")
                text = if (code == "ok" && msg.data.getString("type", "").startsWith("text/html"))
                    runCatching { Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().take(32_000) }.getOrDefault("")
                else raw
            }
            true
        })
    }
    DisposableEffect(context) {
        onDispose {
            if (running) runCatching { context.startService(Intent(context, OuinetReaderService::class.java).setAction(OuinetReaderService.STOP)) }
        }
    }
    LaunchedEffect(running) {
        if (running) {
            delay(125_000)
            if (running) {
                runCatching { context.startService(Intent(context, OuinetReaderService::class.java).setAction(OuinetReaderService.STOP)) }
                running = false
                result = tr("زمان انتظار تمام شد", "Timed out")
            }
        }
    }
    IosScreen(title = tr("خواندن Ouinet", "Ouinet reader"), onBack = onBack) {
        SettingsFooter(tr(
            "آزمایشی و فقط برای خواندن متن است، نه مرورگر Ceno و نه VPN کل گوشی. به Android 8 یا بالاتر نیاز دارد؛ سازگاری با شبکهٔ Ceno و دور زدن فیلترینگ تأیید نشده است.",
            "Experimental text-only reader, not Ceno Browser or a device-wide VPN. Requires Android 8 or newer. Compatibility with the Ceno network and censorship circumvention are unverified."
        ))
        SettingsFooter(tr(
            "درخواست از طریق شبکهٔ شخص ثالث Ouinet و injector ارسال می‌شود؛ آنها ممکن است نشانی و اطلاعات شبکه را ببینند. ورود، اطلاعات شخصی و نشانی محرمانه وارد نکنید. حالت اشتراک عمومی می‌تواند محتوا را در شبکه ذخیره و توزیع کند. فایل، عکس، فرم و تغییرمسیر پشتیبانی نمی‌شود.",
            "Requests use the third-party Ouinet network and its injector, which may see the URL and network information. Do not enter login details, personal data or secret URLs. Public cache mode may store and distribute content across the network. Files, images, forms and redirects are not supported."
        ))
        OutlinedTextField(value = address, onValueChange = { address = it }, enabled = !running, singleLine = true,
            label = { Text("https://example.com/") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        Row(modifier = Modifier.padding(horizontal = 12.dp)) {
            Checkbox(checked = publicCache, enabled = !running, onCheckedChange = { publicCache = it })
            Text(tr("فعال‌سازی حافظهٔ عمومی و اشتراک محتوا", "Enable public caching and content sharing"), modifier = Modifier.padding(top = 14.dp), color = Ios.Label)
        }
        if (!running) TextButton(enabled = Build.VERSION.SDK_INT >= 26, onClick = {
            result = ""; text = ""; running = true
            val intent = Intent(context, OuinetReaderService::class.java).setAction(OuinetReaderService.FETCH)
                .putExtra("url", address).putExtra("public_cache", publicCache).putExtra("reply", reply)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { running = false; result = tr("راه‌اندازی سرویس ممکن نشد", "Could not start service") }
        }) { Text(tr("دریافت متن", "Fetch text")) }
        else TextButton(onClick = {
            runCatching { context.startService(Intent(context, OuinetReaderService::class.java).setAction(OuinetReaderService.STOP)) }
            result = tr("در حال توقف…", "Stopping…")
        }) { Text(tr("توقف", "Stop")) }
        if (Build.VERSION.SDK_INT < 26) SettingsFooter(tr("این قابلیت به اندروید ۸ یا بالاتر نیاز دارد.", "This feature requires Android 8 or newer."))
        if (result.isNotEmpty()) Text(result, modifier = Modifier.padding(16.dp), color = Ios.Label)
        if (text.isNotEmpty()) Text(text, modifier = Modifier.padding(16.dp), color = Ios.Label)
        if (text.length >= 32_000) SettingsFooter(tr("نمایش به ۳۲۰۰۰ نویسه محدود است.", "Display is limited to 32,000 characters."))
    }
}
