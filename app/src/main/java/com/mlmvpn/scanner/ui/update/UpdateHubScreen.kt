package com.mlmvpn.scanner.ui.update

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.local.CoreStore
import com.mlmvpn.scanner.local.EngineUpdates
import com.mlmvpn.scanner.ui.settings.Ios
import com.mlmvpn.scanner.ui.settings.IosScreen
import com.mlmvpn.scanner.ui.settings.SettingsActionRow
import com.mlmvpn.scanner.ui.settings.SettingsGroup
import com.mlmvpn.scanner.ui.settings.SettingsSectionHeader
import com.mlmvpn.scanner.update.UpdateChecker
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * «آپدیت»: the app's store. Every part that can be updated on its own is updated on its own.
 *
 *  * The app (its code and screens): the latest release of BuildConfig.UPDATE_REPO (UpdateChecker).
 *    When the release carries a patch from the APK installed here, only the changed parts are
 *    downloaded and the new APK is rebuilt on the phone (ApkPatch); else the whole APK.
 *  * Every core, one by one: MMA's signed store list ([CoreStore]). Only that core is downloaded; it
 *    is checked, started once and used from the next connection, until «برگرداندن».
 *  * Aether and Geph, straight from their developers ([EngineUpdates]).
 *  * Libraries tied to the app's own code arrive with the app.
 *
 * Free, and no MMA server: every download is a plain GitHub file (or Geph's own mirrors).
 */
@Composable
fun UpdateHubScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        UpdateChecker.checkForUpdate(context, force = false)
        UpdateHub.loadCatalog(context, fetch = true)
    }
    IosScreen(title = stringResource(R.string.home_update), onBack = onBack) {
        Text(
            stringResource(R.string.update_hub_intro),
            color = Ios.SecondaryLabel,
            fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        )
        AppSection()
        WhatsNewSection()
        StoreSection()
        SettingsSectionHeader(stringResource(R.string.update_hub_developer))
        for (engine in EngineUpdates.UPDATABLE) EngineCard(engine)
        WithAppSection()
        Spacer(Modifier.height(32.dp))
    }
}

internal fun mb(bytes: Long): String =
    if (bytes >= 1024 * 1024) String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    else "${(bytes + 1023) / 1024} KB"

// ── the app ────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun AppSection() {
    val context = LocalContext.current
    val state by UpdateChecker.state.collectAsState()
    val progress by UpdateChecker.downloadProgressFlow.collectAsState()
    val error by UpdateHub.appError.collectAsState()
    val installed = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }

    SettingsSectionHeader(stringResource(R.string.update_hub_app))
    SettingsGroup {
        Column(Modifier.padding(16.dp)) {
            Text("MMA", color = Ios.Label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Line(stringResource(R.string.update_hub_in_use, installed))
            val status = when (val s = state) {
                is UpdateChecker.State.Idle -> if (UpdateChecker.enabled) null else tr("بررسی به‌روزرسانی در این نسخه خاموش است.", "Update checking is turned off in this build.")
                is UpdateChecker.State.Checking -> stringResource(R.string.update_hub_checking)
                is UpdateChecker.State.UpToDate -> stringResource(R.string.update_hub_up_to_date)
                is UpdateChecker.State.Available -> stringResource(R.string.update_hub_new_version, s.info.versionName)
                is UpdateChecker.State.Failed -> tr("بررسی نشد: ", "Could not check: ") + s.reason
            }
            status?.let { Line(it, if (state is UpdateChecker.State.Available) Ios.Green else Ios.SecondaryLabel) }
            (state as? UpdateChecker.State.Available)?.info?.let { info ->
                if (info.patch != null) Line(stringResource(R.string.update_hub_patch_size, mb(info.patch.size), mb(info.apkSizeBytes)), Ios.Green)
                else if (info.apkSizeBytes > 0) Line(stringResource(R.string.update_hub_download_size, mb(info.apkSizeBytes)))
            }
            progress?.let { if (it in 0..99) Line(tr("دانلود: ", "Downloading: ") + "$it٪") }
            error?.let { Line(it, Ios.Red) }
        }
        Separator()
        val s = state
        if (s is UpdateChecker.State.Available) {
            SettingsActionRow(
                label = stringResource(R.string.update_hub_install, s.info.versionName),
                icon = Icons.Default.SystemUpdate,
                tint = Ios.Green,
                busy = progress != null && progress != 100,
            ) {
                UpdateHub.appError.value = null
                UpdateChecker.startDownload(context, s.info) { UpdateHub.appError.value = it }
            }
            Separator()
        }
        SettingsActionRow(
            label = stringResource(R.string.update_hub_check),
            icon = Icons.Default.Refresh,
            tint = Ios.Blue,
            busy = state is UpdateChecker.State.Checking,
        ) {
            UpdateHub.checkApp(context)
        }
    }
}

// ── what changed (Round 31) ─────────────────────────────────────────────────────────────────────

/**
 * «چه چیزهایی آپدیت شد»: the new version's own notes when one is waiting (from its GitHub release),
 * then what the installed version brought (the in-app changelog), older versions one tap away.
 */
@Composable
private fun WhatsNewSection() {
    val context = LocalContext.current
    val state by UpdateChecker.state.collectAsState()
    val isFa = com.mlmvpn.scanner.utils.AppLocaleManager.isFarsi()
    val versions = remember(isFa) { com.mlmvpn.scanner.ui.changelogVersions(isFa) }
    val installed = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    var older by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }

    (state as? UpdateChecker.State.Available)?.info?.let { info ->
        val lines = info.changelog.map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.take(16)
        if (lines.isNotEmpty()) {
            SettingsSectionHeader(tr("تغییرات نسخهٔ ${info.versionName}", "What's new in ${info.versionName}"))
            SettingsGroup {
                Column(Modifier.padding(16.dp)) {
                    lines.forEach { l ->
                        Text(
                            "• " + l.removePrefix("- ").removePrefix("* ").replace("**", ""),
                            color = Ios.Label, fontSize = 13.sp, lineHeight = 20.sp,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }

    val current = versions.firstOrNull { installed.isNotBlank() && it.versionTitle.endsWith(installed.substringBefore('-')) } ?: versions.firstOrNull()
    if (current != null) {
        SettingsSectionHeader(tr("چه چیزهایی آپدیت شد", "What was updated") + " · " + current.versionTitle)
        SettingsGroup {
            current.items.forEachIndexed { i, item ->
                if (i > 0) Separator()
                ChangeRow(item)
            }
        }
        val rest = versions.filter { it !== current }
        if (rest.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            SettingsGroup {
                SettingsActionRow(
                    label = if (older) tr("بستن نسخه‌های قبلی", "Hide older versions") else tr("نسخه‌های قبلی (${rest.size})", "Older versions (${rest.size})"),
                    icon = Icons.Default.Restore,
                    tint = Ios.Blue,
                ) { older = !older }
            }
            if (older) {
                rest.forEach { v ->
                    SettingsSectionHeader(v.versionTitle)
                    SettingsGroup {
                        v.items.forEachIndexed { i, item ->
                            if (i > 0) Separator()
                            ChangeRow(item)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangeRow(item: com.mlmvpn.scanner.ui.ChangelogItem) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Icon(item.icon, contentDescription = null, tint = Ios.Blue, modifier = Modifier.size(20.dp).padding(top = 2.dp))
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = Ios.Label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(item.description, color = Ios.SecondaryLabel, fontSize = 13.sp, lineHeight = 20.sp)
        }
    }
}

// ── the store: every core on its own ───────────────────────────────────────────────────────────

@Composable
private fun StoreSection() {
    val context = LocalContext.current
    val store by UpdateHub.store.collectAsState()
    val pkgs by UpdateHub.pkgs.collectAsState()
    val catalog = store.catalog ?: remember { CoreStore.cached(context) ?: CoreStore.bundled(context) }
    val updatable = catalog.packages.filter { it.updatable }
    // An on-demand core nobody downloaded is offered on its own card, never in «update all».
    val updates = updatable.filter { CoreStore.isUpdate(context, it) && !CoreStore.notDownloaded(context, it) }

    SettingsSectionHeader(stringResource(R.string.update_hub_store))
    SettingsGroup {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.update_hub_store_note), color = Ios.SecondaryLabel, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Line(stringResource(R.string.update_hub_list_from, catalog.sequence.toInt(), catalog.issued.take(10)))
            when {
                store.busy -> Line(stringResource(R.string.update_hub_checking))
                store.error != null -> Line(tr("فهرست استور گرفته نشد: ", "Could not get the store list: ") + store.error, Ios.Red)
                store.catalog != null && updates.isEmpty() -> Line(stringResource(R.string.update_hub_store_none), Ios.Green)
                updates.isNotEmpty() -> Line(updates.joinToString("، ") { it.title }, Ios.Green)
            }
        }
        Separator()
        if (updates.size > 1) {
            SettingsActionRow(
                label = stringResource(R.string.update_hub_update_all, updates.size) + " · " + mb(updates.sumOf { it.downloadSize() }),
                icon = Icons.Default.CloudDownload,
                tint = Ios.Green,
                enabled = pkgs.values.none { it.busy },
            ) { UpdateHub.installAll(context, updates) }
            Separator()
        }
        SettingsActionRow(
            label = stringResource(R.string.update_hub_store_check),
            icon = Icons.Default.Refresh,
            tint = Ios.Blue,
            busy = store.busy,
        ) { UpdateHub.loadCatalog(context, fetch = true) }
    }
    Spacer(Modifier.height(12.dp))
    SettingsGroup {
        updatable.forEachIndexed { i, pkg ->
            if (i > 0) Separator()
            PackageRow(pkg, pkgs[pkg.id] ?: UpdateHub.EngineState())
        }
    }
}

@Composable
private fun PackageRow(pkg: CoreStore.Pkg, st: UpdateHub.EngineState) {
    val context = LocalContext.current
    val bundled = CoreStore.bundled(context).pkg(pkg.id)
    val active = CoreStore.activeFile(context, pkg.id, pkg.filesHere()?.firstOrNull()?.lib ?: "") != null
    val inUse = if (active) CoreStore.installedVersion(context, pkg.id) else bundled?.version
    val shipped = bundled != null && pkg.filesHere()?.all { EngineUpdates.shipped(context, it.lib) } == true
    val update = CoreStore.isUpdate(context, pkg)
    val fresh = CoreStore.notDownloaded(context, pkg)
    val why = CoreStore.unsupported(pkg)

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (update) Icons.Default.CloudDownload else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = when {
                    why != null -> Ios.SecondaryLabel
                    update -> Ios.Green
                    else -> Ios.Blue
                },
                modifier = Modifier.size(18.dp),
            )
            Text(pkg.title, color = Ios.Label, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        }
        val where = when {
            active -> stringResource(R.string.update_hub_downloaded)
            fresh -> tr("فقط از استور — هنوز دانلود نشده", "Store only — not downloaded yet")
            shipped -> stringResource(R.string.update_hub_shipped)
            else -> stringResource(R.string.update_hub_missing)
        }
        Line(if (inUse != null && (active || shipped)) stringResource(R.string.update_hub_in_use, inUse) + " · " + where else where,
            if (!active && !shipped && !fresh && why == null) Ios.Orange else Ios.SecondaryLabel)
        why?.let { Line(it, Ios.Orange) }
        if (update && !fresh) Line(stringResource(R.string.update_hub_new_version, pkg.version) + " · " + mb(pkg.downloadSize()), Ios.Green)
        if (fresh) Line(tr("نسخهٔ ${pkg.version} · ${mb(pkg.downloadSize())}", "Version ${pkg.version} · ${mb(pkg.downloadSize())}"))
        st.progress?.let { Line(tr("دانلود: ", "Downloading: ") + it) }
        st.message?.let { Line(it, if (st.error) Ios.Red else Ios.Green) }
    }
    if (update) {
        SettingsActionRow(
            label = if (fresh) tr("دانلود", "Download") + " · " + mb(pkg.downloadSize())
                else stringResource(R.string.update_hub_install, pkg.version),
            icon = Icons.Default.CloudDownload,
            tint = Ios.Green,
            busy = st.busy,
        ) { UpdateHub.installPkg(context, pkg) }
    }
    if (active) {
        SettingsActionRow(
            label = stringResource(R.string.update_hub_revert),
            icon = Icons.Default.Restore,
            tint = Ios.Orange,
            enabled = !st.busy,
        ) { UpdateHub.revertPkg(context, pkg) }
    }
}

// ── straight from the developer ────────────────────────────────────────────────────────────────

@Composable
private fun EngineCard(engine: EngineUpdates.Engine) {
    val context = LocalContext.current
    val all by UpdateHub.engines.collectAsState()
    val st = all[engine.id] ?: UpdateHub.EngineState()
    val downloaded = EngineUpdates.installedVersion(context, engine.id)
        ?.takeIf { EngineUpdates.activeFile(context, engine.id, engine.lib) != null }
    val current = EngineUpdates.currentVersion(context, engine.id)
    val shipped = EngineUpdates.shipped(context, engine.lib)

    SettingsGroup(modifier = Modifier.padding(bottom = 12.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(engine.title, color = Ios.Label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            when {
                downloaded != null -> Line(stringResource(R.string.update_hub_in_use, downloaded) + " · " + stringResource(R.string.update_hub_downloaded))
                shipped || current != null -> Line(stringResource(R.string.update_hub_in_use, current ?: "?"))
                else -> Line(stringResource(R.string.update_hub_missing), Ios.Orange)
            }
            st.latest?.let { latest ->
                val newer = EngineUpdates.isNewer(context, latest)
                Line(
                    if (newer) stringResource(R.string.update_hub_new_version, latest.version) else stringResource(R.string.update_hub_up_to_date),
                    if (newer) Ios.Green else Ios.SecondaryLabel,
                )
            }
            st.progress?.let { Line(tr("دانلود: ", "Downloading: ") + it) }
            st.message?.let { Line(it, if (st.error) Ios.Red else Ios.Green) }
        }
        Separator()
        val latest = st.latest
        if (latest != null && EngineUpdates.isNewer(context, latest)) {
            SettingsActionRow(
                label = stringResource(R.string.update_hub_install, latest.version),
                icon = Icons.Default.CloudDownload,
                tint = Ios.Green,
                busy = st.busy,
            ) { UpdateHub.install(context, latest) }
            Separator()
        }
        SettingsActionRow(
            label = stringResource(R.string.update_hub_check),
            icon = Icons.Default.Refresh,
            tint = Ios.Blue,
            busy = st.busy,
        ) { UpdateHub.check(context, engine) }
        if (downloaded != null) {
            Separator()
            SettingsActionRow(
                label = stringResource(R.string.update_hub_revert),
                icon = Icons.Default.Restore,
                tint = Ios.Orange,
                enabled = !st.busy,
            ) { UpdateHub.revert(context, engine) }
        }
    }
}

// ── tied to the app ────────────────────────────────────────────────────────────────────────────

@Composable
private fun WithAppSection() {
    val context = LocalContext.current
    val tied = remember { CoreStore.bundled(context).packages.filter { !it.updatable } }
    SettingsSectionHeader(stringResource(R.string.update_hub_with_app))
    SettingsGroup {
        val names = listOf(tr("کد و صفحه‌های برنامه", "The app's code and screens"), "Xray", "Psiphon", "Windscribe") + tied.map { it.title }
        Text(
            names.joinToString(" · "),
            color = Ios.Label, fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
    }
    Text(
        stringResource(R.string.update_hub_with_app_note),
        color = Ios.SecondaryLabel,
        fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

@Composable
private fun Line(text: String, color: androidx.compose.ui.graphics.Color = Ios.SecondaryLabel) {
    Text(text, color = color, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
}

// ── state that outlives the screen: a download keeps going when the user looks elsewhere ──────────

object UpdateHub {
    data class EngineState(
        val busy: Boolean = false,
        val latest: EngineUpdates.Latest? = null,
        val progress: String? = null,
        val message: String? = null,
        val error: Boolean = false,
    )

    data class StoreState(
        val busy: Boolean = false,
        val catalog: CoreStore.Catalog? = null,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _engines = MutableStateFlow<Map<String, EngineState>>(emptyMap())
    val engines: StateFlow<Map<String, EngineState>> = _engines.asStateFlow()
    private val _pkgs = MutableStateFlow<Map<String, EngineState>>(emptyMap())
    val pkgs: StateFlow<Map<String, EngineState>> = _pkgs.asStateFlow()
    private val _store = MutableStateFlow(StoreState())
    val store: StateFlow<StoreState> = _store.asStateFlow()
    val appError = MutableStateFlow<String?>(null)

    private fun set(id: String, f: (EngineState) -> EngineState) =
        _engines.update { it + (id to f(it[id] ?: EngineState())) }

    private fun setPkg(id: String, f: (EngineState) -> EngineState) =
        _pkgs.update { it + (id to f(it[id] ?: EngineState())) }

    fun checkApp(context: Context) {
        val app = context.applicationContext
        appError.value = null
        scope.launch { UpdateChecker.checkForUpdate(app, force = true) }
    }

    /** The signed store list: the last one fetched at once, then (when [fetch]) a fresh one. */
    fun loadCatalog(context: Context, fetch: Boolean) {
        val app = context.applicationContext
        if (_store.value.busy) return
        _store.update { it.copy(busy = fetch, error = null, catalog = it.catalog ?: CoreStore.cached(app)) }
        if (!fetch) return
        scope.launch {
            try {
                val cat = CoreStore.fetch(app)
                _store.value = StoreState(catalog = cat)
            } catch (e: Exception) {
                _store.update { it.copy(busy = false, error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun installPkg(context: Context, pkg: CoreStore.Pkg) {
        val app = context.applicationContext
        scope.launch { installPkgNow(app, pkg) }
    }

    fun installAll(context: Context, pkgs: List<CoreStore.Pkg>) {
        val app = context.applicationContext
        for (p in pkgs) setPkg(p.id) { it.copy(busy = true, message = null, error = false, progress = "…") }
        scope.launch { for (p in pkgs) installPkgNow(app, p) }
    }

    private fun installPkgNow(app: Context, pkg: CoreStore.Pkg) {
        setPkg(pkg.id) { it.copy(busy = true, message = null, error = false, progress = "…") }
        try {
            var lastShown = -1L
            val v = CoreStore.install(app, pkg, { got, total ->
                val step = got / (256 * 1024)
                if (step != lastShown) {
                    lastShown = step
                    val text = if (total > 0) "${got * 100 / total}٪ (${mb(got)} / ${mb(total)})" else mb(got)
                    setPkg(pkg.id) { it.copy(progress = text) }
                }
            })
            setPkg(pkg.id) {
                it.copy(
                    busy = false, progress = null, error = false,
                    message = tr("نسخهٔ $v نصب شد و از اتصال بعدی استفاده می‌شود.", "Version $v is installed and is used from the next connection."),
                )
            }
        } catch (e: Exception) {
            setPkg(pkg.id) { it.copy(busy = false, progress = null, message = e.message ?: e.javaClass.simpleName, error = true) }
        }
    }

    fun revertPkg(context: Context, pkg: CoreStore.Pkg) {
        CoreStore.remove(context.applicationContext, pkg.id)
        setPkg(pkg.id) {
            it.copy(message = tr("نسخهٔ همراه برنامه دوباره استفاده می‌شود.", "The copy that came with the app is used again."), error = false)
        }
    }

    fun check(context: Context, engine: EngineUpdates.Engine) {
        val app = context.applicationContext
        set(engine.id) { it.copy(busy = true, message = null, error = false) }
        scope.launch {
            try {
                val latest = EngineUpdates.check(app, engine)
                set(engine.id) { it.copy(busy = false, latest = latest) }
            } catch (e: Exception) {
                set(engine.id) { it.copy(busy = false, message = e.message ?: e.javaClass.simpleName, error = true) }
            }
        }
    }

    fun install(context: Context, latest: EngineUpdates.Latest) {
        val app = context.applicationContext
        val id = latest.engine.id
        set(id) { it.copy(busy = true, message = null, error = false, progress = "…") }
        scope.launch {
            try {
                var lastShown = -1L
                val v = EngineUpdates.install(app, latest, { got, total ->
                    val m = got / (1024 * 1024)
                    if (m != lastShown) {
                        lastShown = m
                        val text = if (total > 0) "${got * 100 / total}٪ (${mb(got)} / ${mb(total)})" else mb(got)
                        set(id) { it.copy(progress = text) }
                    }
                }, { false })
                set(id) {
                    it.copy(
                        busy = false, progress = null, error = false,
                        message = tr("نسخهٔ $v نصب شد و از اتصال بعدی استفاده می‌شود.", "Version $v is installed and is used from the next connection."),
                    )
                }
            } catch (e: Exception) {
                set(id) { it.copy(busy = false, progress = null, message = e.message ?: e.javaClass.simpleName, error = true) }
            }
        }
    }

    fun revert(context: Context, engine: EngineUpdates.Engine) {
        EngineUpdates.remove(context.applicationContext, engine.id)
        set(engine.id) {
            it.copy(message = tr("نسخهٔ همراه برنامه دوباره استفاده می‌شود.", "The copy that came with the app is used again."), error = false)
        }
    }
}
