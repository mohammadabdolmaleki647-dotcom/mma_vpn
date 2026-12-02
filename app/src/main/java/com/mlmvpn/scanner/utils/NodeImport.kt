package com.mlmvpn.scanner.utils

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.mlmvpn.scanner.data.NodeManager
import com.mlmvpn.scanner.ui.createNodeFromUri
import com.mlmvpn.scanner.widget.WidgetOpen

/**
 * A share-link handed over by another app (v2rayNG, NekoBox, a browser, Telegram): save it as a
 * node and land on the nodes list, where it now sits. Offered from MainActivity on every start
 * and every new intent, the same way [WidgetOpen] carries a tile request -- an app already open
 * keeps what it was doing and just receives the new node.
 *
 * The schemes are exactly the ones `createNodeFromUri` parses; the data is cleared off the
 * intent after the first take so a rotation or a re-delivery cannot import the same link twice.
 */
object NodeImport {
    private val SCHEMES = setOf("vless", "vmess", "trojan", "ss", "hy2", "hysteria2")

    fun offer(context: Context, intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme?.lowercase() !in SCHEMES) return
        intent.data = null
        runCatching {
            val node = createNodeFromUri(uri.toString())
            val added = NodeManager(context).addNodes(listOf(node), tr("از برنامهٔ دیگر", "From another app"))
            if (added > 0) {
                Toast.makeText(context, tr("کانفیگ به گره‌ها اضافه شد", "Config added to nodes"), Toast.LENGTH_SHORT).show()
                WidgetOpen.pending.value = "nodes"
            }
        }.onFailure {
            Toast.makeText(context, tr("این لینک قابل خواندن نیست", "This link cannot be read"), Toast.LENGTH_SHORT).show()
        }
    }
}
