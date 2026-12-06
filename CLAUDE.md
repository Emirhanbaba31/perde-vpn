# Perde — Session Handoff & Engineering Reference

**Perde** (`app.perde.vpn`) is a serverless, high-speed, privacy-first Android VPN app built with Kotlin + Jetpack Compose + Material 3 (**Obsidian & Emerald** theme), powered by auto-registered Cloudflare WARP over AmneziaWG (`com.zaneschepke:amneziawg-android:2.3.7`).

## Authoritative Pointers
- **Design spec (user-approved):** `docs/superpowers/specs/2026-11-28-perde-android-vpn-design.md` — read before changing architecture, UX flows, or privacy promises.
- **Implementation plan:** `docs/superpowers/plans/2026-11-28-perde-android-vpn.md` — read for module boundaries and test coverage map.
- **GitHub & Releases:** `https://github.com/Emirhanbaba31/perde-vpn`
  - **Latest Release:** `v1.5.0` (`versionCode = 6`, `targetSdk = 36`, commit `b87e4b2`)
  - **Signed R8 Release APKs:** `Perde-v1.5.0-arm64-v8a.apk` (11.51 MB) & `Perde-v1.5.0-universal.apk` (36.48 MB)
  - **CI Workflow:** `.github/workflows/android-ci.yml` (`gradlew` committed with executable mode `100755`)

## Local Machine, Signing & Build Gotchas
- **No NDK installed** (JDK 21, Android SDK 36, Build-Tools 35/36, Gradle 8.14.3). Keep using prebuilt Maven AARs (`amneziawg-android:2.3.7` bundles `libam-go.so`).
- **Windows non-ASCII username (`Emirhan Demirköse`):**
  - Keep `android.overridePathCheck=true` and `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=COMPAT` in `gradle.properties`. Changing `COMPAT` back to `UTF-8` breaks Gradle's Test Worker `@argfile` on Turkish Windows with `ClassNotFoundException: GradleWorkerMain`.
  - Keep forward slashes in `local.properties` (`sdk.dir=C\:/Users/...`) so Android Lint `PropertyEscape` stays green.
  - **`keystore.properties` must be UTF-8 WITHOUT BOM:** PowerShell 5.1 `Set-Content -Encoding UTF8` prepends a BOM (`\uFEFF`) which breaks `Properties.load` (`storeFile` becomes `null`). `app/build.gradle.kts` reads `keystore.properties` via `bufferedReader(Charsets.UTF_8)`.
  - **DataStore JVM unit tests on Windows:** Do not use `PreferenceDataStoreFactory.create` with multiple writes on Windows JVM tests (`File.renameTo` cannot overwrite an existing file on Windows); use an in-memory `DataStore<Preferences>` fake as in `PerdeRepositoryTest`.
- **Release Signing Keystore (DO NOT COMMIT):**
  - Stored outside git at `%USERPROFILE%\.perde-keys\perde-release.jks` (PKCS12, RSA-4096, alias `perde`, SHA-256 cert digest `f92238e578e01ac22520a73fad7fe59687c73ecd16a3af3f0a828193868f2c74`).
  - Referenced by gitignored `keystore.properties` in repo root.
  - Upgrading from old debug-signed `v1.0.0`–`v1.3.0` requires a one-time uninstall; `v1.4.0`+ updates cleanly in place.
- **Standard verification command** (offline once deps cached; 78 unit tests + lint + debug + R8 signed release):
  ```powershell
  .\gradlew.bat --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
  ```
- **Publish updated release APKs to GitHub Releases:**
  ```powershell
  Copy-Item "app\build\outputs\apk\release\app-arm64-v8a-release.apk" "app\build\outputs\apk\release\Perde-vX.Y.Z-arm64-v8a.apk" -Force
  Copy-Item "app\build\outputs\apk\release\app-universal-release.apk" "app\build\outputs\apk\release\Perde-vX.Y.Z-universal.apk" -Force
  gh release create vX.Y.Z "app\build\outputs\apk\release\Perde-vX.Y.Z-arm64-v8a.apk#Perde-vX.Y.Z-arm64-v8a.apk" "app\build\outputs\apk\release\Perde-vX.Y.Z-universal.apk#Perde-vX.Y.Z-universal.apk" --title "Perde vX.Y.Z"
  ```

## Hard Invariants (Preserve on Every Change)
1. **Cloudflare WARP AmneziaWG lock:** Built-in WARP configs in `PerdeConfigCodec` MUST lock `S1=0, S2=0, H1=1, H2=2, H3=3, H4=4` and `MTU=1280` (changing `S`/`H` breaks Cloudflare handshakes). `client_id` is metadata only. Custom imported `.conf` files keep all user AmneziaWG fields intact.
2. **Lockdown Mode safety:**
   - `FallbackPlanner.curatedEndpoints` keeps IPv4 literals ahead of `engage.cloudflareclient.com:2408` so cold-start Always-On works when pre-tunnel DNS is blocked.
   - `WarpApiClient.regClient` + `directIpRegClient` use `ProtectedSocketFactory` (`AmneziaGoBackendAdapter.protectSocket`) + `FallbackWarpDns` so `/reg` works under Always-On + Lockdown and ISP DNS poisoning. Keep `traceClient` **unprotected** so `/cdn-cgi/trace` and `measureRtt()` ALWAYS traverse the active VPN tunnel (never probe outside the tunnel).
   - `TunnelManager.refreshWarpIdentity()` registers the new identity before overwriting storage, re-checks connected state inside `opMutex`, rolls back to the previous identity if reconnect fails, and only best-effort deletes the old Cloudflare registration on success.
3. **Zero cleartext gap, safe cancellation & operation serialization:**
   - `AmneziaGoBackendAdapter.setUp()` calls `goBackend.setState(tunnel, UP, newConfig)` directly without `DOWN` first (`AbstractBackend` swaps atomically and rolls back on failure). `TunnelManager.findLowestPingRoute()` also swaps strictly `UP -> UP` with zero `setDown` calls, records `lastAppliedEndpoint`/`lastAppliedPreset` *before* `backend.setUp()`, verifies the final swap (falling back to original or `connectInternal`), and restores the original route on user cancel.
   - All lifecycle ops (`connect`, `disconnect`, `findLowestPingRoute`) serialize through `TunnelManager.enqueueOp()` (`@Volatile currentOpJob`, `previous?.cancel()`, `previous?.join()`, then `opMutex.withLock`).
   - `onUnderlyingNetworkChanged` MUST enqueue recovery via `connect(forcedNetworkKey)` rather than calling `connectInternal()` on `networkChangeJob` (otherwise `stopNetworkObserver()` cancels the running coroutine itself).
   - Post-connect verification (`runVerificationInternal` / `measureLiveRtt`) MUST stay outside `catch (CancellationException) { backend.setDown(...) }` so cancelling a trace during a config swap never drops the tunnel.
   - `AmneziaGoBackendAdapter.SimpleTunnel.onStateChange(DOWN)` routes to `TunnelManager.handleExternalTunnelDown()`, which acquires `opMutex` and checks `status is Connected && !backend.isUp(TUNNEL_NAME)` before transitioning to `Error` (immune to transient `DOWN` during atomic `UP -> UP` swaps and user `disconnect()`).
   - Wrap cancellation teardown `backend.setDown(...)` in `withContext(NonCancellable)` and never swallow `CancellationException` inside `runCatching` in suspending loops.
4. **Routing, self-exclusion & preset precedence:**
   - `PerdeConfigCodec.parseToAwgConfig()` ALWAYS strips `app.perde.vpn` from `ExcludedApplications` even when global exclusions are empty. In `INCLUDE` mode with non-empty `includedPackages`, strip any `[Interface]` `ExcludedApplications` line and inject `IncludedApplications` including `app.perde.vpn` (so trace/RTT still traverses the tunnel).
   - Custom split-route `.conf` files (`AllowedIPs` without `0.0.0.0/0` or `::/0`) stay untouched when LAN Bypass is ON. When LAN Bypass rewrites full-tunnel `AllowedIPs`, keep `/32` or `/128` host routes for declared DNS IPs.
   - Exported `.conf` and QR codes ALWAYS use compact `0.0.0.0/0, ::/0` (never the ~40-entry LAN-subtracted CIDR list).
   - `AppSettings.effectiveTuning()` is the single source of truth for `DataSaverPreset` vs `SpeedBoostPreset` (`OFF`, `BALANCED`, `FAST`, `TURBO`, `GAMING`): Data Saver wins on data-costing controls (`forceMetered`, AdGuard DNS, `maxDpiPreset`, `keepaliveSec`); Speed Boost controls timing knobs and (when Data Saver is `OFF`) fast `1.1.1.1` DNS, warm keepalive (`15s` on `TURBO`/`GAMING`), and `LIGHT` DPI start **except** when user explicitly selected `DpiPreset.AGGRESSIVE` (so "Agresif DPI Dene" never becomes a dead end).
5. **Secrets, IO & release safety:**
   - `AndroidKeystoreCryptoBox` uses `setRandomizedEncryptionRequired(true)` and reads hardware-generated `cipher.iv`.
   - `PerdeRepository` uses `Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }`, preserves encrypted custom profiles on disk on decrypt failure, and surfaces decrypt failures via `decryptFailureCount` + deduplicated log + buffered `Channel` snackbar in `PerdeViewModel`.
   - `ConnectionLogStore` redacts `PrivateKey`, `PresharedKey`, `Bearer`, JSON tokens/licenses, and bare 44-char WireGuard Base64 keys.
   - `sampleLiveStats()` and `.conf` file import (64 KB limit) run on `Dispatchers.IO`.
   - `res/xml/network_security_config.xml` disallows cleartext traffic (protects API 26–27).
   - `app/proguard-rules.pro` keeps `org.amnezia.awg.**` and `AbstractBackend.vpnService` for R8 reflection (`isAlwaysOn`, `isLockdownEnabled`, `protectSocket`).
   - Zero analytics/telemetry, zero location permission, zero camera permission, no continuous idle animations.

## Current State (Android v1.5.0 — 2026-12-06)
- **Shipped versions:**
  - `v1.0.0`: Core WARP + AmneziaWG, DPI presets, Network Memory, LAN Bypass, Split Tunnel, QR/conf import-export, QS Tile, Always-On/Lockdown.
  - `v1.1.0`: 5-tier Data Saver (`OFF` / `LIGHT` / `BALANCED` / `AGGRESSIVE` / `ULTRA`).
  - `v1.2.0`: Isolated PC WARP 3-profile export bundle for official signed AmneziaWG for Windows (Option A1; experimental `:desktop` module removed).
  - `v1.3.0`: Lockdown/DNS-poisoning `FallbackWarpDns`, deterministic underlying network observer, custom `.conf` handshake verification, `opMutex` WARP+ license flow, IPv6 fallback slot, `INCLUDE` split mode, redacted log sharing, ABI splits.
  - `v1.4.0`: Joint Antigravity + Claude Opus 5.5 audit fixes (Critical network-switch self-cancellation, High external VPN revocation sync, signed R8 release APKs, IO dispatch for stats & 64 KB bounded `.conf` import, Keystore decrypt failure surfacing, serialized `enqueueOp`, `targetSdk = 36`, API 26–27 cleartext block, GitHub Actions CI) + 4-tier Speed Boost profiles (`OFF` / `BALANCED` / `FAST` / `TURBO`).
  - `v1.5.0`: **Gaming Profile (`SpeedBoostPreset.GAMING`)**, honest in-tunnel RTT + MAD jitter measurement (`WarpApiClient.measureRtt`, auto on `GAMING` connect + 1-tap `"Ping Ölç"`), atomic `UP -> UP` lowest-ping Cloudflare range finder (`TunnelManager.findLowestPingRoute`, `"En Düşük Pingli Yolu Bul"`), and `coerceInputValues = true` in `PerdeRepository`.
- **Verification status:** 78/78 unit tests passing, `lintDebug` & `lintVitalRelease` clean, `assembleDebug` & R8-minified signed `assembleRelease` green (`apksigner verify` confirmed).

## Next-Session Real-Device Checklist & Tasks
1. **Physical phone smoke test of R8-minified `v1.5.0`:**
   - First-time WARP registration, connect/disconnect, cold start under Android Always-On + Lockdown Mode, and verify live `isAlwaysOn` / `isLockdown` badges (confirms `proguard-rules.pro` `AbstractBackend.vpnService` keep rule at runtime).
   - Test QR scanner, `.conf` import, and PC WARP bundle export under R8.
   - Start another VPN app (or toggle VPN off in Android Settings) while connected to confirm UI, notification, and QS Tile transition immediately to `Error`.
   - Run `"En Düşük Pingli Yolu Bul"` in **Oyun** mode and inspect **Bağlantı Günlüğü** (`PING_OPT` lines) on Turkcell / Türk Telekom / Vodafone to verify:
     1. Whether AmneziaWG resets per-peer `rxBytes` on `UP -> UP` swaps (if counters don't reset, `waitForTunnelHandshakeOrRx` should compare `rxBytes > preSwapRx` instead of `> 0L`).
     2. Whether `TURBO`/`GAMING` 3.0s watchdog timeout needs slight upward tuning on slower cellular handshakes.
2. **Optional Play Store readiness:** Replace `QUERY_ALL_PACKAGES` with `<queries>` launcher intent and switch `foregroundServiceType` from `specialUse` to `systemExempted` if publishing publicly.
3. **Repo visibility:** User may ask to switch `Emirhanbaba31/perde-vpn` from public to private (`gh repo edit Emirhanbaba31/perde-vpn --visibility private`) after downloading APKs.
4. **Backup reminder:** Remind user (if not already done) to back up `%USERPROFILE%\.perde-keys\perde-release.jks` and `keystore.properties`.
