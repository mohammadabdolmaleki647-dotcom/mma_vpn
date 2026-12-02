package com.mlmvpn.scanner.tun

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Dedicated :power_tun host session. Used only by the opt-in PowerTunnel VPN.
 * ACCEPTED means only that the host launched a thread: it is not a readiness or traffic check.
 * Caller keeps ownership of [rawTunFd] and must close it on every failure and on teardown.
 * [start] blocks for Binder and MUST run off the main thread. One instance is single-use.
 * The owner must arrange for [onUnexpectedExit] to stop the VPN, close this session, and close
 * the original TUN descriptor. The callback can arrive before [start] has returned.
 */
class PowerTun2proxySession(context: Context, private val onUnexpectedExit: () -> Unit) : Closeable {
    enum class StartResult { ACCEPTED, BUSY, INVALID, START_FAILED, DISCONNECTED, TIMED_OUT, EXITED, CLOSED }

    private val app = context.applicationContext
    private val owner = UUID.randomUUID().toString()
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val used = AtomicBoolean(false)
    private val exitReported = AtomicBoolean(false)
    private val exited = AtomicBoolean(false)
    private val boundLatch = CountDownLatch(1)
    private val resultLatch = CountDownLatch(1)
    private val result = AtomicReference<StartResult?>(null)
    private var host: Messenger? = null // guarded by lock
    private var bound = false         // guarded by lock
    private var sent = false          // guarded by lock

    private val replies = Messenger(Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            Tun2proxyHostService.MSG_START_RESULT -> {
                val status = when (msg.arg1) {
                    Tun2proxyHostService.RESULT_ACCEPTED -> StartResult.ACCEPTED
                    Tun2proxyHostService.RESULT_BUSY -> StartResult.BUSY
                    Tun2proxyHostService.RESULT_INVALID -> StartResult.INVALID
                    else -> StartResult.START_FAILED
                }
                result.compareAndSet(null, status)
                resultLatch.countDown()
                true
            }
            Tun2proxyHostService.MSG_WORKER_EXITED -> {
                exited.set(true)
                result.compareAndSet(null, StartResult.EXITED)
                resultLatch.countDown()
                notifyUnexpectedExit()
                true
            }
            else -> false
        }
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            synchronized(lock) {
                if (!closed.get() && binder != null) host = Messenger(binder)
            }
            boundLatch.countDown()
            if (binder == null) disconnected()
        }
        override fun onServiceDisconnected(name: ComponentName?) = disconnected()
        override fun onBindingDied(name: ComponentName?) = disconnected()
        override fun onNullBinding(name: ComponentName?) = disconnected()
    }

    private fun disconnected() {
        synchronized(lock) { host = null }
        exited.set(true)
        result.compareAndSet(null, StartResult.DISCONNECTED)
        boundLatch.countDown()
        resultLatch.countDown()
        notifyUnexpectedExit()
    }

    private fun notifyUnexpectedExit() {
        val wasSent = synchronized(lock) { sent }
        if (wasSent && !closed.get() && exitReported.compareAndSet(false, true)) {
            Handler(Looper.getMainLooper()).post { if (!closed.get()) onUnexpectedExit() }
        }
    }

    /** Start a SOCKS TCP path with tun2proxy virtual DNS; UDP is not supported by the bridge. */
    fun start(rawTunFd: Int, socksPort: Int, mtu: Int, username: String, password: String): StartResult {
        check(Looper.myLooper() != Looper.getMainLooper()) { "start must not run on the main thread" }
        if (!used.compareAndSet(false, true)) return StartResult.INVALID
        // Alphanumeric fixed-length secrets are safe to place in a URI without escaping.
        if (rawTunFd < 0 || socksPort !in 1..65535 || mtu !in 576..65535 ||
            !username.matches(Regex("[0-9a-f]{64}")) || !password.matches(Regex("[0-9a-f]{64}"))) return StartResult.INVALID
        synchronized(lock) {
            if (closed.get()) return StartResult.CLOSED
            try {
                bound = app.bindService(Intent(app, PowerTun2proxyHostService::class.java), connection, Context.BIND_AUTO_CREATE)
            } catch (_: Exception) { bound = false }
            if (!bound) return StartResult.DISCONNECTED
        }
        try {
            if (!boundLatch.await(5, TimeUnit.SECONDS)) return StartResult.TIMED_OUT.also { close() }
            if (closed.get()) return StartResult.CLOSED
            val descriptor = try { ParcelFileDescriptor.fromFd(rawTunFd) }
            catch (_: Exception) { return StartResult.INVALID.also { close() } }
            try {
                synchronized(lock) {
                    val receiver = host
                    if (closed.get()) return StartResult.CLOSED
                    if (receiver == null || exited.get()) return StartResult.DISCONNECTED.also { close() }
                    val msg = Message.obtain(null, Tun2proxyHostService.MSG_START).apply {
                        replyTo = replies
                        data = Bundle().apply {
                            putParcelable(Tun2proxyHostService.KEY_TUN_FD, descriptor)
                            putString(Tun2proxyHostService.KEY_CLI_ARGS,
                                "tun2proxy --proxy socks5://$username:$password@127.0.0.1:$socksPort --dns virtual --verbosity off --close-fd-on-drop false")
                            putInt(Tun2proxyHostService.KEY_MTU, mtu)
                            putString(Tun2proxyHostService.KEY_OWNER, owner)
                        }
                    }
                    // close() sends the owner-scoped STOP under the same lock, after this send.
                    receiver.send(msg)
                    sent = true
                }
            } catch (_: Exception) { return StartResult.DISCONNECTED.also { close() } }
            finally { try { descriptor.close() } catch (_: Exception) {} }
            if (!resultLatch.await(5, TimeUnit.SECONDS)) return StartResult.TIMED_OUT.also { close() }
            val value = when {
                closed.get() -> StartResult.CLOSED
                exited.get() -> StartResult.EXITED
                else -> result.get() ?: StartResult.DISCONNECTED
            }
            if (value != StartResult.ACCEPTED) close()
            return value
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            close()
            return StartResult.CLOSED
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        synchronized(lock) {
            if (sent) {
                try {
                    host?.send(Message.obtain(null, Tun2proxyHostService.MSG_STOP_OWNED).apply {
                        data = Bundle().apply { putString(Tun2proxyHostService.KEY_OWNER, owner) }
                    })
                } catch (_: Exception) {}
            }
            host = null
            if (bound) {
                try { app.unbindService(connection) } catch (_: Exception) {}
                bound = false
            }
        }
        boundLatch.countDown()
        resultLatch.countDown()
    }
}
