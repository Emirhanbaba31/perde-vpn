-keep class org.amnezia.awg.** { *; }
-keepclassmembers class org.amnezia.awg.backend.AbstractBackend {
    *** vpnService;
}
-keep class app.perde.vpn.core.tunnel.** { *; }
