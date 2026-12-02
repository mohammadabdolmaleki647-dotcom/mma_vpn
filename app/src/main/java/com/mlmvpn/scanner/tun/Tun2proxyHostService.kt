package com.mlmvpn.scanner.tun

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.util.Log

/**
 * Runs tun2proxy in its own OS process (`:tun`, see AndroidManifest).
 *
 * WHY THIS EXISTS
 * ---------------
 * The tun2proxy native core does not let its host process outlive it. A few seconds after a
 * teardown that looks completely clean it calls exit(255) from native code: no signal, no
 * tombstone, no Java exception, nothing in logcat -- ApplicationExitInfo just reports
 * REASON_EXIT_SELF status=255. Nothing in-process can catch or prevent a clean native exit,
 * and the app's own comments record the same behaviour for both engines that use it
 * (AetherTunEngine and GstTunEngine, and see EmergencyLevel2Screen).
 *
 * Because it cannot be prevented, the only real fix is to make it not matter: run tun2proxy
 * somewhere whose death costs nothing. When this process exits(255), Android reaps it and the
 * app's main process -- UI, VPN service, engine state, everything the user is looking at --
 * never notices.
 *
 * WHY ONLY THIS PIECE
 * -------------------
 * Moving MyVpnService itself into another process would strand ~50 call sites that read its
 * state statically, plus AetherEngine's state flow that the Aether screen renders live, and
 * would need an IPC bridge for all of it. tun2proxy needs exactly two things -- a TUN fd and a
 * `socks5://127.0.0.1:PORT` address -- and both cross a process boundary: file descriptors ride
 * a binder transaction, and loopback is loopback from any process.
 *
 * WHY A MESSENGER AND NOT startService EXTRAS
 * -------------------------------------------
 * A ParcelFileDescriptor cannot travel in an Intent handed to startService. That Intent is
 * parceled by ActivityManager on its way through, and the platform refuses to serialize file
 * descriptors there ("Not allowed to write file descriptors here"). A bound Messenger is a
 * DIRECT binder transaction between the two processes, which is exactly where fd passing is
 * allowed. Sending the fd the wrong way makes the start throw, the engine abort, and the tunnel
 * come up and drop immediately.
 *
 * OWNERSHIP OF THE TUN FD
 * -----------------------
 * Binder DUPLICATES the descriptor on the way in: the sender keeps its own, this process gets
 * another. Both stay open for the life of the tunnel (the TUN goes down when the last one
 * closes), and tun2proxy always runs with `--close-fd-on-drop false` so it never closes a
 * descriptor it does not own -- the fdsan abort that produces is the one native crash on this
 * app that ever left a readable backtrace.
 */
open class Tun2proxyHostService : Service() {

    companion object {
        const val MSG_START = 1
        const val MSG_STOP = 2
        // Optional replies for callers that provide Message.replyTo. ACCEPTED only means the
        // worker thread was launched; it does not prove native initialization or traffic flow.
        const val MSG_START_RESULT = 3
        const val MSG_WORKER_EXITED = 4
        const val MSG_STOP_OWNED = 5
        const val KEY_OWNER = "owner_token"
        const val RESULT_ACCEPTED = 1
        const val RESULT_BUSY = 2
        const val RESULT_INVALID = 3
        const val RESULT_START_FAILED = 4

        /** ParcelFileDescriptor for the TUN. Duplicated by binder; this process owns its copy. */
        const val KEY_TUN_FD = "tun_fd"
        /** Everything for the tun2proxy CLI except `--tun-fd`, which is process-local. */
        const val KEY_CLI_ARGS = "cli_args"
        const val KEY_MTU = "mtu"

        private const val TAG = "Tun2proxyHost"

        /**
         * How long to let tun2proxy unwind by itself before signalling it.
         *
         * Generous for the reason AetherTunEngine documents: measured on device the natural
         * shutdown finished 3.10s after stop while the grace period was 3.00s, so the
         * cooperative stop fired 90ms before the worker would have exited on its own -- putting
         * a second shutdown into the library while the first was still unwinding.
         */
        private const val GRACE_JOIN_MS = 6_000L
    }

    private var worker: Thread? = null
    private var tunPfd: ParcelFileDescriptor? = null
    @Volatile private var running = false
    // Used only by callers opting in to the acknowledged, ownership-aware protocol.
    private var ownerToken: String? = null

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            MSG_START -> { start(msg); true }
            MSG_STOP -> {
                if (ownerToken == null) { stopTun2proxy(); stopSelf() }
                else Log.w(TAG, "legacy stop ignored for an owned session")
                true
            }
            MSG_STOP_OWNED -> {
                val token = msg.data.getString(KEY_OWNER)
                if (ownerToken != null && token == ownerToken) {
                    stopTun2proxy(); ownerToken = null; stopSelf()
                } else Log.w(TAG, "stop ignored: session owner does not match")
                true
            }
            else -> false
        }
    })

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun reply(target: Messenger?, what: Int, result: Int = 0) {
        if (target == null) return
        try { target.send(Message.obtain(null, what).apply { arg1 = result }) }
        catch (e: Exception) { Log.w(TAG, "status reply failed: ${e.javaClass.simpleName}") }
    }

    private fun start(msg: Message) {
        val data = msg.data
        data.classLoader = javaClass.classLoader
        @Suppress("DEPRECATION")
        val pfd = data.getParcelable<ParcelFileDescriptor>(KEY_TUN_FD)
        val baseArgs = data.getString(KEY_CLI_ARGS)
        val mtu = data.getInt(KEY_MTU, 1500)
        val requestedOwner = data.getString(KEY_OWNER)
        // A binder-delivered descriptor belongs to this process even when the command is
        // rejected; closing it here avoids keeping an otherwise-stopped TUN alive.
        if (running || ownerToken != null || (msg.replyTo != null && worker != null)) {
            try { pfd?.close() } catch (_: Exception) {}
            reply(msg.replyTo, MSG_START_RESULT, RESULT_BUSY)
            Log.w(TAG, "start ignored: tun2proxy is running or awaiting cleanup")
            return
        }
        if (pfd == null || baseArgs == null ||
            (requestedOwner != null && (msg.replyTo == null || requestedOwner.length !in 1..64))) {
            try { pfd?.close() } catch (_: Exception) {}
            reply(msg.replyTo, MSG_START_RESULT, RESULT_INVALID)
            Log.e(TAG, "start missing tun fd or args -- nothing to run")
            return
        }
        tunPfd = pfd
        ownerToken = requestedOwner
        // The fd NUMBER is process-local, so it is filled in here rather than by the caller.
        // No logging: tun2proxy 0.7.21's log callback panics on a line holding a NUL byte, which
        // a malformed DNS name in an app's query puts there ("Malformed label: VHo\0w0-dnsotls-ds",
        // mlmvpn/crashes #1120: every one of its 57 reports of 1.2.43 and 1.2.44). Put in place
        // of the caller's own --verbosity, since tun2proxy refuses the option twice.
        val verbosity = Regex("--verbosity\\s+\\S+")
        val quiet = if (verbosity.containsMatchIn(baseArgs)) baseArgs.replace(verbosity, "--verbosity off") else "$baseArgs --verbosity off"
        val cliArgs = "$quiet --tun-fd ${pfd.fd}"
        Log.i(TAG, "starting tun2proxy in :tun process (fd=${pfd.fd}, mtu=$mtu)")

        running = true
        val replyTo = msg.replyTo
        val nextWorker = Thread({
            try {
                // Our own libtun2proxy.so (built from source by CI) first; the libmhrv_rs wrapper
                // only when that is missing -- MMA does not ship libmhrv_rs, so going through it
                // alone left every tun2proxy-bridged engine connected but carrying nothing.
                val rc = try {
                    com.github.shadowsocks.bg.Tun2proxy.run(cliArgs, mtu.coerceIn(576, 65535).toChar())
                } catch (e: UnsatisfiedLinkError) {
                    Log.w(TAG, "libtun2proxy run unavailable (${e.message}); trying the mhrv wrapper")
                    com.therealaleph.mhrv.Native.runTun2proxy(cliArgs, mtu)
                } catch (e: NoClassDefFoundError) {
                    Log.w(TAG, "libtun2proxy failed to load (${e.message}); trying the mhrv wrapper")
                    com.therealaleph.mhrv.Native.runTun2proxy(cliArgs, mtu)
                } catch (e: ExceptionInInitializerError) {
                    Log.w(TAG, "libtun2proxy failed to load (${e.message}); trying the mhrv wrapper")
                    com.therealaleph.mhrv.Native.runTun2proxy(cliArgs, mtu)
                }
                Log.i(TAG, "tun2proxy exited rc=$rc")
            } catch (t: Throwable) {
                // Native exceptions can contain the proxy URL and its credentials.
                Log.e(TAG, "tun2proxy threw: ${t.javaClass.simpleName}")
            } finally {
                running = false
                reply(replyTo, MSG_WORKER_EXITED)
            }
        }, "tun2proxy-host")
        worker = nextWorker
        try {
            nextWorker.start()
            reply(replyTo, MSG_START_RESULT, RESULT_ACCEPTED)
        } catch (e: Throwable) {
            worker = null
            running = false
            tunPfd = null
            ownerToken = null
            try { pfd.close() } catch (_: Exception) {}
            reply(replyTo, MSG_START_RESULT, RESULT_START_FAILED)
            Log.e(TAG, "could not start worker: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Mirrors the teardown AetherTunEngine used to perform in-process: let the worker settle on
     * its own first, and only signal the library if it is still up. Two shutdowns racing through
     * the same native teardown is what produced the delayed crash in the first place.
     *
     * If it exits(255) anyway, that now kills only this process.
     */
    private fun stopTun2proxy() {
        val w = worker ?: return
        worker = null

        val deadline = System.currentTimeMillis() + GRACE_JOIN_MS
        while (System.currentTimeMillis() < deadline) {
            if (!w.isAlive) break
            try { Thread.sleep(50) } catch (_: InterruptedException) { break }
        }

        if (w.isAlive && running) {
            Log.i(TAG, "tun2proxy still running after grace period -- signalling stop")
            val stopper = Thread({
                try { com.github.shadowsocks.bg.Tun2proxy.stop() } catch (t: Throwable) {
                    Log.w(TAG, "Tun2proxy.stop threw: ${t.javaClass.simpleName}")
                }
            }, "tun2proxy-host-stop").apply { start() }
            try { stopper.join(2_000) } catch (_: InterruptedException) {}
        }

        try { w.join(4_000) } catch (_: InterruptedException) {}
        if (w.isAlive) {
            // Closing the TUN under a tun2proxy that is still reading it ended in fdsan's
            // close (mlmvpn/crashes #150, #28: 61 reports of 1.2.43 and 1.2.44), and a next
            // start here would be ignored while it runs. This process exists only for it: end
            // it, which lets go of the TUN without a close; the VPN side expects this (exit(255)).
            Log.w(TAG, "tun2proxy thread still alive after join -- ending the :tun process")
            android.os.Process.killProcess(android.os.Process.myPid())
            return
        }

        // Our duplicate of the TUN descriptor. The VPN process still holds its own.
        try { tunPfd?.close() } catch (t: Throwable) { Log.w(TAG, "closing tun pfd: ${t.message}") }
        tunPfd = null
    }

    override fun onDestroy() {
        stopTun2proxy()
        super.onDestroy()
    }
}
