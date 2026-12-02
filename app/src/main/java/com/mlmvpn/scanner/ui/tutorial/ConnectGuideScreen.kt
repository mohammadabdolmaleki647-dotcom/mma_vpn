package com.mlmvpn.scanner.ui.tutorial

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.ui.HelpCenterScreen
import com.mlmvpn.scanner.ui.home.HomeDestinations
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
import com.mlmvpn.scanner.ui.mma.MmaScreen
import com.mlmvpn.scanner.ui.mma.MmaSecondary
import com.mlmvpn.scanner.utils.tr

/**
 * The guide hub: every app on the board, one connection guide each -- pick an app, get numbered
 * steps that start from "open the screen" and end at a green status. The general help centre
 * (FAQ) stays reachable from the bottom of the list.
 */
@Composable
fun ConnectGuideScreen(onBack: () -> Unit) {
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }

    if (showHelp) {
        HelpCenterScreen(onDismiss = { showHelp = false })
        return
    }

    val guide = selectedId.takeIf { it.isNotEmpty() }?.let { ConnectGuides.forId(it) }
    if (guide != null) {
        MmaScreen(title = guide.fa, onBack = { selectedId = "" }) {
            GuideDetailBody(guide) { selectedId = "" }
        }
        return
    }

    MmaScreen(title = tr("راهنماها", "Guides"), onBack = onBack) {
        item {
            MmaCard {
                MmaNote(tr(
                    "برنامه را انتخاب کن تا مراحل اتصالش را قدم‌به‌قدم ببینی؛ از باز کردن صفحه تا وضعیت سبز.",
                    "Pick an app to see its connection steps, from opening the screen to a green status.",
                ))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(tr("جست‌وجو…", "Search…"), fontSize = 13.sp) },
                    singleLine = true,
                )
            }
        }
        items(ConnectGuides.search(query), key = { it.id }) { g ->
            val home = HomeDestinations.gridById(g.id) ?: HomeDestinations.DOCK.firstOrNull { it.id == g.id }
            MmaCard {
                Row(
                    Modifier.fillMaxWidth().clickable { selectedId = g.id },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        home?.icon ?: Icons.Default.MenuBook,
                        contentDescription = null,
                        tint = home?.tint ?: MmaGreen,
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                        Text(g.fa, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(g.whenTo, fontSize = 12.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }
        item {
            MmaSecondary(tr("مرکز راهنمای عمومی (سؤالات متداول)", "General help centre (FAQ)"), modifier = Modifier.fillMaxWidth()) {
                showHelp = true
            }
        }
    }
}
