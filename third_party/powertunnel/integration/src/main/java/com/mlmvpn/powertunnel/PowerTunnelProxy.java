package com.mlmvpn.powertunnel;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import io.github.krlvm.powertunnel.PowerTunnel;
import io.github.krlvm.powertunnel.plugins.libertytunnel.LibertyTunnel;
import io.github.krlvm.powertunnel.sdk.exceptions.ProxyStartException;
import io.github.krlvm.powertunnel.sdk.plugin.PluginInfo;
import io.github.krlvm.powertunnel.sdk.plugin.PowerTunnelPlugin;
import io.github.krlvm.powertunnel.sdk.proxy.ProxyAddress;
import io.github.krlvm.powertunnel.sdk.proxy.ProxyCredentials;
import io.github.krlvm.powertunnel.sdk.proxy.ProxyServer;
import io.github.krlvm.powertunnel.sdk.types.PowerTunnelPlatform;

/**
 * Experimental adapter used by the opt-in Android PowerTunnel VPN.
 *
 * An HTTP proxy is not a device VPN. Call both methods on a worker thread, not the UI thread.
 * This class deliberately does not fetch plugins, install a CA, enable TLS interception,
 * start a VPN, or promise that the chosen DPI technique works on a particular network.
 */
public final class PowerTunnelProxy implements AutoCloseable {
    private PowerTunnel server;

    /** Returns the bound HTTP port after RUNNING, not an end-to-end network check. */
    public synchronized int start(File privateDirectory, int port, String username, String password) throws IOException, ProxyStartException {
        if (server != null) throw new IllegalStateException("proxy already started");
        if (!LocalProxyCredentials.isValid(username) || !LocalProxyCredentials.isValid(password)) {
            throw new IllegalArgumentException("local proxy credentials required");
        }
        if (privateDirectory == null || port < 0 || port > 65535) {
            throw new IllegalArgumentException("invalid private directory or port");
        }
        if (!privateDirectory.isDirectory() && !privateDirectory.mkdirs()) {
            throw new IOException("cannot create proxy data directory");
        }

        Map<String, String> inherited = new HashMap<>();
        // Override any old config on disk: no network mirror and no MITM/certificate setup.
        inherited.put("libertytunnel.mirror", "");
        inherited.put("libertytunnel.modify_sni", "false");
        inherited.put("libertytunnel.generate_pac", "false");

        PowerTunnel candidate = new PowerTunnel(
                new ProxyAddress("127.0.0.1", port),
                PowerTunnelPlatform.ANDROID,
                privateDirectory,
                true,
                true, // DefaultHostResolver uses the process/system DNS; it is not encrypted DNS.
                Collections.<String>emptyList(),
                null,
                null, // no MITM authority
                null,
                inherited
        );
        // Called after bootstrap creation, before the HTTP listener starts. Fail closed if
        // the proxy cannot install authentication rather than exposing an open localhost proxy.
        PowerTunnelPlugin auth = new PowerTunnelPlugin() {
            @Override public void onProxyInitialization(ProxyServer proxy) {
                proxy.setAuthorizationCredentials(new ProxyCredentials(username, password));
            }
        };
        auth.attachInfo(new PluginInfo(
                "mma-local-auth", "1.0", 1, "MMA local proxy authentication",
                "Local listener protection", "MMA", "", new String[0],
                auth.getClass().getName(), 108, "built-in"));
        candidate.registerPlugin(auth);
        LibertyTunnel plugin = new LibertyTunnel();
        plugin.attachInfo(new PluginInfo(
                "libertytunnel", "1.0.8", 9, "LibertyTunnel",
                "Anti-censorship plugin for PowerTunnel", "krlvm",
                "https://github.com/krlvm/LibertyTunnel",
                new String[]{"government-blacklist.txt"},
                "io.github.krlvm.powertunnel.plugins.libertytunnel.LibertyTunnel", 108,
                "bundled-source"));
        candidate.registerPlugin(plugin);
        try {
            candidate.start();
            int boundPort = candidate.getProxyServer().getAddress().getPort();
            if (boundPort < 1 || boundPort > 65535) {
                throw new IllegalStateException("proxy reported an invalid listener port");
            }
            server = candidate;
            return boundPort;
        } catch (ProxyStartException | RuntimeException e) {
            // A failed upstream start can already have allocated resources. Stop only if it
            // reached RUNNING: upstream stop() is invalid before server initialization.
            if (candidate.isRunning()) {
                try { candidate.stop(false); } catch (RuntimeException cleanup) { e.addSuppressed(cleanup); }
            }
            throw e;
        }
    }

    public synchronized boolean isRunning() {
        return server != null && server.isRunning();
    }

    /** Immediate shutdown; may still block while Netty's worker threads unwind. */
    @Override public synchronized void close() {
        PowerTunnel current = server;
        server = null;
        if (current != null && current.isRunning()) current.stop(false);
    }
}
