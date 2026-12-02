package com.mlmvpn.scanner.engines.scout.adapters

import android.content.Context
import com.mlmvpn.scanner.engines.argo.ArgoEngine
import com.mlmvpn.scanner.engines.argo.ArgoNet
import com.mlmvpn.scanner.engines.argo.ArgoPool
import com.mlmvpn.scanner.engines.argo.ArgoProtocol
import com.mlmvpn.scanner.engines.direct.DirectEngine
import com.mlmvpn.scanner.engines.mma.MmaXray
import com.mlmvpn.scanner.engines.scout.LineSnapshot
import com.mlmvpn.scanner.engines.scout.MethodKind
import com.mlmvpn.scanner.engines.scout.Prepared
import com.mlmvpn.scanner.engines.scout.Readiness
import com.mlmvpn.scanner.engines.scout.ScoutKit
import com.mlmvpn.scanner.engines.scout.ScoutStatus
import com.mlmvpn.scanner.engines.scout.Step
import com.mlmvpn.scanner.engines.scout.Variant
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Scout for the MMA engines. Each builds exactly the config its engine connects with and hands it
 * to the shared Xray test core, so a Scout verdict is a verdict about the real connect.
 * «اتصال هوشمند» stays out (ScoutRegistry.EXCLUDED): it only replays one of these.
 */

/** «آرگو»: the pool ranked as the engine ranks it, Argo's own handshake, then real data. */
internal object ArgoAdapter : XrayAdapter() {
    override val id = "argo"
    override val homeId = "argo"
    override val kind = MethodKind.TUNNEL
    override val estimateSec = 30
    override val estimateMb = 0.8

    override fun howTested() = tr(
        "فهرست سرورهای آرگو (رسمی و منابع) به همان ترتیب خود بخش آرگو رتبه‌بندی می‌شود؛ تا ۶ سرور اول با دست‌دادن آرگو احراز هویت می‌شوند و اولین موفق با خط‌کش مشترک سنجیده می‌شود.",
        "Argo's list (official and sources) is ranked as the Argo section ranks it; up to the first 6 servers are authenticated with Argo's own handshake and the first that succeeds is measured.",
    )

    override fun readiness(ctx: Context): Readiness = Readiness.Ready

    override fun variants(ctx: Context, line: LineSnapshot) =
        listOf(Variant("pool", tr("سرورهای آرگو", "Argo servers"), quick = true, budgetMs = 120_000))

    override suspend fun prepare(kit: ScoutKit, v: Variant): Prepared {
        ArgoEngine.init(kit.context)
        if (ArgoPool.items.value.isEmpty()) {
            kit.step(Step.PREPARING, tr("گرفتن فهرست آرگو…", "Fetching Argo's list…"))
            runCatching { ArgoPool.update(null) }
        }
        val ranked = ArgoPool.ranked()
        if (ranked.isEmpty()) return Prepared.Failed(ScoutStatus.SERVICE_DOWN, tr("فهرست سرورهای آرگو دریافت نشد", "Argo's server list could not be fetched"))
        for ((i, item) in ranked.take(6).withIndex()) {
            kit.step(Step.CONNECTING, tr("دست‌دادن با ${item.host} (${i + 1}/6)…", "Handshake with ${item.host} (${i + 1}/6)…"))
            val ip = ArgoPool.connectIpFor(item)
            val auth = withContext(Dispatchers.IO) { runCatching { ArgoNet.authenticate(item.host, item.port, ip, item.protocol) }.getOrNull() } ?: continue
            val info = auth.info
            if (!auth.ok || info == null) continue
            val json = MmaXray.wrap(kit.context, ArgoEngine.REMARKS, ArgoProtocol.xrayOutbound(item.endpoint(), info, "proxy", ip))
            return Prepared.Ready(XrayHandle(json), detail = "${item.kind} · ${auth.ms} ms")
        }
        return Prepared.Failed(ScoutStatus.FAILED, tr("هیچ‌کدام از ${minOf(6, ranked.size)} سرور اول آرگو دست‌دادن را کامل نکرد", "None of Argo's first ${minOf(6, ranked.size)} servers completed the handshake"), Step.CONNECTING)
    }
}

/** «اتصال مستقیم»: each fragmentation technique runs with its own rules, as the engine runs it. */
internal object DirectAdapter : XrayAdapter() {
    override val id = "direct"
    override val homeId = "direct"
    override val kind = MethodKind.UNFILTER
    override val estimateSec = 20
    override val estimateMb = 0.3

    override fun howTested() = tr(
        "هر روش شکستن ClientHello با قواعد خودش (DoH، حذف صفحهٔ فیلتر، بستن QUIC) واقعاً اجرا می‌شود؛ پاسخ سریع روش اول را می‌آزماید و بررسی کامل همه را.",
        "Each ClientHello-splitting technique runs for real with its own rules (DoH, block-page drop, QUIC refused); the quick pass tries the first, the full pass all of them.",
    )

    override fun readiness(ctx: Context): Readiness = Readiness.Ready

    override fun requiresForeignExit(variantId: String): Boolean = false

    override fun variants(ctx: Context, line: LineSnapshot) = DirectEngine.TECHNIQUES.mapIndexed { i, t ->
        Variant(t.id, tr(t.faName, t.enName), quick = i == 0, budgetMs = 30_000)
    }

    override suspend fun prepare(kit: ScoutKit, v: Variant): Prepared {
        DirectEngine.init(kit.context)
        val t = DirectEngine.TECHNIQUES.firstOrNull { it.id == v.id }
            ?: return Prepared.Failed(ScoutStatus.INCONCLUSIVE, tr("روش شناخته نشد", "Unknown technique"))
        return Prepared.Ready(XrayHandle(DirectEngine.config(t), keepRouting = true), detail = v.label)
    }
}


