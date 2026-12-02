package com.mlmvpn.scanner.diagnostics

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** On-demand, bounded app-only logcat. No shell, root or READ_LOGS. */
object AppLogcat {
    data class Result(val lines: List<String>, val errors: List<String>, val unavailable: Boolean)
    private const val TAIL = 4000
    private const val KEEP = 900
    private const val KEEP_ERRORS = 300
    private const val MAX_ROW_BYTES = 16384
    // AOSP threadtime with the uid modifier: date time uid pid tid priority tag: message.
    private val HEADER = Regex("^\\d{2}-\\d{2} +\\S+ +([^ ]+) +\\d+ +\\d+ +([VDIWEF]) +[^:]+:")
    private val timer = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "diagnostic-log-timeout").apply { isDaemon = true }
    }

    internal fun belongsToUid(line: String, uid: Int): Boolean {
        val writer = HEADER.find(line)?.groupValues?.get(1) ?: return false
        if (writer == uid.toString()) return true
        val user = uid / 100000
        val appId = uid % 100000
        return appId in 10000..19999 && writer == "u${user}_a${appId - 10000}"
    }

    internal fun isError(line: String): Boolean =
        HEADER.find(line)?.groupValues?.get(2) in setOf("E", "F")

    /** Blocking; invoke on IO. UID is checked on every line even if platform access is elevated. */
    fun snapshot(context: Context): Result {
        val uid = Process.myUid()
        val args = mutableListOf("/system/bin/logcat", "-b", "main", "-b", "crash", "-d", "-v", "threadtime", "-v", "uid", "-t", TAIL.toString())
        if (Build.VERSION.SDK_INT >= 31) args.add("--uid=$uid")
        args.add("*:V")
        var process: java.lang.Process? = null
        val timedOut = AtomicBoolean(false)
        try {
            val p = ProcessBuilder(args).redirectErrorStream(true).start()
            process = p
            val deadline = timer.schedule({ timedOut.set(true); p.destroy() }, 4, TimeUnit.SECONDS)
            try {
                val lines = ArrayDeque<String>()
                val errors = ArrayDeque<String>()
                // Split only at LF: readLine() also splits at CR, which can forge a header.
                val row = ByteArrayOutputStream()
                var overflow = false
                fun acceptRow() {
                    if (!overflow) {
                        val line = row.toString("UTF-8")
                        if (belongsToUid(line, uid)) {
                            val safeLine = line.take(4000).replace('\r', ' ')
                            if (lines.size >= KEEP) lines.removeFirst()
                            lines.addLast(safeLine)
                            if (isError(safeLine)) {
                                if (errors.size >= KEEP_ERRORS) errors.removeFirst()
                                errors.addLast(safeLine)
                            }
                        }
                    }
                    row.reset()
                    overflow = false
                }
                p.inputStream.buffered().use { input ->
                    while (true) {
                        val b = input.read()
                        if (b < 0) break
                        if (b == 10) acceptRow()
                        else if (row.size() < MAX_ROW_BYTES) row.write(b) else overflow = true
                    }
                    if (row.size() > 0) acceptRow()
                }
                val ok = p.waitFor() == 0 && !timedOut.get()
                return if (ok) Result(lines.toList(), errors.toList(), false) else Result(emptyList(), emptyList(), true)
            } finally { deadline.cancel(false) }
        } catch (_: Exception) {
            return Result(emptyList(), emptyList(), true)
        } finally { process?.destroy() }
    }
}
