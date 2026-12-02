package com.mlmvpn.scanner.diagnostics

/** Small, process-local troubleshooting buffer. No addresses or client requests are recorded here. */
object LanDiagnostics {
    private val entries = ArrayDeque<String>()
    @Synchronized fun record(message: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        if (entries.size >= 100) entries.removeFirst()
        entries.addLast("$stamp  $message")
    }
    @Synchronized fun snapshot(): List<String> = entries.toList()
}
