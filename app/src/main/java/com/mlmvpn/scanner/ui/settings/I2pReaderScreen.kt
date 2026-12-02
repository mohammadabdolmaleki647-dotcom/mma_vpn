package com.mlmvpn.scanner.ui.settings

import android.text.Html
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mlmvpn.scanner.engines.i2p.I2pReader
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Text-only I2P reader; this is not a general web browser. */
@Composable
fun I2pReaderScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("http://stats.i2p/") }
    var port by remember { mutableStateOf("4444") }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var outcome by remember { mutableStateOf<I2pReader.Result?>(null) }
    var display by remember { mutableStateOf("") }

    IosScreen(title = tr("خواندن I2P", "I2P reader"), onBack = onBack) {
        I2pRouterControls(onUseBuiltInPort = { port = "4444" })
        SettingsFooter(tr("برای خواندن، روتر داخلی را شروع کن یا از روتر و پراکسی HTTP جداگانه روی همین گوشی استفاده کن. فقط نام‌های .i2p پذیرفته می‌شوند؛ درخواست مستقیماً یا با DNS معمولی جایگزین نمی‌شود.",
            "To read, start the built-in router or use a separate I2P router and HTTP proxy on this device. Only .i2p names are allowed; there is no direct connection or ordinary-DNS fallback."))
        SettingsFooter(tr("این فقط نمایش متن است: فرم‌ها، تصاویر، اسکریپت‌ها و تغییرمسیر خودکار کار نمی‌کنند. سرویس محلیِ آن پورت احراز هویت نمی‌شود؛ مطمئن شوید پراکسی متعلق به روتر مورداعتماد شماست. اینترنت معمولی یا ناشناسی تضمین نمی‌شود.",
            "This is a text-only reader: forms, images, scripts and automatic redirects do not work. The local service on that port is not authenticated; ensure it is your trusted router. Neither clearnet access nor anonymity is guaranteed."))
        OutlinedTextField(value = address, onValueChange = { address = it }, enabled = !running, singleLine = true,
            label = { Text("http://example.i2p/") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        OutlinedTextField(value = port, onValueChange = { port = it }, enabled = !running, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text(tr("پورت پراکسی HTTP محلی", "Local HTTP proxy port")) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        if (!running) TextButton(onClick = {
            outcome = null; display = ""; running = true
            job = scope.launch {
                try {
                    val result = I2pReader.fetch(address, port.toIntOrNull() ?: -1)
                    val text = if (result.error == null) withContext(Dispatchers.Default) {
                        if (result.contentType == "text/html")
                            runCatching { Html.fromHtml(result.text, Html.FROM_HTML_MODE_LEGACY).toString() }.getOrDefault("")
                        else result.text
                    } else ""
                    outcome = result.copy(text = "")
                    display = text.take(32_000)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { outcome = I2pReader.Result(error = "proxy_or_network") }
                finally { running = false; job = null }
            }
        }) { Text(tr("دریافت متن", "Fetch text")) }
        else TextButton(onClick = { job?.cancel() }) { Text(tr("توقف", "Stop")) }
        outcome?.let { r ->
            Text(if (r.error == null) "HTTP ${r.status}" else tr("دریافت ناموفق: ", "Fetch failed: ") + when (r.error) {
                "invalid_url" -> tr("فقط نشانی کامل http(s) با نام .i2p مجاز است", "enter a complete http(s) .i2p URL")
                "invalid_port" -> tr("پورت معتبر نیست", "invalid port")
                "redirect" -> tr("تغییرمسیر خودکار غیرفعال است", "automatic redirects are disabled") + " (HTTP ${r.status})"
                "too_large" -> tr("پاسخ بزرگ‌تر از حد مجاز است", "response exceeds the size limit")
                "unsupported_type" -> tr("نوع پاسخ متنی نیست", "response is not text")
                "empty" -> tr("پاسخ بدنه ندارد", "response has no body")
                else -> tr("پراکسی محلی یا شبکه پاسخ نداد", "local proxy or network did not respond")
            }, modifier = Modifier.padding(horizontal = 16.dp), color = Ios.Label)
            if (display.isNotEmpty()) Text(display, modifier = Modifier.padding(16.dp), color = Ios.Label)
            if (display.length >= 32_000) SettingsFooter(tr("نمایش به ۳۲۰۰۰ نویسه محدود است.", "Display is limited to 32,000 characters."))
        }
    }
}
