# Kadife — Session Handoff & Engineering Reference

**Kadife** (formerly **Perde**, `app.perde.vpn`) is a serverless, privacy-first Android VPN app with on-device DNS ad/tracker filtering, built with Kotlin + Jetpack Compose + Material 3 (**Kadife** AGSL curtain UI, Bodoni Moda + Albert Sans variable fonts), powered by auto-registered Cloudflare WARP over a patched AmneziaWG core (`com.zaneschepke:amneziawg-android:2.3.7`).

## Naming & Compatibility
- User-facing app name is **Kadife** (`v2.2.0`, `versionCode = 9`, `targetSdk = 36`, `minSdk = 26`).
- `applicationId` / `namespace` (`app.perde.vpn`), DataStore name (`perde_prefs_v1`), and core class names (`PerdeApplication`, `PerdeViewModel`, `PerdeRepository`, `PerdeConfigCodec`, `PerdeTileService`) intentionally stay unchanged to preserve in-place upgrades, existing encrypted DataStore data, and native JNI/socket bindings.

## Authoritative Pointers
- **Design reference:** `docs/design/kadife.html`
- **Design spec:** `docs/superpowers/specs/2026-11-28-perde-android-vpn-design.md` — read before changing tunnel architecture, UX flows, or privacy promises.
- **GitHub & Releases:** `https://github.com/Emirhanbaba31/perde-vpn`
  - **CI Workflows:**
    - `.github/workflows/native.yml` (**Tunnel core**) — runs `native/derle.sh` for `test` (vet, `-race`, bench, 20s fuzz) and ABIs `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`; uploads `jni-<abi>` artifacts (`*.so`). Callable via `workflow_call`.
    - `.github/workflows/android-ci.yml` (**Android CI**) — calls `native.yml`, downloads `jni-*` into `app/src/main/jniLibs`, then runs `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.
    - `.github/workflows/cihaz.yml` (**Device test**) — calls `native.yml`, merges `jni-*` into `app/src/main/jniLibs`, builds debug APK, runs `.github/cihaz/dene.py` in parallel parts (`ekran`, `islem`, `dongu`, `yuk`, `widget`) on API `34` and `30` `x86_64` `google_apis` emulators (`pixel_6`, KVM). Verifies WARP connect, blocklist downloads, blocked domains resolving to `0.0.0.0`/`127.0.0.1`/`::`, DoT port 853 block, UI screens, at most 5 frames in 10 idle seconds, the connection optimizer, update check, disconnect, and zero crashes/`RuntimeShader`/`SkSL` errors; uploads `goruntuler-<api>-<part>` (full size + `logcat.txt.gz`) and `kucuk-<api>-<part>` (half-size JPEG). "EKRAN OKUNAMADI" means uiautomator could not read the tree on the software GPU, not that text is missing.

## On-Device DNS Filter Architecture
- **Build & hook (`native/derle.sh`):** Clones `zaneschepke/amneziawg-android` `v2.3.7` (Go `1.24.4`, SHA-256 verified), copies `native/suzgec/*.go` and `native/kopru/*`, and patches `vpn/vpn.go` with a single-line wrapper: `device.NewDevice(suzCihaz{tunnel},`. Sets `-X github.com/amnezia-vpn/amneziawg-go/ipc.socketDirectory=/data/data/app.perde.vpn/cache/amneziawg`.
- **Core patches (`native/derle.sh`, `native/yama/*_test.go`):** upstream UDP sends wait forever when the socket buffer is full (stalled Wi-Fi). That hung `Peer.Stop()` during route changes and `Device.Close()` on disconnect, leaving the UI "connected". (1) `StdNetBind.send` sets a 2 s write deadline; (2) `Device.BindClose()` closes sockets before taking `device.net`'s lock. The `test` job reproduces both on unpatched code (a dummy interface with a 1 kbit `tbf` queue) and must fail there. If a core call takes over 5 s, `NativeFilter.yiginYaz()` dumps all goroutines to logcat (`SuzgecYigin`).
- **Packet wrapper (`native/kopru/suzgec_go.go`):** `suzCihaz` wraps `tun.Device`. `Read()` inspects outbound packets via `suz.Giden(...)` (drops by setting `sizes[i] = 0`, writes synthetic replies with `c.Device.Write`). `Write()` inspects inbound DNS replies via `suz.Gelen(...)` and replaces rewritten packets.
- **Filtering rules (`native/suzgec/suzgec.go`, `dns.go`, `paket.go`, `liste.go`, `sayac.go`):**
  - **UDP 53:** Matches queried domain and parent labels (`ustler`) against sorted 64-bit FNV-mixed hash slices (`Liste`). Blocked queries receive a synthetic `0.0.0.0` (A), `::` (AAAA), or empty answer (other types) with TTL `10` (`engelTTL`). First-fragment UDP 53 packets are dropped unless sender UID is exempt; non-zero fragment offsets are untouched.
  - **TCP 53:** Blocked with TCP RST (`rstKur`) unless sender UID is exempt; fragmented TCP 53 is dropped.
  - **DoT/DoH blocking (`DotEngel`):** Blocks port `853` and port `443` to known DoH IPv4/IPv6 addresses (`dohAdres`, unmapping IPv4-mapped IPv6). Sends TCP RST for non-fragmented TCP and drops UDP (e.g. DoH3). Exempts `KendiUid` and exempt app UIDs (`muaf`). `TurAtlatma` list entries are skipped when `DotEngel` is `false`. `FilterController` automatically sets `DotEngel = false` when Android Private DNS (`privateDnsServerName`) is manually configured.
  - **CNAME / SVCB / HTTPS cloaking:** `Gelen()` checks `tipCNAME` (5), `tipSVCB` (64), and `tipHTTPS` (65) target names in inbound DNS answers, skipping queries in the 15s `muaf` cache (allowed domains or exempt app UIDs, capped at 4096 entries).
  - **Exempt UIDs:** `FilterController` maps exempt package names (`FilterSettings.muaf`) to UIDs and sends `u <uid>` lines via `NativeFilter.kural(...)`. Go calls back into `NativeFilter.uidBul` (API 29+ `ConnectivityManager.getConnectionOwnerUid`) via JNI `suzgecUid`.
  - **Counter file:** `suzgec-sayac.json` in `context.filesDir` (`DosyaAc`). Flushed atomically (`.yeni` rename) every `2 * time.Minute`, on disconnect (`kaydet()`), and before update commit (`AppUpdater.kur`). Stores day number (`DilimSn` timezone offset), `engel`, `toplam`, `adlar` (capped at 3000), per-app `uyg` (uid → blocked, capped at 500, all uids below 10000 merged as 1000 "Sistem"; absent in files written by 2.1 and older), and 7-day `onceki`. `Temizle()` clears only today. CNAME blocks ask for the owner uid on the reply path, because allowed queries are not attributed. In-memory `olay` ring buffer keeps 300 recent events.
- **Blocklists (`core/filter/FilterModels.kt`, `BlocklistStore.kt`):** Downloaded to `files/listeler` with ETag/`If-None-Match`, temp-file validation (minimum line count `enAz`, 64 MB cap). Tiers: `0` Temel (`light`, `turk-adlist`, `doh`), `1` Dengeli (`pro`, `turk-adlist`, `tif.mini`, `doh`), `2` Sıkı (`ultimate`, `turk-adlist`, `popupads`, `tif.medium`, `native.{xiaomi,samsung,huawei,oppo-realme,vivo,tiktok}`, `doh`).
- **AdGuard DNS fallback (`Models.kt` `effectiveTuning()`, `FilterController.kt`):** When `filter.acik` is `true`, external AdGuard DNS is used only while `filter.yedekDns` is `true` (native filter unavailable in this build or blocklists not yet ready on disk). When `filter.acik` is `false`, `dataSaverPreset.blockAdsViaDns` decides.
- **JNI coupling (`native/kopru/suzgec_jni.c`, `core/filter/NativeFilter.kt`):** Exported symbols use `Java_app_perde_vpn_core_filter_NativeFilter_*` and look up `@Keep` static method `uidBul(ILjava/lang/String;ILjava/lang/String;I)I`. Renaming the package/object breaks `libam-go.so` unless `suzgec_jni.c` and `derle.sh` `socketDirectory` are updated together.

## UI File Map (`app/src/main/java/app/perde/vpn/ui/`)
- `KadifeApp.kt` — root navigation (`Ekran`), AGSL cloth lifecycle, gravity-sensor light (`EgimIsigi`), 1s live polling while connected & `STARTED`.
- `PerdeViewModel.kt` — tunnel, profile, filter, updater, and app-list state.
- `ekran/` — screens & sheets:
  - `AnaEkran.kt` — home curtain screen, blocked-domain impact tags, pull/tap ribbon.
  - `ReklamEkrani.kt` — ad filter toggle, weave strength picker, top blocked domains, recent events with allow/block actions, Private DNS warning.
  - `IyilestirmeBolumu.kt` — top of the connection screen: one-tap "Wi-Fi'yi iyileştir" (measure, route, verify, undo, advice).
  - `EngelOzeti.kt` — "Son 7 gün" weave (`kadife/Hafta.kt`) and "En çok deneyen uygulamalar" (API 29+), with the shared uid → name/icon cache.
  - `BaglantiEkrani.kt` — live RTT/jitter chart, route race (`findLowestPingRoute`), exit IP/PoP/WARP trace, DPI & speed presets, `ProfilBolumu`.
  - `AyarlarEkrani.kt` — one-tap updater, Wi-Fi-only list refresh, DNS, LAN bypass, Always-On/Lockdown link, Data Saver, WARP+ key, identity refresh, network memory, log entry.
  - `UygulamalarEkrani.kt` — per-app tunnel split (`EXCLUDE`/`INCLUDE`) and filter exemption (`muaf`).
  - `GunlukEkrani.kt` — redacted connection log view/share/copy/clear.
  - `ProfilBolumu.kt` — built-in WARP, custom `.conf`/QR import-export, isolated PC WARP 3-profile bundle.
  - `Pencereler.kt` — `KadifePencere`, `DnsPenceresi`, `WarpPlusPenceresi`, `OnayPenceresi`, `MetinAlani`.
  - `Ortak.kt` — `Ekran` enum (with cloth camera pose), shared rows, `SayfaGovdesi`, `SayfaBasligi`, `Giris`.
- `kadife/` — custom design system & rendering:
  - `KadifeTheme.kt` — `KadifeRenk`, `KadifeYazi` (Bodoni Moda + Albert Sans variable fonts), `LocalAzHareket`.
  - `Kumas.kt` & `KumasShader.kt` — spring physics, hit ring buffer (`MAX_HITS = 10`), API 33+ `RuntimeShader` (`KUMAS_AGSL`, capped at 1.5 px/dp, 20 fps while swaying) and API 26–32 Canvas fallback.
  - `Dinlenme.kt` — shared idle rule: after 6 s without interaction the cloth and ribbon ease to a stop and request **no frames** until woken (`uyanSinyal`). Gravity light redraws the cloth but does not restart the sway.
  - `Kurdele.kt` — notched, stitched satin pull/tap ribbon button.
  - `Ilmek.kt` — `IlmekSirasi`, stitches that tighten step by step (infinite transition only while running).
  - `Parcalar.kt` — `DonenSayi`, `AcilanYazi`, `DokumaSecici`, `DikisKademe`, `SatinDugme`, `KadifeAnahtar`, `RotaYarisi`, `IplikCubugu`, `Dugum`, `GecikmeCizgisi`.

## Live Surfaces (`service/`)
- `CanliYuzeyler.kt` refreshes the notification and the widget on state changes, on screen-on, and every 60 s while connected with the screen on. Nothing polls while the screen is off.
- `WidgetModeli.kt` holds all widget and notification texts (pure, tested). `WidgetCizer.kt` draws the whole widget as one bitmap, because RemoteViews cannot use the app fonts: cloth from `drawable-nodpi/widget_perde_{kapali,acik}.webp` (single frames of the engine in `docs/design/kadife.html`), Bodoni/Albert text and the notched ribbon. The ribbon's touch area in `layout/widget_kadife.xml` must match `KURDELE_DP`/`ALT_PAY_DP`.
- Without VPN permission the widget button opens the app instead of broadcasting. The `baglan` shortcut and the widget reuse `EXTRA_REQUEST_CONNECT`, which `MainActivity` ignores while already connected.

## One-Tap Connection Optimizer (`core/tunnel/BaglantiIyilestirici.kt`)
- Flow: `WifiOlcer.olc()` (RSSI, band, link speed, router latency via a protected socket to the default gateway) → `measureRtt(7)` → `TunnelManager.findLowestPingRoute()` → `measureRtt(7)` again. Keeps the new route only if median + jitter drops by at least `max(3 ms, 10%)` (`IyilestirmeKarari.belirginIyi`), otherwise `restoreRoute()` puts the old one back.
- Sets Speed Boost to `FAST` only from `OFF`, with Data Saver off and DNS on Cloudflare fast or custom (`FAST` would override Security/AdGuard DNS).
- Waits on the `Job` returned by `findLowestPingRoute()`; a cancelled job or changed `networkKey` means another operation owns the tunnel, so it steps back without touching the route.
- Needs only `ACCESS_WIFI_STATE`. Android does not let an app change channel, band, network or router settings, and the low-latency Wi-Fi lock works only while the app is in the foreground, so the UI must not promise those.

## One-Tap Updater (`core/update/AppUpdater.kt`, `UpdateReceiver.kt`)
- Checks `https://api.github.com/repos/Emirhanbaba31/perde-vpn/releases/latest`.
- On HTTP 403/429 (GitHub allows 60 anonymous API calls per hour per IP and WARP exits are shared) falls back to the `releases/latest` redirect, which tells whether the app is current but carries no digest, so nothing is installed from it.
- Picks asset matching `-<abi>.apk` (from `Build.SUPPORTED_ABIS`), falling back to `-universal.apk`.
- Requires a valid `sha256:` `digest` (64 hex chars) on the GitHub release asset; verifies HTTPS URL, byte size, SHA-256, `packageName`, and `versionCode >= installed` before committing via `PackageInstaller` (`USER_ACTION_NOT_REQUIRED` on API 31+).
- Flushes filter counters and persists `geri_baglan` before commit so `UpdateReceiver` (`MY_PACKAGE_REPLACED`) reconnects if VPN was active.

## Local Machine, Signing & Build Gotchas
- **No NDK locally:** `app/src/main/jniLibs/` is gitignored. If missing locally, `jniLibs.pickFirsts += "**/libam-go.so"` in `app/build.gradle.kts` falls back to the unfiltered AAR `libam-go.so`; `NativeFilter.kur()` returns `false` and the app falls back to AdGuard DNS.
- **Download filtered `libam-go.so` from CI (`Tunnel core`):**
  ```powershell
  gh run download <id> -p 'jni-*'
  # Copy each jni-<abi>/libam-go.so into app\src\main\jniLibs\<abi>\libam-go.so
  ```
- **Windows non-ASCII username (`Emirhan Demirköse`):**
  - Set `TEMP` and `TMP` to an ASCII directory (e.g. `C:\Users\Public\gtmp`) before running Gradle, otherwise Gradle fails with `Unable to establish loopback connection`.
  - Keep `android.overridePathCheck=true` and `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=COMPAT` in `gradle.properties`.
  - Keep forward slashes in `local.properties` (`sdk.dir=C\:/Users/...`).
  - **`keystore.properties` must be UTF-8 WITHOUT BOM** (`app/build.gradle.kts` reads it via `bufferedReader(Charsets.UTF_8)`).
  - **DataStore JVM unit tests on Windows:** Use an in-memory `DataStore<Preferences>` fake instead of multi-write `PreferenceDataStoreFactory.create`.
- **Release Signing Keystore (DO NOT COMMIT):**
  - `%USERPROFILE%\.perde-keys\perde-release.jks` (PKCS12, RSA-4096, alias `perde`), referenced by gitignored `keystore.properties`.
- **Standard verification command** (always check `$LASTEXITCODE` after running):
  ```powershell
  $env:TEMP = "C:\Users\Public\gtmp"; $env:TMP = "C:\Users\Public\gtmp"
  .\gradlew.bat --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
  if ($LASTEXITCODE -ne 0) { throw "Gradle failed: $LASTEXITCODE" }
  ```
- **Publish release APKs to GitHub Releases** (must keep `-arm64-v8a.apk` and `-universal.apk` suffixes for `AppUpdater`):
  ```powershell
  Copy-Item "app\build\outputs\apk\release\app-arm64-v8a-release.apk" "app\build\outputs\apk\release\Kadife-vX.Y.Z-arm64-v8a.apk" -Force
  Copy-Item "app\build\outputs\apk\release\app-universal-release.apk" "app\build\outputs\apk\release\Kadife-vX.Y.Z-universal.apk" -Force
  gh release create vX.Y.Z "app\build\outputs\apk\release\Kadife-vX.Y.Z-arm64-v8a.apk#Kadife-vX.Y.Z-arm64-v8a.apk" "app\build\outputs\apk\release\Kadife-vX.Y.Z-universal.apk#Kadife-vX.Y.Z-universal.apk" --title "Kadife vX.Y.Z"
  ```

## Hard Invariants (Preserve on Every Change)
1. **Cloudflare WARP AmneziaWG lock:** Built-in WARP configs in `PerdeConfigCodec` MUST lock `S1=0, S2=0, H1=1, H2=2, H3=3, H4=4` and `MTU=1280` (changing `S`/`H` breaks Cloudflare handshakes). `client_id` is metadata only. Custom imported `.conf` files keep all user AmneziaWG fields intact.
2. **Lockdown Mode safety:**
   - `FallbackPlanner.curatedEndpoints` keeps IPv4 literals ahead of `engage.cloudflareclient.com:2408` so cold-start Always-On works when pre-tunnel DNS is blocked.
   - `WarpApiClient.regClient` + `directIpRegClient` use `ProtectedSocketFactory` (`AmneziaGoBackendAdapter.protectSocket`) + `FallbackWarpDns` so `/reg` works under Always-On + Lockdown and ISP DNS poisoning. Keep `traceClient` **unprotected** so `/cdn-cgi/trace` and `measureRtt()` ALWAYS traverse the active VPN tunnel (never probe outside the tunnel).
   - `TunnelManager.refreshWarpIdentity()` registers the new identity before overwriting storage, re-checks connected state inside `opMutex`, rolls back to the previous identity if reconnect fails, and only best-effort deletes the old Cloudflare registration on success.
3. **Zero cleartext gap, safe cancellation & operation serialization:**
   - `AmneziaGoBackendAdapter.setUp()` calls `goBackend.setState(tunnel, UP, newConfig)` directly without `DOWN` first (the service stays up and the library rolls back on failure). **The library itself goes `DOWN -> UP` inside that call**, and Android then re-adds the routes one by one, so apps leak past the VPN meanwhile. Route changes must therefore never reach it: `YerindeYol.istek()` + `NativeFilter.yolDegistir()` change only the peer endpoint and `Jc/Jmin/Jmax` over UAPI while the interface stays open (`suzgecYol` in `native/kopru`). Each change first rebinds the UDP socket (`listen_port=0`) and protects the new one, so a stalled or blocked socket cannot spoil the remaining fallback attempts; if protecting fails, the full swap runs. Only DNS, app split, LAN bypass, metered, profile, `DpiPreset.OFF` or hostname-endpoint changes use the full swap, where `sealGap()` shortens the leak from about a second to 20-50 ms. A seal with a different app list was tried and leaks more: Android drops the old VPN network before the new one is ready. `dene.py` checks route swaps ("rota değişirken sızıntı yok"). `TunnelManager.findLowestPingRoute()` also swaps strictly `UP -> UP` with zero `setDown` calls, records `lastAppliedEndpoint`/`lastAppliedPreset` *before* `backend.setUp()`, verifies the final swap (falling back to original or `connectInternal`), and restores the original route on user cancel.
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
