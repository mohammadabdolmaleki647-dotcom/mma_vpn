# ============================================================================
# R8 / ProGuard rules — conservative: shrink unused LIBRARY code (androidx,
# compose, okhttp, gson internals, etc.) while keeping ALL app code and the
# native Xray core fully intact, so runtime behavior is unchanged.
# ============================================================================

# --- Keep the entire app (no obfuscation/removal of our own classes) --------
# App code is small compared to libraries; keeping it removes almost all risk
# of reflection/JNI/Gson breakage while libraries still get shrunk.
-keep class com.mlmvpn.** { *; }
-keep class com.therealaleph.** { *; }
-keepclassmembers class com.mlmvpn.** { *; }

# --- Native Xray core (also declared by the AAR's own consumer rules) -------
-keep class go.** { *; }
-keep class libv2ray.** { *; }

# Windscribe's Scapix JNI peers and callbacks are instantiated by libwsnet.so.
-keep class com.wsnet.** { *; }
-keep class com.scapix.** { *; }
-keep class com.windscribe.vpn.backend.openvpn.WSTunnelLib { *; }

# --- OpenVPN core (VPN Gate feature) ----------------------------------------
# net.openvpn.ovpn3.* is SWIG-generated: libovpn3.so instantiates these classes
# and invokes their methods by name from C++, so R8 must not rename or drop any
# of it. com.tim.** carries the service/config/Parcelable layer, plus
# DefaultVpnServiceNotification which is constructed reflectively from the class
# name string VpnGateEngine passes across to the :openvpn process.
-keep class net.openvpn.ovpn3.** { *; }
-keep class com.tim.** { *; }
-dontwarn com.tim.**

# --- JNI native methods -----------------------------------------------------
-keepclasseswithmembernames class * { native <methods>; }

# --- SoftEther SSL-VPN client (vendored kittoku.mvc, Apache-2.0) ------------
# Kept unobfuscated so its stack traces stay readable: this is protocol code where the only
# practical diagnosis is the exact class and line an exception came from, and R8's renaming
# turned those into "h2.b.a(SourceFile:640)".
-keep class kittoku.** { *; }

# --- Reflection-friendly attributes (Gson, coroutines, generics) ------------
# SourceFile + LineNumberTable keep release stack traces usable.
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod, Exceptions, SourceFile, LineNumberTable

# --- Enums (valueOf / values used reflectively) -----------------------------
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# --- Parcelable / Serializable ----------------------------------------------
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepclassmembers class * implements java.io.Serializable { *; }

# --- Gson (uses generic type info + no-arg construction) --------------------
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# --- OkHttp / Okio (ship their own rules; silence platform warnings) --------
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# --- ZXing (QR) -------------------------------------------------------------
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# --- Misc: don't fail on unresolved optional references ---------------------
-dontwarn go.**
-dontwarn libv2ray.**
-dontwarn javax.annotation.**
# The native OpenVPN adapter calls these callbacks and JNI entry points by name.
-keep class com.mlmvpn.scanner.openvpn.OpenVpnNative { *; }
-keepclassmembers class com.mlmvpn.scanner.openvpn.OpenVpnService$Session { *; }

# PowerTunnel / LibertyTunnel and patched LittleProxy use plugin callbacks and Netty reflection.
-keep class io.github.krlvm.powertunnel.** { *; }
-keep class org.littleshoot.proxy.** { *; }
-keep class io.netty.** { *; }

# i2pd registers its JNI methods and fatal callback by their upstream class and method names.
-keep class org.purplei2p.i2pd.nativelib.I2pdNative { native <methods>; }
-keep interface org.purplei2p.i2pd.nativelib.FatalHandler { void onFatal(java.lang.String); }

# Ouinet JNI looks up methods and native classes by name.
-keep class ie.equalit.ouinet.** { *; }

# Netty's all-in-one desktop JAR retains optional integrations which are absent on Android.
# These rules suppress only the missing optional APIs, not arbitrary missing classes. They do NOT
# provide these integrations: SCTP/serial, OpenSSL tcnative, JNDI, optional codecs, desktop
# logging and GraalVM helpers must not be assumed available. The PowerTunnel path is experimental.
-dontwarn com.fasterxml.aalto.**
-dontwarn com.google.protobuf.**
-dontwarn com.jcraft.jzlib.**
-dontwarn com.ning.compress.**
-dontwarn com.oracle.svm.core.annotate.**
-dontwarn com.sun.nio.sctp.**
-dontwarn gnu.io.**
-dontwarn io.netty.internal.tcnative.**
-dontwarn javax.naming.**
-dontwarn javax.xml.stream.**
-dontwarn lzma.sdk.**
-dontwarn net.jpountz.lz4.**
-dontwarn net.jpountz.xxhash.**
-dontwarn org.apache.log4j.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.eclipse.jetty.alpn.**
-dontwarn org.eclipse.jetty.npn.**
-dontwarn org.jboss.marshalling.**
-dontwarn org.slf4j.impl.StaticLoggerBinder
-dontwarn reactor.blockhound.**
-dontwarn sun.security.x509.**
