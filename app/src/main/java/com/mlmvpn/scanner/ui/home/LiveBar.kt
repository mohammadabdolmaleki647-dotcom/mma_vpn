package com.mlmvpn.scanner.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.data.LiveStatus
import com.mlmvpn.scanner.data.SessionTraffic
import com.mlmvpn.scanner.ui.theme.Nova
import com.mlmvpn.scanner.utils.IpEcho
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** The live figures of the running session: speed (bytes/s) and totals (bytes). */
data class LiveTraffic(val down: Long = 0, val up: Long = 0, val rx: Long = 0, val tx: Long = 0)

/**
 * Speed from the services' own counts: each [SessionTraffic.Count] carries the time it was taken,
 * so the rate is over the real gap between two samples (two seconds on the Xray family, one on
 * the transport stack), not over this screen's clock.
 */
@Composable
fun rememberLiveTraffic(active: Boolean): LiveTraffic {
    var v by remember { mutableStateOf(LiveTraffic()) }
    LaunchedEffect(active) {
        if (!active) { v = LiveTraffic(); return@LaunchedEffect }
        var prev: SessionTraffic.Count? = null
        var idle = 0
        while (true) {
            val c = SessionTraffic.count
            if (c != null && c.atMs != prev?.atMs) {
                val p = prev
                val dt = if (p != null) c.atMs - p.atMs else 0L
                val down = if (p != null && dt > 0) (c.rx - p.rx).coerceAtLeast(0) * 1000 / dt else 0L
                val up = if (p != null && dt > 0) (c.tx - p.tx).coerceAtLeast(0) * 1000 / dt else 0L
                v = LiveTraffic(down, up, c.rx, c.tx)
                prev = c
                idle = 0
            } else if (++idle >= 12) {
                // No sample for six seconds (screen just came back, or nothing moving): the speed
                // shown must not freeze on the last burst.
                v = v.copy(down = 0, up = 0)
            }
            delay(500)
        }
    }
    return v
}

/**
 * The IP to show: the session's exit address while connected (the services report it; asked
 * here through the tunnel's SOCKS port if they have not), the phone's own address otherwise.
 * Second value: true when it is the exit address.
 */
@Composable
fun rememberShownIp(up: Boolean, sessionKey: Any?): Pair<String?, Boolean> {
    val context = LocalContext.current
    val exit by LiveStatus.exitIp.collectAsState()
    var direct by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(up, sessionKey) {
        if (up) {
            delay(3_000)
            repeat(3) { i ->
                if (LiveStatus.exitIp.value != null) return@LaunchedEffect
                IpEcho.currentIp(context).getOrNull()?.let { LiveStatus.setExitIp(it); return@LaunchedEffect }
                delay(5_000L * (i + 1))
            }
        } else {
            direct = withContext(Dispatchers.IO) { directIp() }
        }
    }
    return if (up) exit to true else direct to false
}

/** The phone's own address (this app is outside the tunnel, so this is the line's address). */
private fun directIp(): String? {
    for (u in listOf("https://api.ipify.org", "https://ipv4.icanhazip.com")) {
        runCatching {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 5_000; c.readTimeout = 5_000
            try {
                val ip = c.inputStream.bufferedReader().use { it.readText() }.trim().substringBefore('\n').trim()
                if (ip.isNotEmpty() && ip.length <= 45) return ip
            } finally { c.disconnect() }
        }
    }
    return null
}

/**
 * The home's top status strip: which engine carries the connection, the IP, the live ↓/↑ speed and
 * the session totals. Drawn in the Orbit's own glass, under the name and the two satellites.
 */
@Composable
fun OrbitStatusBar(
    up: Boolean,
    busy: Boolean,
    engine: String?,
    showTraffic: Boolean,
    modifier: Modifier = Modifier,
) {
    val traffic = rememberLiveTraffic(up)
    val (ip, isExit) = rememberShownIp(up, engine)
    val dot = when {
        up -> Nova.Mint
        busy -> Color(0xFFFFA53D)
        else -> Color.White.copy(alpha = 0.35f)
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Nova.Surface.copy(alpha = 0.86f))
            .border(1.dp, (if (up) Nova.Mint else Color.White).copy(alpha = if (up) 0.25f else 0.07f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        up -> stringResource(R.string.orbit_bar_via, engine ?: "MMA")
                        busy -> engine?.let { "${stringResource(R.string.orbit_bar_connecting)} $it" } ?: stringResource(R.string.orbit_bar_connecting)
                        else -> stringResource(R.string.orbit_bar_off)
                    },
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                when {
                    ip != null && isExit -> stringResource(R.string.orbit_bar_exit_ip, ip)
                    ip != null -> stringResource(R.string.orbit_bar_your_ip, ip)
                    up || busy -> stringResource(R.string.orbit_bar_finding_ip)
                    else -> "—"
                },
                color = if (isExit && ip != null) Nova.Mint.copy(alpha = 0.9f) else Nova.TextTertiary,
                fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (up && showTraffic) {
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                Row {
                    Text("↓ ${LiveStatus.rate(traffic.down)}", color = Nova.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.width(8.dp))
                    Text("↑ ${LiveStatus.rate(traffic.up)}", color = Color(0xFF4CC9F0), fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
                Text(
                    stringResource(R.string.orbit_bar_total, LiveStatus.size(traffic.rx), LiveStatus.size(traffic.tx)),
                    color = Nova.TextTertiary, fontSize = 10.5.sp, maxLines = 1,
                )
            }
        }
    }
}
