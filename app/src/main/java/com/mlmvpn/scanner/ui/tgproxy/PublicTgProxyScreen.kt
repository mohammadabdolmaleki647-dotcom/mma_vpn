package com.mlmvpn.scanner.ui.tgproxy

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.engines.tgproxy.PublicTgProxies
import com.mlmvpn.scanner.ui.settings.Ios
import com.mlmvpn.scanner.ui.settings.IosScreen
import com.mlmvpn.scanner.ui.settings.SettingsActionRow
import com.mlmvpn.scanner.ui.settings.SettingsFooter
import com.mlmvpn.scanner.ui.settings.SettingsGroup
import com.mlmvpn.scanner.ui.settings.SettingsRow
import com.mlmvpn.scanner.ui.settings.SettingsSectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** User explicitly fetches and chooses; Telegram presents its own add-proxy confirmation. */
@Composable
fun PublicTgProxyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<PublicTgProxies.Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var attempted by remember { mutableStateOf(false) }
    val noTelegram = stringResource(R.string.public_tg_no_app)

    IosScreen(title = stringResource(R.string.public_tg_title), onBack = onBack,
        backLabel = stringResource(R.string.public_tg_back)) {
        SettingsFooter(stringResource(R.string.public_tg_warning))
        SettingsSectionHeader(stringResource(R.string.public_tg_feed))
        SettingsGroup {
            SettingsActionRow(label = stringResource(R.string.public_tg_fetch), icon = Icons.Default.Refresh,
                tint = Ios.Blue, busy = loading) {
                loading = true
                error = false
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { PublicTgProxies.fetch(context) } }
                    entries = result.getOrNull().orEmpty()
                    error = result.isFailure
                    attempted = true
                    loading = false
                }
            }
        }
        SettingsFooter(stringResource(R.string.public_tg_feed_detail))
        if (error) SettingsFooter(stringResource(R.string.public_tg_fetch_error))
        else if (attempted && entries.isEmpty()) SettingsFooter(stringResource(R.string.public_tg_empty))
        if (entries.isNotEmpty()) {
            SettingsSectionHeader(stringResource(R.string.public_tg_results))
            SettingsGroup {
                entries.forEach { entry ->
                    SettingsRow(
                        title = "${entry.host}:${entry.port}",
                        subtitle = "FakeTLS · ${entry.cover}",
                        icon = Icons.Default.Search,
                        tint = Ios.Blue,
                        onClick = {
                            val uri = Uri.Builder().scheme("tg").authority("proxy")
                                .appendQueryParameter("server", entry.host)
                                .appendQueryParameter("port", entry.port.toString())
                                .appendQueryParameter("secret", entry.secret).build()
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            } catch (_: Exception) {
                                Toast.makeText(context, noTelegram, Toast.LENGTH_LONG).show()
                            }
                        },
                    )
                }
            }
            SettingsFooter(stringResource(R.string.public_tg_choose))
        }
    }
}
