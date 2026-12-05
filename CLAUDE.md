# Perde — Session Handoff & Engineering Reference

**Perde** (`app.perde.vpn`) is a serverless, high-speed, privacy-first Android VPN app built with Kotlin + Jetpack Compose + Material 3 (**Obsidian & Emerald** theme), powered by auto-registered Cloudflare WARP over AmneziaWG (`com.zaneschepke:amneziawg-android:2.3.7`).

## Authoritative Pointers
- **Design spec (user-approved):** `docs/superpowers/specs/2026-11-28-perde-android-vpn-design.md` — read before changing architecture, UX flows, or privacy promises.
- **Implementation plan:** `docs/superpowers/plans/2026-11-28-perde-android-vpn.md` — read for module boundaries and test coverage map.
- **GitHub & Releases:** `https://github.com/Emirhanbaba31/perde-vpn` (current release: `v1.0.0`, universal APK `Perde-v1.0.0.apk`).

## Local Machine & Build Gotchas
- **No NDK installed** (JDK 21, Android SDK 36, Build-Tools 35/36, Gradle 8.14.3). Keep using prebuilt Maven AARs (`amneziawg-android:2.3.7` bundles `libam-go.so`).
- **Windows non-ASCII username (`Emirhan Demirköse`):**
  - Keep `android.overridePathCheck=true` and `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=COMPAT` in `gradle.properties`. Changing `COMPAT` back to `UTF-8` breaks Gradle's Test Worker `@argfile` on Turkish Windows with `ClassNotFoundException: GradleWorkerMain`.
  - Keep forward slashes in `local.properties` (`sdk.dir=C\:/Users/...`) so Android Lint `PropertyEscape` stays green.
- **Standard verification command** (offline once deps cached):
  ```powershell
  .\gradlew.bat --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
  ```
- **Publish updated APK to GitHub Releases:**
  ```powershell
  Copy-Item "app\build\outputs\apk\debug\app-debug.apk" "app\build\outputs\apk\debug\Perde-vX.Y.Z.apk" -Force
  gh release create vX.Y.Z "app\build\outputs\apk\debug\Perde-vX.Y.Z.apk#Perde-vX.Y.Z.apk" --title "Perde vX.Y.Z"
  ```

## Hard Invariants (Preserve on Every Change)
1. **Cloudflare WARP AmneziaWG lock:** Built-in WARP configs in `PerdeConfigCodec` MUST lock `S1=0, S2=0, H1=1, H2=2, H3=3, H4=4` and `MTU=1280` (changing `S`/`H` breaks Cloudflare handshakes). `client_id` is metadata only. Custom imported `.conf` files keep all user AmneziaWG fields intact.
2. **Lockdown Mode safety:**
   - `FallbackPlanner.curatedEndpoints` keeps IPv4 literals ahead of `engage.cloudflareclient.com:2408` so cold-start Always-On works when pre-tunnel DNS is blocked.
   - `WarpApiClient.regClient` uses `ProtectedSocketFactory` (`AmneziaGoBackendAdapter.protectSocket`) so `/reg` works under Always-On + Lockdown. Keep `traceClient` **unprotected** so `/cdn-cgi/trace` always traverses the active VPN tunnel.
   - `TunnelManager.refreshWarpIdentity()` registers the new identity before overwriting storage and re-checks connected state inside `opMutex`.
3. **Zero cleartext gap & safe cancellation:**
   - `AmneziaGoBackendAdapter.setUp()` calls `goBackend.setState(tunnel, UP, newConfig)` directly without `DOWN` first (`AbstractBackend` swaps atomically and rolls back on failure).
   - Wrap cancellation teardown `backend.setDown(...)` in `withContext(NonCancellable)`.
   - `WarpApiClient` uses `suspendCancellableCoroutine` (`awaitResponse`) so `cancelConnecting()` aborts HTTP calls immediately.
4. **Routing & self-exclusion:**
   - `PerdeConfigCodec.parseToAwgConfig()` ALWAYS strips `app.perde.vpn` from `ExcludedApplications` even when global exclusions are empty.
   - Custom split-route `.conf` files (`AllowedIPs` without `0.0.0.0/0` or `::/0`) stay untouched when LAN Bypass is ON. When LAN Bypass rewrites full-tunnel `AllowedIPs`, keep `/32` or `/128` host routes for declared DNS IPs.
   - Exported `.conf` and QR codes ALWAYS use compact `0.0.0.0/0, ::/0` (never the ~40-entry LAN-subtracted CIDR list).
5. **Secrets & release safety:**
   - `AndroidKeystoreCryptoBox` uses `setRandomizedEncryptionRequired(true)` and reads hardware-generated `cipher.iv`.
   - `ConnectionLogStore` redacts `PrivateKey`, `PresharedKey`, `Bearer`, JSON tokens/licenses, and bare 44-char WireGuard Base64 keys.
   - `app/proguard-rules.pro` keeps `AbstractBackend.vpnService` for R8 reflection (`isAlwaysOn`, `isLockdownEnabled`, `protectSocket`).
   - Zero analytics/telemetry, zero location permission, zero camera permission, no continuous idle animations.

## Current State (Android v1.3.0 — 2026-12-05)
- **Android (`:app`):** `v1.3.0` complete — builds on 5-tier Data Saver (`v1.1.0`) and **PC için WARP Paketi** (`v1.2.0`) with:
  - **Hardening (R1–R5):** Lockdown/DNS-poisoning IPv4 fallback DNS (`FallbackWarpDns` + `directIpRegClient` on `WarpApiClient`), deterministic active underlying network tracking + capability-churn deduplication (`NetworkFingerprintProvider` + `TunnelManager`), custom `.conf` handshake verification (`connectCustomProfile`), `opMutex`-guarded `applyWarpPlusLicense` with reconnect, Always-On warning + Android VPN Settings shortcut on Error card, and IPv6 WARP literal fallback (`[2606:4700:d0::a29f:c001]:2408`) reserved in the 6th attempt slot.
  - **UX & Packaging:** ABI splits (`arm64-v8a` ~18 MB + `armeabi-v7a` + `universal` ~58 MB), optional gitignored `keystore.properties` release signing support, 1-tap ErrorBanner recovery buttons, redacted `"Günlüğü Paylaş"`, `AppSplitMode` (Exclude vs Include-Only keeping `app.perde.vpn` inside the tunnel for truthful trace verification), and PC export `PrivateKey` warning + manual/stale cache cleanup.
- **PC Architecture Decision (Joint Antigravity + Claude Opus 5.5 3-round security audit):** Option A1 adopted (experimental `:desktop` module removed) to eliminate unsigned elevated JVM/service/reboot-lockout risks on Windows.
- **Verification:** Run `.\gradlew.bat --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.

## Likely Next-Session Tasks (After User Tests on Phone)
1. **Real-device Turkish ISP/carrier tuning:** If handshakes stall on Turkcell / Turk Telekom / Vodafone, inspect **Bağlantı Günlüğü** (now shareable with 1 tap) and tune `FallbackPlanner.curatedEndpoints` ports or `DpiPreset` `Jc/Jmin/Jmax` values.
2. **Production release keystore (optional):** Generate a local `.jks` outside git + `keystore.properties` and test R8-minified `:app:assembleRelease` on a physical device to confirm `proguard-rules.pro` `vpnService` keep rule at runtime.
3. **Optional Play Store readiness:** Replace `QUERY_ALL_PACKAGES` with `<queries>` launcher intent and switch `foregroundServiceType` from `specialUse` to `systemExempted` if publishing publicly.
4. **Repo visibility:** User may ask to switch `Emirhanbaba31/perde-vpn` from public to private (`gh repo edit Emirhanbaba31/perde-vpn --visibility private`) after downloading the APK.
