package com.mlmvpn.scanner.ui.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.ui.theme.Nova

/**
 * MMA's official Telegram channel (1.5.0): the «کانال رسمی» button at the top of the home opens it
 * straight in Telegram, and a friendly invitation pops up after the intro -- once on a fresh
 * install, and (if the user said «بعداً») at most twice more, a few days apart. Once they tap
 * «عضویت», it never asks again.
 */
object ChannelInvite {
    const val HANDLE = "official_mma"
    const val WEB_URL = "https://t.me/official_mma"

    private const val PREFS = "mma_channel"
    private const val K_JOINED = "joined"
    private const val K_SHOWN = "shown_count"
    private const val K_LAST = "last_shown"
    private const val MAX_SHOWS = 3
    private const val GAP_MS = 3L * 24 * 60 * 60 * 1000

    fun shouldShow(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getBoolean(K_JOINED, false)) return false
        val shown = p.getInt(K_SHOWN, 0)
        if (shown == 0) return true
        if (shown >= MAX_SHOWS) return false
        return now - p.getLong(K_LAST, 0L) >= GAP_MS
    }

    fun markShown(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putInt(K_SHOWN, p.getInt(K_SHOWN, 0) + 1).putLong(K_LAST, System.currentTimeMillis()).apply()
    }

    fun markJoined(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_JOINED, true).apply()
    }

    /** Telegram itself if it is installed (tg://resolve opens the channel directly), the web link otherwise. */
    fun open(context: Context) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val direct = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=$HANDLE")).addFlags(flags)
        try {
            context.startActivity(direct)
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WEB_URL)).addFlags(flags))
        } catch (_: Exception) {
            Toast.makeText(context, context.getString(R.string.tg_open_failed), Toast.LENGTH_SHORT).show()
        }
    }
}

/** The round Telegram button for the home's header. */
@Composable
fun TelegramButton(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 42.dp) {
    val context = LocalContext.current
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.03f))))
            .background(Nova.Surface.copy(alpha = 0.7f))
            .border(1.dp, Color(0xFF37BBFE).copy(alpha = 0.45f), CircleShape)
            .clickable {
                ChannelInvite.markJoined(context)
                ChannelInvite.open(context)
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.ic_telegram),
            contentDescription = stringResource(R.string.tg_channel),
            modifier = Modifier.size(size * 0.6f),
        )
    }
}

/** The invitation card, drawn over the whole app on a dark scrim. */
@Composable
fun ChannelInvitePopup(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        ChannelInvite.markShown(context)
        enter.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f * enter.value))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier
                .padding(horizontal = 22.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = enter.value
                    val s = 0.9f + 0.1f * enter.value
                    scaleX = s; scaleY = s
                    translationY = (1f - enter.value) * 40f
                }
                .clip(shape)
                .background(Color(0xFF100E0B))
                .background(
                    Brush.verticalGradient(
                        listOf(Nova.Gold.copy(alpha = 0.20f), Color.Transparent),
                        endY = 520f,
                    ),
                )
                .border(1.dp, Brush.verticalGradient(listOf(Nova.GoldLight.copy(alpha = 0.7f), Nova.Gold.copy(alpha = 0.18f))), shape)
                // Taps inside the card do not close it.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The two marks side by side: MMA's shield and Telegram's plane.
            Box(Modifier.size(width = 132.dp, height = 76.dp)) {
                Box(
                    Modifier.align(Alignment.CenterStart).size(70.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Nova.Gold.copy(alpha = 0.35f), Color.Transparent))),
                    contentAlignment = Alignment.Center,
                ) { Image(painterResource(R.drawable.ic_mma_logo), contentDescription = null, modifier = Modifier.size(52.dp)) }
                Box(
                    Modifier.align(Alignment.CenterEnd).size(70.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Color(0xFF37BBFE).copy(alpha = 0.35f), Color.Transparent))),
                    contentAlignment = Alignment.Center,
                ) { Image(painterResource(R.drawable.ic_telegram), contentDescription = null, modifier = Modifier.size(50.dp)) }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.tg_invite_title),
                color = Nova.GoldLight, fontSize = 19.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.tg_invite_body),
                color = Color(0xFFEDE9E1), fontSize = 14.sp, lineHeight = 23.sp, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text("@${ChannelInvite.HANDLE}", color = Color(0xFF6CC8FF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFFF8D58A), Nova.Gold, Nova.GoldDeep)))
                    .clickable {
                        ChannelInvite.markJoined(context)
                        ChannelInvite.open(context)
                        onDismiss()
                    },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.layout.Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Image(painterResource(R.drawable.ic_telegram), contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.tg_invite_join), color = Nova.OnGold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                    .clickable { onDismiss() },
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.tg_invite_later), color = Color(0xFFC9C3B8), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
