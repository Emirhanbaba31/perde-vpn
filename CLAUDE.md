# Perde — Session Handoff & Engineering Reference

**Perde** (`app.perde.vpn`) is a serverless, high-speed, privacy-first Android VPN app built with Kotlin + Jetpack Compose + Material 3 (**Obsidian & Emerald** theme), powered by auto-registered Cloudflare WARP over AmneziaWG (`com.zaneschepke:amneziawg-android:2.3.7`).

## Authoritative Pointers
- **Design spec (user-approved):** `docs/superpowers/specs/2026-11-28-perde-android-vpn-design.md` — read before changing architecture, UX flows, or privacy promises.
- **Implementation plan:** `docs/superpowers/plans/2026-11-28-perde-android-vpn.md` — read for module boundaries and test coverage map.
- **GitHub & Releases:** `https://github.com/Emirhanbaba31/perde-vpn` (current release: `v1.5.0`, R8-minified signed release APKs `Perde-v1.5.0-arm64-v8a.apk` & `Perde-v1.5.0-universal.apk`).

## Local Machine & Build Gotchas
- **No NDK installed** (JDK 21, Android SDK 36, Build-Tools 35/36, Gradle 8.14.3). Keep using prebuilt Maven AARs (`amneziawg-android:2.3.7` bundles `libam-go.so`).
- **Windows non-ASCII username (`Emirhan Demirköse`):**
  - Keep `android.overridePathCheck=true` and `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=COMPAT` in `gradle.properties`. Changing `COMPAT` back to `UTF-8` breaks Gradle's Test Worker `@argfile` on Turkish Windows with `ClassNotFoundException: GradleWorkerMain`.
  - Keep forward slashes in `local.properties` (`sdk.dir=C\:/Users/...`) so Android Lint `PropertyEscape` stays green.
- **Standard verification command** (offline once deps cached):
  ```powershell
  .\gradlew.bat --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
  ```
- **Publish updated release APKs to GitHub Releases** (requires local gitignored `keystore.properties` pointing to `%USERPROFILE%\.perde-keys\perde-release.jks`):
  ```powershell
  Copy-Item "app\build\outputs\apk\release\app-arm64-v8a-release.apk" "app\build\outputs\apk\release\Perde-vX.Y.Z-arm64-v8a.apk" -Force
  Copy-Item "app\build\outputs\apk\release\app-universal-release.apk" "app\build\outputs\apk\release\Perde-vX.Y.Z-universal.apk" -Force
  gh release create vX.Y.Z "app\build\outputs\apk\release\Perde-vX.Y.Z-arm64-v8a.apk#Perde-vX.Y.Z-arm64-v8a.apk" "app\build\outputs\apk\release\Perde-vX.Y.Z-universal.apk#Perde-vX.Y.Z-universal.apk" --title "Perde vX.Y.Z"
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

## Current State (Android v1.5.0 — 2026-12-06)
- **Android (`:app`):** `v1.5.0` complete — builds on `v1.4.0` with **Gaming Profile (`SpeedBoostPreset.GAMING`)**, honest in-tunnel RTT/jitter measurement (`WarpApiClient.measureRtt`), atomic `UP -> UP` lowest-ping Cloudflare range finder (`TunnelManager.findLowestPingRoute`), and `coerceInputValues = true` in `PerdeRepository` (co-designed and cross-reviewed with Claude Opus 5.5).
  - **Joint Antigravity + Claude Opus 5.5 Audit Fixes (`v1.4.0`):**
    - Fixed critical `networkChangeJob` self-cancellation during Wi-Fi↔cellular recovery (`connect(forcedNetworkKey)` via serialized `opJob`).
    - Wired `AmneziaGoBackendAdapter.SimpleTunnel.onStateChange(DOWN)` -> `TunnelManager` (`opMutex`-guarded) so external OS / competing-VPN revocation transitions UI, notification, and QS Tile to `Error` immediately without false triggers on atomic `UP->UP` swaps.
    - Moved live stats sampling and bounded (64 KB) `.conf` file import onto `Dispatchers.IO`; surfaced Keystore decryption failures via `PerdeRepository.decryptFailureCount` + deduplicated log + buffered one-time snackbar while preserving encrypted custom profiles on disk.
    - Serialized `connect()` / `disconnect()` via single `@Volatile currentOpJob` (`previous?.cancel()` + `previous?.join()`), moved post-connect verification outside the `CancellationException -> setDown` block, added `refreshWarpIdentity` rollback + old registration cleanup, fixed `INCLUDE` mode overriding `.conf` `ExcludedApplications`, bumped `targetSdk = 36`, tightened `proguard-rules.pro`, added API 26–27 `network_security_config.xml`, and added GitHub Actions CI (`.github/workflows/android-ci.yml`).
  - **4-Tier Speed Boost Profiles (`SpeedBoostPreset`):** `Kapalı` / `Dengeli` / `Hızlı` / `Turbo` with pure `AppSettings.effectiveTuning()` conflict resolution against `DataSaverPreset` (Data Saver wins on data-costing knobs; Speed Boost controls watchdog & switch recovery timings, fast 1.1.1.1 DNS, light DPI start with auto-escalation, and 15s warm keepalive on Turbo) plus measured connect duration on Home & Logs.
  - **Signed Minified Release APKs:** Local RSA-4096 PKCS12 keystore outside git (`%USERPROFILE%\.perde-keys\perde-release.jks`) + gitignored `keystore.properties` (UTF-8 without BOM), verified with R8 minification & resource shrinking (`:app:assembleRelease`).
- **Verification:** Run `.\gradlew.bat --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease`.

## Likely Next-Session Tasks (After User Tests on Phone)
1. **Real-device Turkish ISP/carrier tuning:** If handshakes stall on Turkcell / Turk Telekom / Vodafone, inspect **Bağlantı Günlüğü** (now shareable with 1 tap) and tune `FallbackPlanner.curatedEndpoints` ports or `DpiPreset` `Jc/Jmin/Jmax` values.
2. **Production release keystore (optional):** Generate a local `.jks` outside git + `keystore.properties` and test R8-minified `:app:assembleRelease` on a physical device to confirm `proguard-rules.pro` `vpnService` keep rule at runtime.
3. **Optional Play Store readiness:** Replace `QUERY_ALL_PACKAGES` with `<queries>` launcher intent and switch `foregroundServiceType` from `specialUse` to `systemExempted` if publishing publicly.
4. **Repo visibility:** User may ask to switch `Emirhanbaba31/perde-vpn` from public to private (`gh repo edit Emirhanbaba31/perde-vpn --visibility private`) after downloading the APK.
