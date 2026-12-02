package com.github.shadowsocks.bg

/**
 * JNI bridge to the tun2proxy crate's Android entry points.
 *
 * The tun2proxy Rust crate (pulled in as an Android-only dep of libmhrv_rs)
 * defines its C entry points under this exact package path:
 *   Java_com_github_shadowsocks_bg_Tun2proxy_run
 *   Java_com_github_shadowsocks_bg_Tun2proxy_stop
 *
 * That's why this file lives at `com.github.shadowsocks.bg` — the package name
 * is NOT our choice: it's the JNI name-mangling target. Renaming it would break
 * symbol resolution and the native functions would fail to link at runtime.
 * The crate reuses Shadowsocks-Android's original JNI convention.
 *
 * NOTE: the tun2proxy JNI symbols live in libtun2proxy.so (not libmhrv_rs.so).
 * tun2proxy is a Rust dep of mhrv-rs, but because nothing in mhrv-rs calls
 * these symbols directly, Rust's rlib-level dead-code elimination drops them
 * from libmhrv_rs.so. The cdylib variant of tun2proxy (built alongside the
 * rlib) retains them, so we ship that .so separately and load it here.
 *
 * We drive tun2proxy through the CLI-args wrapper exposed by libmhrv_rs
 * (`Native.runTun2proxy`) — it dlopen's libtun2proxy.so and calls
 * `tun2proxy_run_with_cli_args`. This object exists for the `stop()` symbol
 * (which the mhrv Native class does not expose) and to trigger loading of
 * libtun2proxy.so early so the dlopen inside runTun2proxy succeeds.
 */
object Tun2proxy {

    init {
        com.mlmvpn.scanner.local.LocalEngines.loadLibrary("tun2proxy", "tun2proxy")
    }

    /**
     * Runs tun2proxy with a command line, exactly as upstream's src/android.rs exports it
     * (tun2proxy master: `Java_com_github_shadowsocks_bg_Tun2proxy_run(cli_args, tun_mtu)`), e.g.
     * `tun2proxy --proxy socks5://127.0.0.1:1080 --dns virtual --verbosity off
     *  --close-fd-on-drop false --tun-fd 43`. `--dns` and `--tun-fd` are required on Android.
     *
     * This is the bridge MMA actually uses (Tun2proxyHostService): the libmhrv_rs wrapper that MLM
     * VPN went through (`Native.runTun2proxy`) is a store-only engine MMA does not ship, and without
     * it every engine that hands its TUN to tun2proxy carried nothing. The old six-argument
     * declaration did not match the library at all -- same symbol, different arguments.
     *
     * Returns 0 on normal shutdown, non-zero on error. BLOCKS until the TUN is torn down or
     * [stop] is called -- call from a background thread.
     */
    @JvmStatic
    external fun run(cliArgs: String, tunMtu: Char): Int

    /** Signals the running tun2proxy to shut down. Idempotent. */
    @JvmStatic
    external fun stop(): Int
}
