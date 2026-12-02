# monoio 0.2.0 — vendored with a 2-line Android fix

Unmodified upstream `monoio v0.2.0` (crates.io tarball, MIT OR Apache-2.0) with one
platform bug fixed: `legacy_call` in `src/driver/op/read.rs` and `src/driver/op/write.rs`
passed a `libc::off_t` to `pread64`/`pwrite64`, which take `off64_t`. On 64-bit ABIs
`off_t` happens to be `i64` so it compiles; on `armeabi-v7a` `off_t` is `i32` and the
build dies with E0308 ("expected i64, found i32"). Upstream replaced this code path in
monoio 0.3.x; until shadow-tls moves to it, the two call sites now use `off64_t` directly.

CI (the `shadowtls` job) points a `[patch.crates-io]` entry at this folder, so the shadow-tls
build compiles exactly this source. `cargo ndk` still passes `--locked`-free builds, so no
lock file is shipped here. The diff vs upstream is exactly the two `off_t`→`off64_t` lines
plus this README.
