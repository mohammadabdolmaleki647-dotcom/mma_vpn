package com.mlmvpn.scanner.ui.mma

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.mlmvpn.scanner.ui.theme.Nova
import com.mlmvpn.scanner.ui.theme.novaCanvas
import com.mlmvpn.scanner.ui.theme.novaSurface
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.ui.FloatingHeaderLayout
import com.mlmvpn.scanner.ui.tutorial.GuideDetailBody
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.mlmvpn.scanner.utils.IpEcho
import com.mlmvpn.scanner.utils.tr

/**
 * The shared kit the MMA engine screens (Argo, Configs, Direct, Hysteria 2, Smart Connect, Lab…)
 * are drawn with, in the app's Nova look (Round 32): the violet-glow page, lifted Nova surfaces,
 * white type with one secondary grey tier, and the violet→sky connect button.
 *
 * Readability rule: the page sets the content colour to [MmaText] once, so a Text without a colour
 * is white on every surface here -- before Round 32 such a Text fell back to Material's default
 * black and disappeared into the dark page (the «کانفیگز» complaint).
 */

val MmaGreen = Color(0xFF2EE59D)
val MmaRed = Color(0xFFFF5C6C)
val MmaAmber = Color(0xFFFFB547)
/** The accent: Gold Night gold (1.5.0; was Nova violet). */
val MmaAccent = Nova.Violet
val MmaSky = Nova.Sky
/** Primary type: near white. */
val MmaText = Color(0xFFF4F6FB)
/** Secondary type: readable grey on every Nova surface (≈ 8:1 on Nova.Surface). */
val MmaTextDim = Color(0xFFB4BDD0)

@Composable
fun MmaScreen(
    title: String,
    onBack: () -> Unit,
    guideId: String? = null,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
    /** A control on the trailing edge of the header (a settings gear, a sources button…). */
    trailing: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    MmaFrame(title, onBack, guideId, trailing) { top ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = top + 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/**
 * The gold header and the moving page with no list of its own: [body] gets the header's height
 * and lays out the rest -- for pages that hold their own lazy list (a long server list), which
 * cannot sit inside [MmaScreen]'s.
 */
@Composable
fun MmaFixedScreen(
    title: String,
    onBack: () -> Unit,
    guideId: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    MmaFrame(title, onBack, guideId, trailing) { top ->
        Column(Modifier.fillMaxSize().padding(top = top + 6.dp), content = content)
    }
}

@Composable
private fun MmaFrame(
    title: String,
    onBack: () -> Unit,
    guideId: String?,
    trailing: (@Composable () -> Unit)?,
    body: @Composable (androidx.compose.ui.unit.Dp) -> Unit,
) {
    // Per-screen guide button: the same body the guide hub shows, drawn as a full-screen
    // overlay so «راهنما» is one tap from inside every method's own page.
    var showGuide by remember { mutableStateOf(false) }
    if (showGuide && guideId != null) {
        val g = com.mlmvpn.scanner.ui.tutorial.ConnectGuides.forId(guideId)
        if (g != null) {
            MmaScreen(title = g.fa, onBack = { showGuide = false }) {
                GuideDetailBody(g) { showGuide = false }
            }
            return
        }
    }

    // Hidden tabs stay composed (AppScreen's offset pattern): only the visible one takes Back.
    BackHandler(enabled = com.mlmvpn.scanner.ui.LocalTabVisible.current) { onBack() }
    CompositionLocalProvider(LocalContentColor provides MmaText) {
        Box(Modifier.fillMaxSize().novaCanvas()) {
            FloatingHeaderLayout(
                header = {
                    Column(Modifier.fillMaxWidth().background(Nova.canvas.copy(alpha = 0.92f))) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HeaderButton(Icons.Default.ArrowBack, tr("بازگشت", "Back"), onBack)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                title, fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp,
                                color = MmaText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                            )
                            if (trailing != null) {
                                Spacer(Modifier.width(8.dp))
                                trailing()
                            }
                            // Only a guide that exists gets a button: a dead «راهنما» is worse than none.
                            if (guideId != null && com.mlmvpn.scanner.ui.tutorial.ConnectGuides.forId(guideId) != null) {
                                Spacer(Modifier.width(8.dp))
                                HeaderButton(Icons.Default.MenuBook, tr("راهنما", "Guide")) { showGuide = true }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.5.dp)
                                .background(Brush.horizontalGradient(listOf(Color.Transparent, Nova.GoldDeep, Nova.GoldLight, Nova.GoldDeep, Color.Transparent))),
                        )
                    }
                },
            ) { top -> body(top) }
        }
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(38.dp)
            .novaSurface(CircleShape, raised = true)
            .bounceClick(pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = MmaText, modifier = Modifier.size(18.dp)) }
}

/**
 * [MmaScreen] for a page written as one column (the iOS-style pages): the same gold header and
 * moving page, the content edge to edge so blocks that bring their own 16 dp margins keep them.
 * Wrap Mma cards in [EnginePad]. The content must not hold a vertical lazy list of its own.
 */
@Composable
fun MmaColumnScreen(
    title: String,
    onBack: () -> Unit,
    guideId: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    MmaScreen(title = title, onBack = onBack, guideId = guideId, horizontalPadding = 0.dp, trailing = trailing) {
        item { Column(Modifier.fillMaxWidth(), content = content) }
    }
}

/** Mma cards inside an edge-to-edge [MmaColumnScreen]: 16 dp margins, 14 dp between them. */
@Composable
fun EnginePad(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

/** A round header button for [MmaScreen]'s trailing slot. */
@Composable
fun MmaHeaderIcon(icon: ImageVector, label: String, onClick: () -> Unit) = HeaderButton(icon, label, onClick)

/** A Nova surface card. [accent] adds a soft glow of that colour along its top edge. */
@Composable
fun MmaCard(modifier: Modifier = Modifier, accent: Color? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    CompositionLocalProvider(LocalContentColor provides MmaText) {
        Box(modifier.fillMaxWidth().novaSurface(shape)) {
            if (accent != null) {
                Box(
                    Modifier.matchParentSize().background(
                        Brush.verticalGradient(listOf(accent.copy(alpha = 0.16f), Color.Transparent), endY = 260f),
                    ),
                )
            }
            Column(Modifier.padding(16.dp)) { content() }
        }
    }
}

@Composable
fun MmaStatus(color: Color, title: String, detail: String? = null) {
    Column {
        Row(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(color.copy(alpha = 0.16f))
                .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = color)
        }
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(detail, fontSize = 13.sp, color = MmaTextDim, lineHeight = 19.sp)
        }
    }
}

@Composable
fun MmaPrimary(text: String, connected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    // Round 35: the colours glide between connect (gold) and disconnect (red), a light sheen runs
    // across the gold button, and it springs under the finger.
    val top by androidx.compose.animation.animateColorAsState(
        when { !enabled -> Color(0xFF2A261F); connected -> Color(0xFFF87171); else -> Color(0xFFF8D58A) },
        androidx.compose.animation.core.tween(450), label = "primaryTop",
    )
    val mid by androidx.compose.animation.animateColorAsState(
        when { !enabled -> Color(0xFF26231C); connected -> Color(0xFFE94848); else -> Nova.Gold },
        androidx.compose.animation.core.tween(450), label = "primaryMid",
    )
    val low by androidx.compose.animation.animateColorAsState(
        when { !enabled -> Color(0xFF221F19); connected -> Color(0xFFDC2626); else -> Nova.GoldDeep },
        androidx.compose.animation.core.tween(450), label = "primaryLow",
    )
    val sheen = rememberMotionClock(enabled && !connected)
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .bounceClick(enabled = enabled, pressedScale = 0.96f, onClick = onClick)
            .clip(RoundedCornerShape(999.dp))
            .background(Brush.verticalGradient(listOf(top, mid, low)))
            .drawWithContent {
                drawContent()
                if (enabled && !connected) {
                    val f = (sheen.value * 0.32f) % 1.6f - 0.3f
                    val x = size.width * f
                    drawRect(
                        Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.28f), Color.Transparent),
                            start = androidx.compose.ui.geometry.Offset(x - 60f, 0f),
                            end = androidx.compose.ui.geometry.Offset(x + 60f, size.height),
                        ),
                    )
                }
            }
            .border(1.dp, Color.White.copy(alpha = if (enabled) 0.18f else 0.06f), RoundedCornerShape(999.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
            color = when { !enabled -> MmaTextDim; connected -> Color.White; else -> Nova.OnGold },
        )
    }
}

@Composable
fun MmaSecondary(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier
            .heightIn(min = 42.dp)
            .bounceClick(enabled = enabled, onClick = onClick)
            .clip(shape)
            .background(if (enabled) MmaAccent.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (enabled) MmaAccent.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.10f), shape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (enabled) Nova.GoldLight else MmaTextDim.copy(alpha = 0.6f),
        )
    }
}

@Composable
fun MmaNote(text: String) {
    Text(text, fontSize = 13.sp, color = MmaTextDim, lineHeight = 20.sp)
}

/** A section title inside a card: bold white, with an optional grey line under it. */
@Composable
fun MmaTitle(title: String, subtitle: String? = null) {
    Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MmaText)
    if (!subtitle.isNullOrBlank()) {
        Spacer(Modifier.height(2.dp))
        Text(subtitle, fontSize = 12.sp, color = MmaTextDim, lineHeight = 17.sp)
    }
}

/** A filter/choice chip: violet when on (or [color]), a quiet Nova pill when off. */
@Composable
fun MmaChip(text: String, selected: Boolean, color: Color = MmaAccent, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    val fill by androidx.compose.animation.animateColorAsState(
        if (selected) color.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.05f), androidx.compose.animation.core.tween(260), label = "chipFill",
    )
    val rim by androidx.compose.animation.animateColorAsState(
        if (selected) color else Color.White.copy(alpha = 0.12f), androidx.compose.animation.core.tween(260), label = "chipRim",
    )
    Box(
        Modifier
            .bounceClick(pressedScale = 0.92f, onClick = onClick)
            .clip(shape)
            .background(fill)
            .border(1.dp, rim, shape)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    ) {
        Text(
            (if (selected) "✓ " else "") + text, fontSize = 12.5.sp, maxLines = 1,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) (if (color == MmaAccent) Nova.GoldLight else Color.White) else MmaTextDim,
        )
    }
}

/** A number tile: big value in [color], label under it. */
@Composable
fun MmaStat(value: String, label: String, color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.28f), shape)
            .then(if (onClick != null) Modifier.bounceClick(onClick = onClick) else Modifier)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The number rolls when it changes (a count going up while a scan runs).
        androidx.compose.animation.AnimatedContent(
            targetState = value,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                    androidx.compose.animation.slideInVertically { it / 2 }) togetherWith
                    (androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) +
                        androidx.compose.animation.slideOutVertically { -it / 2 })
            },
            label = "statValue",
        ) { v ->
            Text(v, color = color, fontWeight = FontWeight.Black, fontSize = 20.sp, maxLines = 1)
        }
        Text(label, fontSize = 11.sp, color = MmaTextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A labelled progress line. */
@Composable
fun MmaProgress(label: String, done: Int, total: Int, color: Color = MmaAccent) {
    Text(label, fontSize = 12.sp, color = MmaTextDim)
    Spacer(Modifier.height(6.dp))
    val f = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))) {
        Box(
            Modifier.fillMaxWidth(f).height(6.dp).clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(color, if (color == MmaAccent) Nova.GoldLight else MmaSky))),
        )
    }
}

/** A row with a title, a grey line and a Nova switch. */
@Composable
fun MmaToggleRow(title: String, subtitle: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (enabled) MmaText else MmaTextDim)
            if (!subtitle.isNullOrBlank()) Text(subtitle, fontSize = 11.5.sp, color = MmaTextDim, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(8.dp))
        MmaSwitch(checked, enabled, onChange)
    }
}

@Composable
fun MmaSwitch(checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked, enabled = enabled, onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = MmaAccent,
            checkedBorderColor = MmaAccent,
            uncheckedThumbColor = Color(0xFF8A8478),
            uncheckedTrackColor = Color.White.copy(alpha = 0.06f),
            uncheckedBorderColor = Color.White.copy(alpha = 0.22f),
        ),
    )
}

/**
 * «آی‌پی من چیست؟» — one row, any screen: asks the echo service through the LIVE tunnel
 * (the session's own SOCKS inbound, see [com.mlmvpn.scanner.utils.IpEcho]) and shows the
 * exit IP. Never answers from the direct path — a wrong answer here is worse than none.
 */
@Composable
fun MmaExitIpRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var ip by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        MmaSecondary(
            if (checking) tr("در حال پرسیدن…", "Asking…") else tr("آی‌پی من چیست؟", "What's my IP?"),
            enabled = !checking,
        ) {
            checking = true; ip = null; error = null
            scope.launch {
                val r = IpEcho.currentIp(context)
                checking = false
                r.fold(
                    onSuccess = { ip = it; error = null },
                    onFailure = { error = it.message ?: tr("جوابی نیامد", "No answer") },
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        when {
            ip != null -> Text(
                tr("خروجی: $ip", "Exit: $ip"),
                fontSize = 13.sp, color = MmaGreen, fontWeight = FontWeight.SemiBold,
            )
            error != null -> Text(error!!, fontSize = 12.sp, color = MmaRed, modifier = Modifier.weight(1f))
        }
    }
}

/** Runs the action after the VPN permission (asks for it the first time). */
@Composable
fun rememberVpnGate(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) pending?.invoke()
        pending = null
    }
    return { action ->
        val prep = try { VpnService.prepare(context) } catch (e: Exception) { null }
        if (prep != null) { pending = action; launcher.launch(prep) } else action()
    }
}

fun clipboardText(context: Context): String {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    return cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
}

fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("MMA", text))
    Toast.makeText(context, tr("کپی شد", "Copied"), Toast.LENGTH_SHORT).show()
}

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
