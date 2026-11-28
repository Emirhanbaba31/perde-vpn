# Perde Android VPN Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build **Perde**, a serverless, high-speed, privacy-first Android VPN app powered by auto-registered Cloudflare WARP over AmneziaWG (`com.zaneschepke:amneziawg-android:2.3.7`) with DPI fallback, per-network memory, live privacy verification, split tunneling, LAN bypass, Quick Settings tile, and `.conf`/QR import-export.

**Architecture:** Single `:app` Android module using Kotlin + Jetpack Compose + Material 3 with clean package boundaries (`core/crypto`, `core/data`, `core/warp`, `core/tunnel`, `core/network`, `service`, `ui`) wired by a lightweight manual `AppContainer` inside `PerdeApplication`. Tunnel execution wraps `org.amnezia.awg.backend.GoBackend` behind a testable `TunnelBackend` interface so all fallback, network-handoff, and config-generation logic is 100% unit-tested on the JVM without requiring a rooted device or NDK.

**Tech Stack:** Kotlin 2.2.20, AGP 8.13.0, Gradle 8.14.3, Jetpack Compose + Material 3, `com.zaneschepke:amneziawg-android:2.3.7`, OkHttp 5.x, Jetpack DataStore + `kotlinx.serialization`, Android Keystore AES-256-GCM, Google Play Services Code Scanner, ZXing Core, JUnit 4 + Kotlin Coroutines Test.

**Spec:** `docs/superpowers/specs/2026-11-28-perde-android-vpn-design.md`

## Global Constraints

- App name: **Perde**; `applicationId = "app.perde.vpn"`; Turkish default strings (`values/strings.xml`) with English fallback (`values-en/strings.xml`).
- SDK bounds: `compileSdk = 36`, `targetSdk = 35`, `minSdk = 26`; Java 17 target with `isCoreLibraryDesugaringEnabled = true`.
- Tunnel library: `com.zaneschepke:amneziawg-android:2.3.7` (no NDK compilation).
- Cloudflare WARP compatibility invariant: built-in WARP configs MUST lock `S1 = 0`, `S2 = 0`, `H1 = 1`, `H2 = 2`, `H3 = 3`, `H4 = 4`, and `MTU = 1280`; `client_id` is stored as metadata only.
- Zero analytics/telemetry SDKs; zero location permission (`ACCESS_FINE_LOCATION`); zero camera permission (`CAMERA`); never log `PrivateKey` or WARP `token`.
- Perde (`app.perde.vpn`) MUST NEVER be excluded from its own VPN tunnel.
- No fake in-app Kill Switch toggle; guide users to Android System Always-on VPN & Lockdown (`Settings.ACTION_VPN_SETTINGS`).
- No continuous idle animations; animate only on state transitions; RX/TX stats polled at 1s ONLY while Home UI is `STARTED`.

## Review Focus

1. **IPv4/IPv6 CIDR subtraction boundary bugs:** Subtracting RFC1918/link-local/multicast from `0.0.0.0/0` and `::/0` must never produce overlapping/malformed CIDRs or accidentally drop public IPs like `1.1.1.1` or `162.159.192.1` (pinned in Task 2).
2. **Custom `.conf` split-route corruption:** Importing a corporate/private `.conf` with `AllowedIPs = 10.8.0.0/24` and LAN Bypass ON must preserve `10.8.0.0/24` untouched rather than stripping it (pinned in Task 2).
3. **Secret leakage into diagnostic logs:** Any error stacktrace, config dump, or API log passed to `ConnectionLogStore` must redact `PrivateKey`, `PresharedKey`, and Bearer tokens (pinned in Task 3).
4. **Lockdown Mode deadlock on WARP identity refresh or cold-start Always-On:** Reconnecting must prefer IPv4 literals over hostnames, and refreshing WARP identity while connected must complete `/reg` before replacing stored credentials (pinned in Task 4).
5. **Quick Settings Tile without VPN permission on Android 14+:** Tapping the tile before granting `VpnService.prepare` must not crash with background start restrictions; it must route to `MainActivity` cleanly (pinned in Task 5).

---

## File Map

- Build & Manifest: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/*`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/proguard-rules.pro`
- Crypto (`app/src/main/java/app/perde/vpn/core/crypto/`): `CryptoBox.kt`, `AndroidKeystoreCryptoBox.kt`
- Domain & Codec (`app/src/main/java/app/perde/vpn/core/tunnel/`): `Models.kt`, `CidrSubtractor.kt`, `PerdeConfigCodec.kt`, `TunnelBackend.kt`, `AmneziaGoBackendAdapter.kt`, `FallbackPlanner.kt`, `TunnelManager.kt`
- WARP & Data (`app/src/main/java/app/perde/vpn/core/warp/` & `core/data/`): `WarpApiClient.kt`, `WarpParsers.kt`, `PerdeRepository.kt`, `ConnectionLogStore.kt`
- Network (`app/src/main/java/app/perde/vpn/core/network/`): `NetworkFingerprintProvider.kt`
- Services & QR (`app/src/main/java/app/perde/vpn/service/`): `PerdeTileService.kt`, `NotificationHelper.kt`, `QrCodeHelper.kt`
- App & UI (`app/src/main/java/app/perde/vpn/` & `ui/`): `PerdeApplication.kt`, `AppContainer.kt`, `MainActivity.kt`, `ui/theme/Color.kt`, `ui/theme/Type.kt`, `ui/theme/Theme.kt`, `ui/PerdeApp.kt`, `ui/home/HomeScreen.kt`, `ui/profiles/ProfilesScreen.kt`, `ui/settings/SettingsScreen.kt`, `ui/settings/ExcludedAppsScreen.kt`, `ui/settings/LogsScreen.kt`, `ui/PerdeViewModel.kt`
- Resources: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-en/strings.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/res/drawable/*`, `app/src/main/res/mipmap-anydpi-v26/*`

---

### Task 1: Project Scaffolding, Gradle Setup & Keystore Crypto

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`, `gradlew`, `gradlew.bat`, `local.properties`
- Create: `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/app/perde/vpn/core/crypto/CryptoBox.kt`
- Create: `app/src/main/java/app/perde/vpn/core/crypto/AndroidKeystoreCryptoBox.kt`
- Test: `app/src/test/java/app/perde/vpn/core/crypto/CryptoBoxTest.kt`

**Interfaces:**
- Produces:
  - `interface CryptoBox { fun encrypt(plaintext: String): String; fun decrypt(ciphertext: String): String }`
  - `class AndroidKeystoreCryptoBox(alias: String = "perde_master_key") : CryptoBox`
  - `class AesGcmCryptoBox(keyBytes: ByteArray) : CryptoBox` (JVM-testable AES-256-GCM implementation shared cleanly or mirrored for unit tests)

- [ ] **Step 1: Initialize git repo & Gradle 8.14.3 Android project scaffold**
  - Create `.gitignore` (ignoring `local.properties`, `.gradle/`, `build/`, `*.iml`), `settings.gradle.kts`, root `build.gradle.kts` (AGP `8.13.0`, Kotlin `2.2.20`, Kotlin Compose & Serialization plugins), `gradle.properties` (`android.useAndroidX=true`, `org.gradle.jvmargs=-Xmx2048m`), `gradle/wrapper/gradle-wrapper.properties` pointing to `gradle-8.14.3-all.zip`, and `local.properties` pointing to local Android SDK.
  - Create `app/build.gradle.kts` with `applicationId = "app.perde.vpn"`, `compileSdk = 36`, `targetSdk = 35`, `minSdk = 26`, `isCoreLibraryDesugaringEnabled = true`, Compose BOM + Material 3 + Material Icons Extended, `com.zaneschepke:amneziawg-android:2.3.7`, `androidx.datastore:datastore-preferences`, `org.jetbrains.kotlinx:kotlinx-serialization-json`, `com.squareup.okhttp3:okhttp`, `com.google.android.gms:play-services-code-scanner`, `com.google.zxing:core`, JUnit 4, `kotlinx-coroutines-test`.
  - Create baseline `AndroidManifest.xml` declaring `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `QUERY_ALL_PACKAGES` (no location, no camera).

- [ ] **Step 2: Write failing crypto unit test `CryptoBoxTest.kt`**
  ```kotlin
  class CryptoBoxTest {
      @Test fun encryptDecryptRoundTrip() {
          val box = AesGcmCryptoBox(ByteArray(32) { it.toByte() })
          val cipher = box.encrypt("super-secret-warp-key")
          assertNotEquals("super-secret-warp-key", cipher)
          assertEquals("super-secret-warp-key", box.decrypt(cipher))
      }

      @Test fun randomIvProducesDistinctCiphertexts() {
          val box = AesGcmCryptoBox(ByteArray(32) { 7 })
          assertNotEquals(box.encrypt("same"), box.encrypt("same"))
      }

      @Test(expected = GeneralSecurityException::class)
      fun tamperedCiphertextFailsAuthentication() {
          val box = AesGcmCryptoBox(ByteArray(32) { 3 })
          val bytes = Base64.getDecoder().decode(box.encrypt("secret"))
          bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0xFF).toByte()
          box.decrypt(Base64.getEncoder().encodeToString(bytes))
      }
  }
  ```

- [ ] **Step 3: Implement `CryptoBox.kt` and `AndroidKeystoreCryptoBox.kt`**
  - `AesGcmCryptoBox` uses `AES/GCM/NoPadding`, 12-byte `SecureRandom` IV prepended to ciphertext, 128-bit auth tag, Base64 encoded.
  - `AndroidKeystoreCryptoBox` stores/loads an `AES` 256-bit `GCM` key in `"AndroidKeyStore"` under `alias` and uses the same `IV || ciphertext` format.

- [ ] **Step 4: Run Gradle unit tests to verify scaffold & crypto**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.core.crypto.CryptoBoxTest"`
  - Expected: `BUILD SUCCESSFUL`, 3 tests pass.

- [ ] **Step 5: Commit**
  - `git add -A && git commit -m "chore: scaffold Perde Android project and AES-GCM crypto layer"`

---

### Task 2: Domain Models, CIDR LAN Subtraction & AmneziaWG Config Codec

**Files:**
- Create: `app/src/main/java/app/perde/vpn/core/tunnel/Models.kt`
- Create: `app/src/main/java/app/perde/vpn/core/tunnel/CidrSubtractor.kt`
- Create: `app/src/main/java/app/perde/vpn/core/tunnel/PerdeConfigCodec.kt`
- Test: `app/src/test/java/app/perde/vpn/core/tunnel/CidrSubtractorTest.kt`
- Test: `app/src/test/java/app/perde/vpn/core/tunnel/PerdeConfigCodecTest.kt`

**Interfaces:**
- Produces:
  - `enum class DpiPreset(val jc: Int, val jmin: Int, val jmax: Int)` (`OFF(0,0,0)`, `LIGHT(4,40,70)`, `BALANCED(40,25,450)`, `AGGRESSIVE(120,23,911)`)
  - `enum class DnsPreset(val servers: List<String>)` (`CLOUDFLARE_FAST`, `CLOUDFLARE_SECURITY`, `ADGUARD`, `CUSTOM`)
  - `@Serializable data class WarpIdentity(val deviceId: String, val token: String, val privateKey: String, val publicKey: String, val peerPublicKey: String, val ipv4Address: String, val ipv6Address: String, val licenseKey: String, val clientId: String, val warpPlus: Boolean)`
  - `@Serializable data class CustomProfile(val id: String, val name: String, val rawConf: String, val createdAtMs: Long)`
  - `@Serializable data class WorkingEndpointRecord(val endpoint: String, val preset: DpiPreset, val lastSuccessEpochMs: Long)`
  - `@Serializable data class AppSettings(val activeProfileId: String = BUILTIN_WARP_ID, val dpiPreset: DpiPreset = DpiPreset.BALANCED, val dnsPreset: DnsPreset = DnsPreset.CLOUDFLARE_FAST, val customDns: String = "", val lanBypassEnabled: Boolean = true, val excludedPackages: Set<String> = emptySet())`
  - `object CidrSubtractor { fun subtractIpv4(universe: List<String>, excludes: List<String>): List<String>; fun subtractIpv6(universe: List<String>, excludes: List<String>): List<String>; fun fullTunnelWithLanBypass(): List<String> }`
  - `object PerdeConfigCodec`:
    - `fun buildWarpRuntimeConf(identity: WarpIdentity, endpoint: String, dpiPreset: DpiPreset, settings: AppSettings): String`
    - `fun buildWarpExportConf(identity: WarpIdentity, endpoint: String, dpiPreset: DpiPreset, dnsServers: List<String>): String`
    - `fun buildCustomRuntimeConf(profile: CustomProfile, settings: AppSettings): String`
    - `fun validateAndNormalizeImport(rawInput: String): ImportResult` (sealed: `Valid(suggestedName, normalizedConf)` | `AmneziaUriUnsupported` | `Invalid(reason)`)
    - `fun parseToAwgConfig(confText: String, excludedPackages: Set<String>, selfPackageName: String = "app.perde.vpn"): org.amnezia.awg.config.Config`

- [ ] **Step 1: Write failing tests `CidrSubtractorTest.kt` and `PerdeConfigCodecTest.kt`**
  - `CidrSubtractorTest`:
    - `lanBypassExcludesPrivateAndMulticastIpv4()` — verify `10.0.0.1`, `172.16.5.4`, `192.168.1.1`, `169.254.1.1`, `224.0.0.251` are NOT matched by any returned CIDR; verify `1.1.1.1`, `8.8.8.8`, `162.159.192.1`, `188.114.96.1` ARE matched; verify no overlapping intervals and total covered IPv4 count equals `2^32 - excludedCount`.
    - `lanBypassExcludesPrivateAndMulticastIpv6()` — verify `fe80::1`, `fc00::1`, `fd12::1`, `ff02::1` excluded while `2606:4700:4700::1111` included.
  - `PerdeConfigCodecTest`:
    - `warpRuntimeConfLocksCloudflareHeadersAndMtu()` — asserts `MTU = 1280`, `S1 = 0`, `S2 = 0`, `H1 = 1`, `H2 = 2`, `H3 = 3`, `H4 = 4`, `Jc = 40`, `Jmin = 25`, `Jmax = 450`.
    - `warpExportConfUsesCompactFullTunnelAllowedIps()` — asserts `AllowedIPs = 0.0.0.0/0, ::/0` and length < 550 chars (QR-safe).
    - `customSplitRouteConfPreservesPrivateAllowedIpsEvenWhenLanBypassOn()` — custom `.conf` with `AllowedIPs = 10.8.0.0/24` and `DNS = 10.8.0.1` remains intact; custom `.conf` with `AllowedIPs = 0.0.0.0/0` gets LAN bypass applied when enabled.
    - `validateImportRejectsAmneziaVpnUriWithSpecificError()` — input `"vpn://AAAA..."` returns `ImportResult.AmneziaUriUnsupported`.
    - `parseToAwgConfigNeverExcludesSelfPackage()` — passing `excludedPackages = setOf("app.perde.vpn", "com.bank.app")` excludes only `"com.bank.app"`.

- [ ] **Step 2: Run tests to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.core.tunnel.*"`

- [ ] **Step 3: Implement `Models.kt`, `CidrSubtractor.kt`, and `PerdeConfigCodec.kt`**
  - `CidrSubtractor` converts CIDRs to `[start, end]` intervals (`ULong` for IPv4, `BigInteger` for IPv6), subtracts excluded intervals, and decomposes remaining ranges into minimal power-of-two aligned CIDR blocks.
  - `PerdeConfigCodec` parses INI sections cleanly without stripping unknown AmneziaWG keys (`S1..S4`, `H1..H4`, `I1..I5`, `Jc`, `Jmin`, `Jmax`), enforces WARP header lock, applies global excluded apps minus `selfPackageName`, and builds `org.amnezia.awg.config.Config`.

- [ ] **Step 4: Run tests to verify pass**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.core.tunnel.*"`
  - Expected: `BUILD SUCCESSFUL`, all tests pass.

- [ ] **Step 5: Commit**
  - `git add -A && git commit -m "feat: add domain models, CIDR LAN subtractor, and AmneziaWG config codec"`

---

### Task 3: Cloudflare WARP API Client, Trace Parser & Encrypted DataStore Repository

**Files:**
- Create: `app/src/main/java/app/perde/vpn/core/warp/WarpParsers.kt`
- Create: `app/src/main/java/app/perde/vpn/core/warp/WarpApiClient.kt`
- Create: `app/src/main/java/app/perde/vpn/core/data/ConnectionLogStore.kt`
- Create: `app/src/main/java/app/perde/vpn/core/data/PerdeRepository.kt`
- Test: `app/src/test/java/app/perde/vpn/core/warp/WarpParsersTest.kt`
- Test: `app/src/test/java/app/perde/vpn/core/data/ConnectionLogStoreTest.kt`

**Interfaces:**
- Consumes: `CryptoBox` (Task 1), `WarpIdentity`, `CustomProfile`, `AppSettings`, `WorkingEndpointRecord`, `TraceResult` (Task 2)
- Produces:
  - `interface WarpApi { suspend fun register(publicKey: String, privateKey: String): WarpIdentity; suspend fun applyLicense(identity: WarpIdentity, licenseKey: String): WarpIdentity; suspend fun fetchTrace(): TraceResult }`
  - `class WarpApiClient(okHttpClient: OkHttpClient) : WarpApi`
  - `class ConnectionLogStore(maxLines: Int = 200)` with `val logs: StateFlow<List<String>>`, `fun log(tag: String, message: String)` (auto-redacts keys/tokens), `fun clear()`
  - `interface PerdeStore` & `class PerdeRepository(context: Context, cryptoBox: CryptoBox)` exposing `settingsFlow`, `warpIdentityFlow`, `customProfilesFlow`, `networkMemoryFlow` and suspend mutators for each.

- [ ] **Step 1: Write failing tests `WarpParsersTest.kt` and `ConnectionLogStoreTest.kt`**
  - `WarpParsersTest`:
    - `parseRegistrationResponseExtractsAddressesPeerKeyAndClientId()` — real Cloudflare `/v0a2158/reg` JSON fixture -> asserts `ipv4Address`, `ipv6Address`, `peerPublicKey`, `deviceId`, `token`, `clientId`, `licenseKey`.
    - `parseTraceResponseExtractsWarpStatusIpAndColo()` — fixture with `ip=104.28.201.4\nloc=TR\nwarp=on\ncolo=IST` -> asserts `ip`, `warpState = WarpState.ON`, `colo = "IST"`, `loc = "TR"`.
    - `maskIpHidesLastTwoOctets()` — `"104.28.201.4"` -> `"104.28.•••.•••"`.
  - `ConnectionLogStoreTest`:
    - `redactsPrivateKeyAndBearerTokensFromLogs()` — logging strings containing `PrivateKey = ABCD...=` or `Bearer 706115c2-...` or `"token":"..."` stores `[REDACTED]`.
    - `evictsOldestLinesBeyondCapacity()` — adding 250 lines keeps latest 200.

- [ ] **Step 2: Run tests to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.core.warp.*" --tests "app.perde.vpn.core.data.*"`

- [ ] **Step 3: Implement `WarpParsers.kt`, `WarpApiClient.kt`, `ConnectionLogStore.kt`, `PerdeRepository.kt`**
  - `WarpApiClient`: uses `https://api.cloudflareclient.com/v0a2158/reg` with standard headers (`CF-Client-Version: a-6.10-2158`, `User-Agent: okhttp/3.12.1`, `Content-Type: application/json; charset=UTF-8`); `fetchTrace()` calls `https://1.1.1.1/cdn-cgi/trace` with 5s connect/read timeout.
  - `PerdeRepository`: stores `WarpIdentity` JSON encrypted via `CryptoBox` in DataStore preferences; stores `AppSettings`, `List<CustomProfile>` (each `rawConf` also encrypted via `CryptoBox` because custom `.conf` files contain `PrivateKey`!), and `Map<String, WorkingEndpointRecord>`.

- [ ] **Step 4: Run tests to verify pass**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.core.warp.*" --tests "app.perde.vpn.core.data.*"`
  - Expected: `BUILD SUCCESSFUL`, all tests pass.

- [ ] **Step 5: Commit**
  - `git add -A && git commit -m "feat: add WARP API client, parsers, redacted log store, and encrypted repository"`

---

### Task 4: Network Fingerprint, Smart Fallback Engine & TunnelManager

**Files:**
- Create: `app/src/main/java/app/perde/vpn/core/network/NetworkFingerprintProvider.kt`
- Create: `app/src/main/java/app/perde/vpn/core/tunnel/TunnelBackend.kt`
- Create: `app/src/main/java/app/perde/vpn/core/tunnel/AmneziaGoBackendAdapter.kt`
- Create: `app/src/main/java/app/perde/vpn/core/tunnel/FallbackPlanner.kt`
- Create: `app/src/main/java/app/perde/vpn/core/tunnel/TunnelManager.kt`
- Create: `app/src/main/java/app/perde/vpn/AppContainer.kt`
- Create: `app/src/main/java/app/perde/vpn/PerdeApplication.kt`
- Test: `app/src/test/java/app/perde/vpn/core/tunnel/FallbackPlannerTest.kt`
- Test: `app/src/test/java/app/perde/vpn/core/tunnel/TunnelManagerTest.kt`

**Interfaces:**
- Consumes: `PerdeConfigCodec`, `WarpApi`, `PerdeStore`, `ConnectionLogStore`
- Produces:
  - `interface TunnelBackend { suspend fun setUp(name: String, config: Config); suspend fun setDown(name: String); fun getStats(name: String): TunnelStats?; fun isUp(name: String): Boolean; fun setAlwaysOnCallback(cb: () -> Unit); fun isAlwaysOnActive(): Boolean?; fun isLockdownActive(): Boolean? }`
  - `object FallbackPlanner { val curatedEndpoints: List<String>; fun planAttempts(preferredPreset: DpiPreset, remembered: WorkingEndpointRecord?, maxAttempts: Int = 6): List<FallbackCandidate> }`
  - `class TunnelManager(...)` with `val state: StateFlow<TunnelUiState>`, `fun connect()`, `fun disconnect()`, `fun toggle()`, `fun cancelConnecting()`, `fun refreshVerification()`, `suspend fun refreshWarpIdentity(): Result<Unit>`, `suspend fun applyWarpPlusLicense(key: String): Result<Unit>`, `fun onUnderlyingNetworkChanged(newKey: String)`, `fun sampleLiveStats(): TunnelStats?`

- [ ] **Step 1: Write failing tests `FallbackPlannerTest.kt` and `TunnelManagerTest.kt`**
  - `FallbackPlannerTest`:
    - `rememberedEndpointIsAlwaysFirstAttemptAndIpLiteralsPrecedeHostname()`
    - `planIsCappedAtSixAndEscalatesDpiPreset()`
  - `TunnelManagerTest` (using fake `TunnelBackend`, fake `WarpApi`, in-memory `PerdeStore`):
    - `connectRegistersWarpOnceAndSavesWorkingEndpointToNetworkMemory()`
    - `connectFallsBackWhenFirstCandidateHasNoRxTrafficAndSucceedsOnSecond()`
    - `connectOnCustomProfileSkipsWarpFallbackAndDoesNotAutoCallTrace()`
    - `networkSwitchWhileConnectedAppliesRememberedEndpointForNewNetwork()`
    - `refreshWarpIdentityWhileConnectedRegistersBeforeSwappingAndPreservesOldIdentityOnFailure()`

- [ ] **Step 2: Run tests to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.core.tunnel.FallbackPlannerTest" --tests "app.perde.vpn.core.tunnel.TunnelManagerTest"`

- [ ] **Step 3: Implement `NetworkFingerprintProvider`, `TunnelBackend`, `AmneziaGoBackendAdapter`, `FallbackPlanner`, `TunnelManager`, `AppContainer`, `PerdeApplication`**
  - `FallbackPlanner.curatedEndpoints`: IPv4 literals first (`162.159.192.1:2408`, `:500`, `:1701`, `:4500`, `162.159.193.1:2408`, `:500`, `162.159.195.1:2408`, `188.114.96.1:2408`, `97.1:2408`, `98.1:2408`, `99.1:2408`), then `engage.cloudflareclient.com:2408`.
  - `TunnelManager`: registers underlying non-VPN `NetworkCallback` only while `UP` (1.5s debounce), unregisters on `DOWN`; connects headlessly when triggered via `GoBackend.setAlwaysOnCallback` inside `PerdeApplication.onCreate()`.

- [ ] **Step 4: Run tests to verify pass**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.core.tunnel.*"`
  - Expected: `BUILD SUCCESSFUL`, all tests pass.

- [ ] **Step 5: Commit**
  - `git add -A && git commit -m "feat: implement network fingerprint, DPI fallback engine, and TunnelManager"`

---

### Task 5: Quick Settings Tile, Foreground Notification & QR Utilities

**Files:**
- Create: `app/src/main/java/app/perde/vpn/service/PerdeTileService.kt`
- Create: `app/src/main/java/app/perde/vpn/service/NotificationHelper.kt`
- Create: `app/src/main/java/app/perde/vpn/service/TunnelActionReceiver.kt`
- Create: `app/src/main/java/app/perde/vpn/service/QrCodeHelper.kt`
- Modify: `app/src/main/AndroidManifest.xml` (register `PerdeTileService`, `TunnelActionReceiver`)
- Test: `app/src/test/java/app/perde/vpn/service/QrAndTileLogicTest.kt`

**Interfaces:**
- Consumes: `TunnelManager`, `TunnelUiState` (Task 4)
- Produces:
  - `object TileStateMapper { fun toTileState(uiState: TunnelUiState): TileRenderModel }`
  - `object QrCodeHelper { fun generateQrMatrix(content: String, sizePx: Int = 512): BitMatrix; fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap; fun scanQrCode(activity: Activity, onResult: (String) -> Unit, onUnavailable: () -> Unit, onError: (String) -> Unit) }`
  - `class PerdeTileService : TileService()`
  - `class NotificationHelper(context: Context)`

- [ ] **Step 1: Write failing test `QrAndTileLogicTest.kt`**
  - `tileStateMapperMapsConnectedConnectingAndDisconnectedCleanly()`
  - `qrGeneratorEncodesStandardWarpExportConfWithinSafeByteLimit()`

- [ ] **Step 2: Run test to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.service.QrAndTileLogicTest"`

- [ ] **Step 3: Implement `PerdeTileService`, `NotificationHelper`, `TunnelActionReceiver`, `QrCodeHelper`**
  - `PerdeTileService.onClick()`: if `Connected`/`Connecting` -> `tunnelManager.disconnect()`; else if `VpnService.prepare(this) == null` -> `tunnelManager.connect()`; else launch `MainActivity` with `EXTRA_REQUEST_CONNECT = true` via `startActivityAndCollapse(PendingIntent)` on API 34+ and legacy `startActivityAndCollapse(Intent)` on API 26–33.
  - `QrCodeHelper.scanQrCode`: uses `GmsBarcodeScanning.getClient(activity)` with graceful fallback (`onUnavailable`) when GMS is absent.

- [ ] **Step 4: Run test to verify pass**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "app.perde.vpn.service.QrAndTileLogicTest"`
  - Expected: `BUILD SUCCESSFUL`, all tests pass.

- [ ] **Step 5: Commit**
  - `git add -A && git commit -m "feat: add Quick Settings tile, notifications, and QR helpers"`

---

### Task 6: "Perde" UI — Obsidian & Emerald Theme, Navigation & All Screens

**Files:**
- Create: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-en/strings.xml`, `app/src/main/res/values/themes.xml`
- Create: `app/src/main/res/drawable/ic_perde_shield.xml`, `app/src/main/res/drawable/ic_launcher_background.xml`, `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`
- Create: `app/src/main/java/app/perde/vpn/ui/theme/Color.kt`, `Type.kt`, `Theme.kt`
- Create: `app/src/main/java/app/perde/vpn/ui/PerdeViewModel.kt`, `ui/PerdeApp.kt`
- Create: `app/src/main/java/app/perde/vpn/ui/home/HomeScreen.kt`
- Create: `app/src/main/java/app/perde/vpn/ui/profiles/ProfilesScreen.kt`
- Create: `app/src/main/java/app/perde/vpn/ui/settings/SettingsScreen.kt`, `ExcludedAppsScreen.kt`, `LogsScreen.kt`
- Create: `app/src/main/java/app/perde/vpn/MainActivity.kt`

**Interfaces:**
- Consumes: `AppContainer`, `TunnelManager`, `PerdeRepository`, `PerdeConfigCodec`, `ConnectionLogStore`, `QrCodeHelper`
- Produces: Complete end-to-end runnable Compose application with 3-tab navigation (**Kalkan**, **Profiller**, **Ayarlar**) and sub-screens (**Hariç Tutulan Uygulamalar**, **Bağlantı Günlüğü**).

- [ ] **Step 1: Create theme, vector icon assets, and Turkish/English string resources**
  - Exact palette from spec: Canvas `#090C10`, Card `#11161D`, Border `#1E2733`, Elevated `#171E28`, Emerald `#10B981`, Glow `#064E3B`, Amber `#F59E0B`, Crimson `#EF4444`, Slate `#64748B`, Primary text `#F1F5F9`, Secondary text `#94A3B8`.
  - Clean minimalist Obsidian + Emerald Shield adaptive launcher icon.

- [ ] **Step 2: Implement `PerdeViewModel.kt` and `MainActivity.kt`**
  - Handles `VpnService.prepare` `ActivityResultLauncher`, `POST_NOTIFICATIONS` permission request on API 33+, `EXTRA_REQUEST_CONNECT` intent from `PerdeTileService`, and exposes unified `StateFlow` for UI.
  - Polls `tunnelManager.sampleLiveStats()` every 1s ONLY while `HomeScreen` is `STARTED` via `LaunchedEffect` + `repeatOnLifecycle(Lifecycle.State.STARTED)`.

- [ ] **Step 3: Implement `HomeScreen.kt` (Kalkan)**
  - Top bar with active profile badge + status indicator.
  - Center tactile Shield Ring button with spring state-transition animation (no continuous idle animation!) and cancel option while optimizing (`En hızlı yol aranıyor (x/6)`).
  - Live Privacy Verification Card: masked IP (tap to reveal/copy), `WARP Şifreli` / `WARP+` / `Özel Tünel Aktif` badge, Cloudflare PoP (`IST`), session duration, RX/TX totals & live speed; manual *"IP'yi Kontrol Et"* button for custom profiles.
  - Quick chips row: `DPI Modu`, `DNS`, `Hariç Tutulanlar (N)` — DPI & DNS chips show clear `"Özel Profil"` indicator when a custom profile is active.

- [ ] **Step 4: Implement `ProfilesScreen.kt` (Profiller)**
  - Built-in "Otomatik WARP" card (with active badge, Export `.conf` / QR actions) + list of custom profiles (Select, Export `.conf`, Show QR modal, Delete).
  - Add Profile controls: Import `.conf` file (`OpenDocument`), Scan QR (Google Code Scanner with fallback), Paste `.conf` dialog (with clear Turkish error on `vpn://` URI).

- [ ] **Step 5: Implement `SettingsScreen.kt`, `ExcludedAppsScreen.kt`, and `LogsScreen.kt`**
  - Settings: Excluded Apps entry, DNS preset selector + validated custom DNS dialog, DPI preset selector + Network Memory list/reset, LAN Bypass switch, Android System Kill Switch / Always-On live status card + `Settings.ACTION_VPN_SETTINGS` button, WARP+ License key dialog, Reset WARP Identity confirmation dialog, Connection Logs viewer.
  - ExcludedAppsScreen: search field, "Sistem uygulamalarını göster" switch, app icon + label + package checkbox list, `app.perde.vpn` permanently filtered out.

- [ ] **Step 6: Verify compilation & unit tests**
  - Run: `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`
  - Expected: `BUILD SUCCESSFUL`, `app/build/outputs/apk/debug/app-debug.apk` created.

- [ ] **Step 7: Commit**
  - `git add -A && git commit -m "feat: build Perde Compose UI with Obsidian/Emerald theme and all screens"`

---

### Task 7: Final Verification, APK Check & Claude Opus 5.5 Cross-Review

**Files:**
- Review: All files in `app/src/main/java/app/perde/vpn/` and `app/src/main/AndroidManifest.xml`
- Modify: Any fixes raised by Claude cross-review or lint checks

- [ ] **Step 1: Run full Gradle test suite + Android Lint + Debug APK build**
  - Run: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
  - Expected: All unit tests pass, zero fatal lint errors, `app-debug.apk` built cleanly.

- [ ] **Step 2: Independent cross-review with Claude (`claude-opus-5-5`)**
  - Invoke `claude.cmd -p --output-format json --permission-mode plan --no-session-persistence --effort high` to audit `PerdeConfigCodec`, `CidrSubtractor`, `TunnelManager`, `AmneziaGoBackendAdapter`, `PerdeTileService`, `AndroidManifest.xml`, and `CryptoBox` for real Android VPN bugs, leaks, or spec gaps.

- [ ] **Step 3: Address any confirmed high/medium findings & re-verify**
  - Apply verified fixes, add regression tests if needed, re-run `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`, and commit.
