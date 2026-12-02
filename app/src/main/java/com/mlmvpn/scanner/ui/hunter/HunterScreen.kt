package com.mlmvpn.scanner.ui.hunter

import com.mlmvpn.scanner.ui.mma.*
import com.mlmvpn.scanner.R
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.data.IranProfileTester
import com.mlmvpn.scanner.data.NodeManager
import com.mlmvpn.scanner.engines.hunter.HunterEngine
import com.mlmvpn.scanner.ui.createNodeFromUri
import com.mlmvpn.scanner.ui.mma.MmaAmber
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
import com.mlmvpn.scanner.ui.mma.MmaRed
import com.mlmvpn.scanner.ui.mma.MmaScreen
import com.mlmvpn.scanner.ui.mma.MmaSecondary
import com.mlmvpn.scanner.ui.mma.MmaStatus
import com.mlmvpn.scanner.ui.mma.toast
import com.mlmvpn.scanner.utils.NetworkSettings
import com.mlmvpn.scanner.utils.VpnConfig
import com.mlmvpn.scanner.utils.XrayJsonGenerator
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Config hunter: Telegram channels/groups (public preview), raw pages and subscription URLs in,
 * harvested node links out, every one of them run through a real core before anything is saved.
 * The three buttons are the whole workflow: fetch -> test -> save the survivors.
 */
@Composable
fun HunterScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(HunterEngine.PREFS, android.content.Context.MODE_PRIVATE) }

    var sourcesText by rememberSaveable { mutableStateOf(prefs.getString(HunterEngine.KEY_SOURCES, "") ?: "") }
    var sources by remember { mutableStateOf<List<HunterEngine.Source>>(emptyList()) }
    var links by remember { mutableStateOf<List<String>>(emptyList()) }
    var verdicts by remember { mutableStateOf<Map<String, IranProfileTester.Verdict>>(emptyMap()) }
    var fetching by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }

    val tested = links.count { verdicts.containsKey(it) }
    val okCount = links.count { verdicts[it]?.level == IranProfileTester.Level.OK }
    val partialCount = links.count { verdicts[it]?.level == IranProfileTester.Level.PARTIAL }
    val failCount = links.count { verdicts[it]?.level == IranProfileTester.Level.FAIL }
    val saveable = links.filter {
        val v = verdicts[it]
        v != null && v.level != IranProfileTester.Level.FAIL
    }

    MmaScreen(guideId = "hunter", title = tr("شکارچی کانفیگ", "Config Hunter"), onBack = onBack) {
        // Round 35, the same order as every page: connect · counts · connection · chart · settings · configs.
        item {
            ToolTop(
                name = tr("شکارچی کانفیگ", "Config Hunter"),
                accent = MmaAccent,
                stats = listOf(
                    EngineStat(okCount.toString(), tr("سالم", "Working"), MmaGreen),
                    EngineStat(partialCount.toString(), tr("نیمه", "Partial"), MmaAmber),
                    EngineStat(failCount.toString(), tr("خراب", "Dead"), MmaRed),
                    EngineStat(links.size.toString(), tr("همه", "All"), MmaSky),
                ),
                idleDetail = tr("کانفیگ‌های سالم ذخیره‌شده را «اتصال هوشمند» هم امتحان می‌کند.",
                    "Smart Connect tries the saved working configs too."),
                art = R.drawable.ic_app_hunter,
            )
        }
        item { SettingsSectionTitle() }
        item {
            MmaCard {
                Text(tr("منابع", "Sources"), fontWeight = FontWeight.SemiBold)
                MmaNote(tr(
                    "کانال یا گروه تلگرام (عمومی)، لینک صفحه، یا لینک اشتراک — هر خط یک منبع. کانال‌های خصوصی خوانده نمی‌شوند.",
                    "A Telegram channel/group (public), a page URL, or a subscription URL — one per line. Private channels cannot be read.",
                ))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = sourcesText, onValueChange = { sourcesText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("t.me/mychannel\nhttps://example.com/list.txt", fontSize = 13.sp) },
                    minLines = 3, maxLines = 8,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                )
                Spacer(Modifier.height(8.dp))
                MmaSecondary(tr(if (fetching) "در حال دریافت…" else "دریافت و استخراج", if (fetching) "Fetching…" else "Fetch & extract"),
                    enabled = !fetching && !testing && sourcesText.isNotBlank()) {
                    val lines = sourcesText.lines().filter { it.isNotBlank() }
                    fetching = true
                    scope.launch {
                        prefs.edit().putString(HunterEngine.KEY_SOURCES, sourcesText).apply()
                        val result = withContext(Dispatchers.IO) { HunterEngine.run(lines) }
                        sources = result
                        links = result.flatMap { it.links }.distinct()
                        verdicts = emptyMap()
                        fetching = false
                        val total = links.size
                        val dead = result.count { it.failed > 0 }
                        toast(context, tr(
                            "$total کانفیگ از ${result.size} منبع" + if (dead > 0) " · $dead منبع مرده" else "",
                            "$total configs from ${result.size} sources" + if (dead > 0) " · $dead dead" else "",
                        ))
                    }
                }
                sources.forEach { s ->
                    Spacer(Modifier.height(4.dp))
                    val ok = s.failed == 0 && s.urls.isNotEmpty()
                    Text(
                        "${if (ok) "✓" else "✗"} ${s.input.trim()}  ·  ${s.links.size} " +
                            tr("کانفیگ", "links") + if (s.failed > 0) " · " + tr("دریافت نشد", "fetch failed") else "",
                        fontSize = 12.sp,
                        color = if (ok) MmaGreen else MmaRed,
                    )
                }
            }
        }

        if (links.isNotEmpty()) {
            item {
                MmaCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("نتیجهٔ تست", "Test results"), fontWeight = FontWeight.SemiBold)
                            Text(
                                tr("$tested از ${links.size} سنجیده · $okCount سالم · $partialCount نیمه · $failCount خراب",
                                    "$tested of ${links.size} tested · $okCount ok · $partialCount partial · $failCount dead"),
                                fontSize = 12.sp,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    MmaSecondary(tr(if (testing) "در حال تست…" else "تست همه", if (testing) "Testing…" else "Test all"),
                        enabled = !testing && !fetching) {
                        testing = true
                        verdicts = emptyMap()
                        scope.launch {
                            val configs = LinkedHashMap<String, String>()
                            val invalid = mutableListOf<String>()
                            for (uri in links) {
                                val json = runCatching {
                                    VpnConfig.parseUri(uri)?.let { c ->
                                        XrayJsonGenerator.generateConfig(c, localPort = 10808)
                                    }
                                }.getOrNull()
                                if (json != null) configs[uri] = json else invalid += uri
                            }
                            if (invalid.isNotEmpty()) {
                                verdicts = invalid.associateWith {
                                    IranProfileTester.Verdict(IranProfileTester.Level.FAIL, 0, "کانفیگ نامعتبر")
                                }
                            }
                            // Four cores at a time, YouTube as the judge -- the same verdict the
                            // Iran profiles screen gets, so "ok" here means "passes the filter".
                            IranProfileTester.testAll(context, configs) { id, v ->
                                verdicts = verdicts + (id to v)
                            }
                            testing = false
                            val good = configs.keys.count {
                                verdicts[it]?.level == IranProfileTester.Level.OK ||
                                    verdicts[it]?.level == IranProfileTester.Level.PARTIAL
                            }
                            toast(context, tr("تست تمام شد: $good قابل ذخیره", "Done: $good worth saving"))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    MmaSecondary(tr("ذخیرهٔ سالم‌ها", "Save the survivors"), enabled = saveable.isNotEmpty() && !testing) {
                        val nodes = saveable.map { createNodeFromUri(it) }
                        val added = NodeManager(context).addNodes(nodes, tr("شکارچی کانفیگ", "Config Hunter"))
                        toast(context, tr("$added کانفیگ ذخیره شد", "$added configs saved"))
                    }
                }
            }
        }

        item { ListSectionTitle(count = links.size) }
        links.forEach { uri ->
            item {
                MmaCard {
                    val v = verdicts[uri]
                    val (color, label) = when (v?.level) {
                        IranProfileTester.Level.OK -> MmaGreen to tr("سالم", "OK")
                        IranProfileTester.Level.PARTIAL -> MmaAmber to tr("نیمه‌سالم", "Partial")
                        IranProfileTester.Level.FAIL -> MmaRed to tr("خراب", "Dead")
                        null -> MmaAmber to tr("در صف", "Waiting")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(createNodeFromUri(uri).name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            Text(uri.take(72) + if (uri.length > 72) "…" else "",
                                fontSize = 11.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (v != null && v.ms > 0) "$label · ${v.ms}ms" else label,
                            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color,
                        )
                    }
                    if (!v?.why.isNullOrEmpty()) {
                        MmaNote(v!!.why)
                    }
                }
            }
        }

        if (links.isEmpty() && sources.isEmpty() && !fetching) {
            item {
                MmaCard {
                    MmaNote(tr(
                        "منابع را بنویسید و «دریافت و استخراج» را بزنید. هر کانفیگ قبل از ذخیره با یک هستهٔ واقعی روی یوتیوب آزموده می‌شود؛ چیزی که از فیلتر رد نشود ذخیره نمی‌شود.",
                        "Write your sources and tap Fetch. Every config is tried with a real core against YouTube before saving; anything that cannot pass the filter is not saved.",
                    ))
                }
            }
        }
    }
}
