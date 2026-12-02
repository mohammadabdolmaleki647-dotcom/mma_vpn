package com.mlmvpn.powertunnel;

import android.util.Base64;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Experimental TCP-only SOCKS5 to HTTP CONNECT adapter for the opt-in PowerTunnel VPN.
 * It requires per-start SOCKS5 credentials,
 * authenticates to the local HTTP proxy, and binds only to loopback. It does not implement
 * UDP ASSOCIATE, a kill switch, or end-to-end connection health. Authentication has not yet
 * been verified on a device and does not provide OS-level process isolation.
 */
public final class SocksToHttpBridge implements AutoCloseable {
    private static final int MAX_CONNECTIONS = 64;
    private static final int HANDSHAKE_TIMEOUT_MS = 10000;
    private static final int MAX_HEADER_BYTES = 8192;
    private static final byte[] REJECT = {5, 1, 0, 1, 0, 0, 0, 0, 0, 0};
    private static final byte[] SUCCESS = {5, 0, 0, 1, 0, 0, 0, 0, 0, 0};
    private static final InetAddress LOOPBACK;
    static {
        try { LOOPBACK = InetAddress.getByAddress(new byte[]{127, 0, 0, 1}); }
        catch (IOException impossible) { throw new ExceptionInInitializerError(impossible); }
    }

    private final int httpPort;
    private final byte[] socksUser;
    private final byte[] socksPassword;
    private final String proxyAuthorization;
    private final ServerSocket listener;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Semaphore slots = new Semaphore(MAX_CONNECTIONS);
    private final ExecutorService workers = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "power-socks-io");
        thread.setDaemon(true);
        return thread;
    });
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "power-socks-deadline");
        thread.setDaemon(true);
        return thread;
    });
    private final Set<Socket> openSockets = ConcurrentHashMap.newKeySet();
    private final Thread acceptor;

    /** Opens loopback SOCKS listener. Zero SOCKS port requests an ephemeral port. */
    public SocksToHttpBridge(int socksPort, int httpPort, String socksUsername, String socksSecret,
                             String httpUsername, String httpSecret) throws IOException {
        if (socksPort < 0 || socksPort > 65535 || httpPort < 1 || httpPort > 65535) {
            throw new IllegalArgumentException("invalid port");
        }
        if (!LocalProxyCredentials.isValid(socksUsername) || !LocalProxyCredentials.isValid(socksSecret)
                || !LocalProxyCredentials.isValid(httpUsername) || !LocalProxyCredentials.isValid(httpSecret)) {
            throw new IllegalArgumentException("local proxy credentials required");
        }
        this.httpPort = httpPort;
        this.socksUser = socksUsername.getBytes(StandardCharsets.US_ASCII);
        this.socksPassword = socksSecret.getBytes(StandardCharsets.US_ASCII);
        this.proxyAuthorization = Base64.encodeToString((httpUsername + ":" + httpSecret)
                .getBytes(StandardCharsets.US_ASCII), Base64.NO_WRAP);
        ServerSocket s = new ServerSocket();
        try { s.bind(new InetSocketAddress(LOOPBACK, socksPort), MAX_CONNECTIONS); }
        catch (IOException | RuntimeException e) { try { s.close(); } catch (IOException ignored) {} throw e; }
        listener = s;
        acceptor = new Thread(this::acceptLoop, "power-socks-accept");
        acceptor.setDaemon(true);
        try { acceptor.start(); }
        catch (RuntimeException | Error e) { close(); throw e; }
    }

    public int port() { return listener.getLocalPort(); }
    public boolean isRunning() { return !closed.get() && !listener.isClosed() && acceptor.isAlive(); }

    private void acceptLoop() {
        try {
            while (!closed.get()) {
                Socket client = listener.accept();
                if (closed.get() || !slots.tryAcquire()) { client.close(); continue; }
                // Serialize registration with close() so a late accepted socket cannot escape it.
                synchronized (openSockets) {
                    if (closed.get()) { slots.release(); client.close(); continue; }
                    openSockets.add(client);
                }
                try { workers.execute(() -> session(client)); }
                catch (RuntimeException e) { removeAndClose(client); slots.release(); }
            }
        } catch (IOException e) {
            // Closed listener ends the loop. Unexpected accept failure also marks it closed.
        } finally {
            close();
        }
    }

    private void session(Socket client) {
        Socket upstream = null;
        Future<?> reverse = null;
        AtomicBoolean expired = new AtomicBoolean(false);
        AtomicReference<Socket> remoteRef = new AtomicReference<>();
        ScheduledFuture<?> deadline = null;
        try {
            deadline = timer.schedule(() -> {
                expired.set(true);
                try { client.close(); } catch (IOException ignored) {}
                Socket remote = remoteRef.get();
                if (remote != null) try { remote.close(); } catch (IOException ignored) {}
            }, HANDSHAKE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            client.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            if (readByte(in) != 5) return;
            int methods = readByte(in);
            boolean passwordAuth = false;
            for (int i = 0; i < methods; i++) if (readByte(in) == 2) passwordAuth = true;
            if (!passwordAuth) { out.write(new byte[]{5, (byte) 255}); out.flush(); return; }
            out.write(new byte[]{5, 2}); out.flush();
            if (readByte(in) != 1) return;
            byte[] username = readExactly(in, readByte(in));
            byte[] password = readExactly(in, readByte(in));
            boolean authorized = MessageDigest.isEqual(socksUser, username)
                    & MessageDigest.isEqual(socksPassword, password);
            out.write(new byte[]{1, (byte) (authorized ? 0 : 1)}); out.flush();
            if (!authorized) return;
            if (readByte(in) != 5) return;
            int command = readByte(in);
            int reserved = readByte(in);
            int type = readByte(in);
            if (command != 1 || reserved != 0) { out.write(REJECT); out.flush(); return; }
            String host;
            if (type == 1 || type == 4) {
                byte[] address = readExactly(in, type == 1 ? 4 : 16);
                host = InetAddress.getByAddress(address).getHostAddress();
                if (type == 4) host = "[" + host + "]";
            } else if (type == 3) {
                int length = readByte(in);
                if (length == 0) { out.write(REJECT); out.flush(); return; }
                host = new String(readExactly(in, length), StandardCharsets.US_ASCII);
                // Prevent request/header injection; a hostname is sent to the HTTP proxy as-is,
                // never resolved by this bridge. This intentionally excludes non-ASCII IDNs.
                if (!host.matches("[A-Za-z0-9._-]{1,253}") || host.startsWith(".") || host.contains("..")) {
                    out.write(REJECT); out.flush(); return;
                }
            } else { out.write(REJECT); out.flush(); return; }
            int targetPort = (readByte(in) << 8) | readByte(in);
            if (targetPort == 0) { out.write(REJECT); out.flush(); return; }

            upstream = new Socket();
            remoteRef.set(upstream);
            synchronized (openSockets) {
                if (closed.get() || expired.get()) return;
                openSockets.add(upstream);
            }
            upstream.connect(new InetSocketAddress(LOOPBACK, httpPort), HANDSHAKE_TIMEOUT_MS);
            upstream.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            String authority = host + ":" + targetPort;
            OutputStream remoteOut = upstream.getOutputStream();
            remoteOut.write(("CONNECT " + authority + " HTTP/1.1\r\nHost: " + authority
                    + "\r\nProxy-Authorization: Basic " + proxyAuthorization + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            remoteOut.flush();
            if (!readConnectSuccess(upstream.getInputStream())) { out.write(REJECT); out.flush(); return; }
            out.write(SUCCESS); out.flush();
            deadline.cancel(false);
            client.setSoTimeout(0);
            upstream.setSoTimeout(0);
            final Socket remote = upstream;
            reverse = workers.submit(() -> copy(remote, client));
            copy(client, remote);
            // Preserve half-close semantics: allow the response side to finish after request EOF.
            try { reverse.get(); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            catch (java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException ignored) {}
        } catch (IOException | RuntimeException ignored) {
            // Connection failures are scoped to this session, not a reason to crash the app.
        } finally {
            if (deadline != null) deadline.cancel(false);
            if (reverse != null) reverse.cancel(true);
            removeAndClose(upstream);
            removeAndClose(client);
            slots.release();
        }
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException();
        return b;
    }
    private static byte[] readExactly(InputStream in, int length) throws IOException {
        byte[] result = new byte[length];
        int offset = 0;
        while (offset < length) {
            int n = in.read(result, offset, length - offset);
            if (n < 0) throw new EOFException();
            offset += n;
        }
        return result;
    }
    private static boolean readConnectSuccess(InputStream in) throws IOException {
        byte[] header = new byte[MAX_HEADER_BYTES];
        int count = 0, state = 0;
        while (count < header.length) {
            int b = readByte(in);
            header[count++] = (byte) b;
            state = b == '\r' && (state == 0 || state == 2) ? state + 1
                    : b == '\n' && state == 1 ? 2
                    : b == '\n' && state == 3 ? 4 : 0;
            if (state == 4) {
                String first = new String(header, 0, count, StandardCharsets.ISO_8859_1).split("\r\n", 2)[0];
                return first.matches("HTTP/1\\.[01] 2[0-9][0-9](?: .*)?");
            }
        }
        return false;
    }
    private static void copy(Socket from, Socket to) {
        try {
            InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream();
            byte[] buffer = new byte[16384]; int n;
            while ((n = in.read(buffer)) >= 0) { if (n > 0) out.write(buffer, 0, n); }
            try { to.shutdownOutput(); } catch (IOException ignored) {}
        } catch (IOException ignored) {
            try { to.close(); } catch (IOException ignoredAgain) {}
        }
    }
    private void removeAndClose(Socket socket) {
        if (socket == null) return;
        openSockets.remove(socket);
        try { socket.close(); } catch (IOException ignored) {}
    }
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try { listener.close(); } catch (IOException ignored) {}
        synchronized (openSockets) {
            for (Socket socket : openSockets) try { socket.close(); } catch (IOException ignored) {}
            openSockets.clear();
        }
        timer.shutdownNow();
        workers.shutdownNow();
    }
}
