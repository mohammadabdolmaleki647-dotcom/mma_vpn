package com.mlmvpn.scanner.ui.tutorial

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
import com.mlmvpn.scanner.ui.mma.MmaSecondary
import com.mlmvpn.scanner.utils.tr

/**
 * One guide's body — the numbered steps every guide renders with — as a LazyListScope
 * extension so both the guide hub (its own screen) and the per-screen guide button
 * ([com.mlmvpn.scanner.ui.mma.MmaScreen]'s `guideId` overlay) draw the exact same content.
 * A guide is written once and shown in both places; they cannot drift apart.
 */
fun LazyListScope.GuideDetailBody(guide: Guide, onClose: () -> Unit) {
    item {
        MmaCard {
            Text(tr("کِی از این روش استفاده کنیم؟", "When to use it"), fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            MmaNote(guide.whenTo)
        }
    }
    guide.steps.forEachIndexed { i, step ->
        item {
            MmaCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${i + 1}",
                        fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        color = MmaGreen,
                        modifier = Modifier
                            .size(28.dp)
                            .padding(top = 2.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(step, fontSize = 14.sp, lineHeight = 22.sp)
                }
            }
        }
    }
    guide.tip?.let { tip ->
        item {
            MmaCard {
                Text(tr("نکته", "Tip"), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                MmaNote(tip)
            }
        }
    }
    item {
        MmaSecondary(tr("بستن", "Close"), modifier = Modifier.fillMaxWidth()) { onClose() }
    }
}
