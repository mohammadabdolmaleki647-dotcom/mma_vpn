package com.mlmvpn.scanner.engines.game

/** Public community listings, not authorities. Availability, permission and accuracy can change.
 * They are fetched only on request, and a fetched address is never selected automatically. */
object GameDnsSourceCatalog {
    const val GITHUB = "https://raw.githubusercontent.com/mehrshadasgary/Iran-DNS-Switcher/main/dns_servers.txt"
    const val TELEGRAM = "https://t.me/s/NoExcuseTeam"
    const val MAX_SOURCES = 64
    val defaults: List<String> = listOf(
        GITHUB,
        "https://raw.githubusercontent.com/MansourM/ez-dns-changer.bat/main/dns-servers.txt",
        "https://raw.githubusercontent.com/alrzfrscn/Dns-Master/main/dns_list.json",
        "https://raw.githubusercontent.com/Mr-Meshky/dns-switcher/main/README.md",
        "https://raw.githubusercontent.com/Linuxmaster14/dns-switcher/main/README.md",
        "https://raw.githubusercontent.com/ALIILAPRO/DNS-Server-Switcher/main/README.md",
        "https://raw.githubusercontent.com/RadinPirouz/DNS_Changer/main/README.md",
        "https://raw.githubusercontent.com/Phoenix15049/DNSchanger/master/README.md",
        "https://raw.githubusercontent.com/MikaelRadan/Gaming-DNS-Benchmarker/main/README.md",
        "https://raw.githubusercontent.com/wittg3n/cloudy/master/README.md",
        "https://raw.githubusercontent.com/amis-shokoohi/dns_monkey/main/README.md",
        "https://raw.githubusercontent.com/SoroushMB/DNS-Master/main/README.md",
        "https://raw.githubusercontent.com/denizsnet/public-dns-servers/main/README.md",
        "https://raw.githubusercontent.com/K3V1991/DNS-Provider-List/main/README.md",
        "https://raw.githubusercontent.com/DedBash/Public-DNS-List/main/README.md",
        "https://raw.githubusercontent.com/network-infrastructure/public-dns-servers/main/README.md",
        "https://raw.githubusercontent.com/smusatov/public-dns-servers/master/README.md",
        "https://raw.githubusercontent.com/amirdecoder/Domain-Name-System/main/README.md",
        "https://raw.githubusercontent.com/bigfoxtail/Public_DNS_Server/master/README.md",
        "https://raw.githubusercontent.com/r0otk3r/DNS-Rotator/main/README.md",
        TELEGRAM,
        "https://t.me/s/HalaGame?before=4018",
        "https://t.me/s/egitall?after=257",
        "https://t.me/s/battlefieldfans?before=5729",
        "https://t.me/s/gameplanetvip?before=7735",
        "https://t.me/s/gapdarkast?before=13550",
        "https://t.me/s/VPNFolder?before=820",
        "https://t.me/s/appxa?before=12983",
    )

    /** Preserve removals of the original two sources on the one-time migration. */
    fun migrate(legacy: List<String>?): List<String> {
        if (legacy == null) return defaults
        val original = setOf(GITHUB, TELEGRAM)
        return (legacy + defaults.filter { it !in original || it in legacy }).distinct().take(MAX_SOURCES)
    }
}
