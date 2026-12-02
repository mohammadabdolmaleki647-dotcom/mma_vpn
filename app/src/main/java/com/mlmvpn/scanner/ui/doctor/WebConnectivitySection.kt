package com.mlmvpn.scanner.ui.doctor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mlmvpn.scanner.engines.cfdoctor.WebConnectivityProbe
import com.mlmvpn.scanner.engines.cfdoctor.Evidence
import com.mlmvpn.scanner.ui.settings.Ios
import com.mlmvpn.scanner.ui.settings.SettingsSectionHeader
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Results live only on this screen. No test runs until the user presses the button. */
@Composable
fun WebConnectivitySection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf(WebConnectivityProbe.targets.first()) }
    var job by remember { mutableStateOf<Job?>(null) }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<WebConnectivityProbe.Observation?>(null) }

    fun label(state: WebConnectivityProbe.State) = when (state) {
        WebConnectivityProbe.State.PASSED -> tr("انجام شد", "Completed")
        WebConnectivityProbe.State.FAILED -> tr("ناموفق یا پاسخ غیرعادی", "Failed or unusual response")
        WebConnectivityProbe.State.NOT_RUN -> tr("اجرا نشد", "Not run")
        WebConnectivityProbe.State.RESPONSE -> tr("پاسخ دریافت شد", "Response received")
        WebConnectivityProbe.State.UNKNOWN -> tr("نامشخص", "Unknown")
    }

    SettingsSectionHeader(tr("بررسی دسترسی وب", "Web connectivity check"))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(tr("فقط با انتخاب شما یک درخواست به سایت انتخابی فرستاده می‌شود. این آزمایش از شبکهٔ فیزیکی و خارج از VPN استفاده می‌کند؛ شبکه و سایت می‌توانند آن را ببینند. نتیجه فقط روی همین صفحه می‌ماند و به OONI ارسال نمی‌شود.",
            "Only when you start it, a request goes to the selected site over the physical network, bypassing any VPN. The network and site can see it. Results stay on this screen and are not submitted to OONI."), color = Ios.SecondaryLabel)
        WebConnectivityProbe.targets.forEach { site ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = target == site, enabled = !running, onClick = { target = site; result = null })
                Text(site.name + " · " + site.host, color = Ios.Label)
            }
        }
        Row {
            TextButton(enabled = !running, onClick = {
                result = null; running = true
                job = scope.launch {
                    try { result = WebConnectivityProbe.run(context, target) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { result = WebConnectivityProbe.interpret(Evidence("web", "physical", "internal_error")) }
                    finally { running = false; job = null }
                }
            }) { Text(tr("شروع بررسی", "Start check")) }
            if (running) TextButton(onClick = { job?.cancel() }) { Text(tr("توقف", "Stop")) }
        }
        result?.let { r ->
            Text("DNS: ${label(r.dns)} · TCP: ${label(r.tcp)}", color = Ios.Label)
            Text("TLS: ${label(r.tls)} · HTTP: ${label(r.http)}${r.status?.let { " ($it)" } ?: ""}", color = Ios.Label)
            Text("${r.code} · ${r.ms} ms", color = Ios.SecondaryLabel)
        }
        Text(tr("این اندازه‌گیری محلی و الهام‌گرفته از OONI است، نه موتور OONI. شبکهٔ مرجع یا تشخیص قطعی فیلترینگ ندارد؛ خطا می‌تواند علت دیگری داشته باشد. فقط اولین IP بررسی می‌شود و تغییرمسیرها دنبال نمی‌شوند. کد HTTP غیر ۲xx لزوماً به معنی بازشدن سایت نیست.",
            "This local check is inspired by OONI, not the OONI engine. It has no control vantage point or definitive censorship verdict; errors can have other causes. Only the first resolved IP is checked and redirects are not followed. A non-2xx HTTP response does not mean the site is usable."), color = Ios.SecondaryLabel)
    }
}
