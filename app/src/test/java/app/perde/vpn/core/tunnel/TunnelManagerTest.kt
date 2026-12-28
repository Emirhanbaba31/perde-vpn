package app.perde.vpn.core.tunnel

import app.perde.vpn.core.data.ConnectionLogStore
import app.perde.vpn.core.data.PerdeStore
import app.perde.vpn.core.warp.WarpApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TunnelManagerTest {

    private class InMemoryPerdeStore(
        private val yieldOnSuspend: Boolean = false,
    ) : PerdeStore {
        private val settings = MutableStateFlow(AppSettings())
        private val identity = MutableStateFlow<WarpIdentity?>(null)
        private val pcIdentity = MutableStateFlow<WarpIdentity?>(null)
        private val profiles = MutableStateFlow<List<CustomProfile>>(emptyList())
        private val memory = MutableStateFlow<Map<String, WorkingEndpointRecord>>(emptyMap())

        override val settingsFlow: Flow<AppSettings> = settings
        override val warpIdentityFlow: Flow<WarpIdentity?> = identity
        override val pcWarpIdentityFlow: Flow<WarpIdentity?> = pcIdentity
        override val customProfilesFlow: Flow<List<CustomProfile>> = profiles
        override val networkMemoryFlow: Flow<Map<String, WorkingEndpointRecord>> = memory

        override suspend fun getSettings(): AppSettings {
            if (yieldOnSuspend) yield()
            return settings.value
        }

        override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
            if (yieldOnSuspend) yield()
            settings.value = transform(settings.value)
        }

        override suspend fun getWarpIdentity(): WarpIdentity? {
            if (yieldOnSuspend) yield()
            return identity.value
        }

        override suspend fun saveWarpIdentity(identity: WarpIdentity) {
            if (yieldOnSuspend) yield()
            this.identity.value = identity
        }

        override suspend fun clearWarpIdentity() {
            if (yieldOnSuspend) yield()
            identity.value = null
        }

        override suspend fun getPcWarpIdentity(): WarpIdentity? {
            if (yieldOnSuspend) yield()
            return pcIdentity.value
        }

        override suspend fun savePcWarpIdentity(identity: WarpIdentity) {
            if (yieldOnSuspend) yield()
            pcIdentity.value = identity
        }

        override suspend fun clearPcWarpIdentity() {
            if (yieldOnSuspend) yield()
            pcIdentity.value = null
        }

        override suspend fun getCustomProfiles(): List<CustomProfile> {
            if (yieldOnSuspend) yield()
            return profiles.value
        }

        override suspend fun upsertCustomProfile(profile: CustomProfile) {
            if (yieldOnSuspend) yield()
            profiles.value = profiles.value.filterNot { it.id == profile.id } + profile
        }

        override suspend fun deleteCustomProfile(id: String) {
            if (yieldOnSuspend) yield()
            profiles.value = profiles.value.filterNot { it.id == id }
        }

        override suspend fun getNetworkMemory(): Map<String, WorkingEndpointRecord> {
            if (yieldOnSuspend) yield()
            return memory.value
        }

        override suspend fun saveWorkingEndpoint(networkKey: String, record: WorkingEndpointRecord) {
            if (yieldOnSuspend) yield()
            memory.value = memory.value + (networkKey to record)
        }

        override suspend fun clearNetworkMemory() {
            if (yieldOnSuspend) yield()
            memory.value = emptyMap()
        }
    }

    private class FakeBackend(
        private var workingEndpoints: Set<String> = setOf("162.159.192.1:2408"),
        private val requireOutboundTrafficForHandshake: Boolean = false,
        private val yieldOnSuspend: Boolean = false,
    ) : TunnelBackend {
        val startedEndpoints = mutableListOf<String>()
        val startedConfigs = mutableListOf<Config>()
        val meteredHistory = mutableListOf<Boolean>()
        var lastIsMetered: Boolean = false
        var setDownCalls = 0
        var alwaysOnCb: (() -> Unit)? = null
        var stateChangeCb: ((String, Boolean) -> Unit)? = null
        var up = false
        var currentEndpoint: String = ""
        var fakeHandshakeEpochMs: Long? = null
        var fakeTxBytes: Long = 1024L
        var outboundTrafficTriggered: Boolean = false
        var failPublicKeys: Set<String> = emptySet()

        override suspend fun setUp(name: String, config: Config, isMetered: Boolean) {
            if (yieldOnSuspend) yield()
            val ep = config.peers.first().endpoint.orElse(null)?.toString().orEmpty()
            currentEndpoint = ep
            lastIsMetered = isMetered
            meteredHistory += isMetered
            startedEndpoints += ep
            startedConfigs += config
            outboundTrafficTriggered = false
            up = true
        }

        override suspend fun setDown(name: String) {
            if (yieldOnSuspend) yield()
            setDownCalls++
            up = false
        }

        override fun getStats(name: String): TunnelStats? {
            if (!up) return null
            val lastPrivKey = startedConfigs.lastOrNull()?.`interface`?.keyPair?.publicKey?.toBase64()
            if (lastPrivKey != null && lastPrivKey in failPublicKeys) {
                return TunnelStats(rxBytes = 0L, txBytes = 256L, latestHandshakeEpochMs = 0L)
            }
            val hasRx = workingEndpoints.any { currentEndpoint.contains(it) } &&
                (!requireOutboundTrafficForHandshake || outboundTrafficTriggered)
            return if (hasRx) {
                TunnelStats(
                    rxBytes = 2048L,
                    txBytes = fakeTxBytes,
                    latestHandshakeEpochMs = fakeHandshakeEpochMs ?: System.currentTimeMillis(),
                )
            } else {
                TunnelStats(rxBytes = 0L, txBytes = 256L, latestHandshakeEpochMs = 0L)
            }
        }

        override fun isUp(name: String): Boolean = up
        override fun setAlwaysOnCallback(cb: () -> Unit) {
            alwaysOnCb = cb
        }

        override fun setStateChangeCallback(cb: (name: String, isUp: Boolean) -> Unit) {
            stateChangeCb = cb
        }

        override fun isAlwaysOnActive(): Boolean? = false
        override fun isLockdownActive(): Boolean? = false
    }

    private class FakeWarpApi(
        var failRegister: Boolean = false,
        var onFetchTrace: (() -> Unit)? = null,
        var rttProvider: (() -> RttMeasurement)? = null,
    ) : WarpApi {
        var registerCalls = 0
        var traceCalls = 0
        var measureRttCalls = 0
        val deletedDeviceIds = mutableListOf<String>()
        private val peerKp = KeyPair()

        override suspend fun register(publicKey: String, privateKey: String): WarpIdentity {
            registerCalls++
            if (failRegister) throw IOException("Lockdown or ISP blocked /reg")
            return WarpIdentity(
                deviceId = "dev-$registerCalls",
                token = "tok-$registerCalls",
                privateKey = privateKey,
                publicKey = publicKey,
                peerPublicKey = peerKp.publicKey.toBase64(),
                ipv4Address = "172.16.0.2",
                ipv6Address = "2606:4700:110:8bd5::2",
                licenseKey = "lic-$registerCalls",
                clientId = "VYX7",
                warpPlus = false,
            )
        }

        override suspend fun applyLicense(identity: WarpIdentity, licenseKey: String): WarpIdentity {
            return identity.copy(licenseKey = licenseKey, warpPlus = true)
        }

        override suspend fun deleteRegistration(identity: WarpIdentity) {
            deletedDeviceIds += identity.deviceId
        }

        override suspend fun fetchTrace(): TraceResult {
            traceCalls++
            onFetchTrace?.invoke()
            return TraceResult(ip = "104.28.201.4", warpState = WarpTraceState.ON, colo = "IST", loc = "TR")
        }

        override suspend fun measureRtt(samples: Int): RttMeasurement {
            measureRttCalls++
            return rttProvider?.invoke() ?: RttMeasurement(
                medianMs = 34L,
                jitterMs = 3L,
                minMs = 30L,
                maxMs = 40L,
                sampleCount = samples,
                colo = "IST",
            )
        }
    }

    @Test
    fun connectRegistersWarpOnceAndSavesWorkingEndpointToNetworkMemory() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "cell:28601" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()

        val status = manager.state.value.status
        assertTrue("Expected Connected, got $status", status is TunnelStatus.Connected)
        assertEquals(1, api.registerCalls)
        assertEquals(1, api.traceCalls)
        assertEquals("IST", manager.state.value.trace?.colo)

        val mem = store.getNetworkMemory()["cell:28601"]
        assertNotNull(mem)
        assertEquals("162.159.192.1:2408", mem?.endpoint)
    }

    @Test
    fun connectFallsBackWhenFirstCandidateHasNoRxTrafficAndSucceedsOnSecond() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:500"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "cell:28602" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()

        val status = manager.state.value.status
        assertTrue("Expected Connected after fallback, got $status", status is TunnelStatus.Connected)
        assertEquals("162.159.192.1:500", (status as TunnelStatus.Connected).activeEndpoint)
        assertTrue(backend.startedEndpoints.size >= 2)
        assertEquals("162.159.192.1:500", store.getNetworkMemory()["cell:28602"]?.endpoint)
    }

    @Test
    fun connectOnCustomProfileSkipsWarpFallbackAndDoesNotAutoCallTrace() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val kp = KeyPair()
        val peerKp = KeyPair()
        val customConf = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.8.0.2/24
            DNS = 10.8.0.1

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.10:51820
            AllowedIPs = 10.8.0.0/24
        """.trimIndent()
        store.upsertCustomProfile(CustomProfile("c1", "Office", customConf, 1L))
        store.updateSettings { it.copy(activeProfileId = "c1") }

        val backend = FakeBackend(workingEndpoints = emptySet())
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:abc" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()

        assertTrue(manager.state.value.status is TunnelStatus.Connected)
        assertEquals(0, api.registerCalls)
        assertEquals(0, api.traceCalls)
        assertNull(manager.state.value.trace)
        assertEquals(1, backend.startedEndpoints.size)
    }

    @Test
    fun networkSwitchWhileConnectedAppliesRememberedEndpointForNewNetwork() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.saveWorkingEndpoint(
            "cell:28603",
            WorkingEndpointRecord("188.114.96.1:2408", DpiPreset.AGGRESSIVE, 100L),
        )
        var currentNet = "wifi:home"
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408", "188.114.96.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { currentNet },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()
        assertEquals("162.159.192.1:2408", (manager.state.value.status as TunnelStatus.Connected).activeEndpoint)

        currentNet = "cell:28603"
        manager.onUnderlyingNetworkChanged("cell:28603")
        advanceUntilIdle()

        val statusAfter = manager.state.value.status as TunnelStatus.Connected
        assertEquals("188.114.96.1:2408", statusAfter.activeEndpoint)
        assertEquals(DpiPreset.AGGRESSIVE, statusAfter.activePreset)
    }

    @Test
    fun refreshWarpIdentityWhileConnectedPreservesOldIdentityOnFailure() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()
        val originalId = store.getWarpIdentity()?.deviceId
        assertEquals("dev-1", originalId)

        api.failRegister = true
        val failedResult = manager.refreshWarpIdentity()
        assertTrue(failedResult.isFailure)
        assertEquals("dev-1", store.getWarpIdentity()?.deviceId)
        assertTrue("Tunnel must remain connected on refresh failure", manager.state.value.status is TunnelStatus.Connected)
    }

    @Test
    fun fallbackDoesNotDropTunnelBetweenAttempts() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:500"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "cell:28601" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()

        assertTrue(manager.state.value.status is TunnelStatus.Connected)
        assertEquals("Should not drop tunnel to DOWN between fallback attempts", 0, backend.setDownCalls)
    }

    @Test
    fun alwaysOnCallbackDoesNotReconnectWhenAlreadyConnected() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()
        val startsBefore = backend.startedEndpoints.size

        backend.alwaysOnCb?.invoke()
        advanceUntilIdle()

        assertEquals(startsBefore, backend.startedEndpoints.size)
    }

    @Test
    fun networkSwitchWithFreshHandshakeDoesNotTriggerFalseReconnect() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
            networkStallCheckMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()
        val startsBefore = backend.startedEndpoints.size

        // Simulate fresh handshake after roaming even with unchanged idle rxBytes
        backend.fakeHandshakeEpochMs = System.currentTimeMillis() + 60_000L
        manager.onUnderlyingNetworkChanged("wifi:2")
        advanceUntilIdle()

        assertEquals("Fresh handshake on new network should not trigger unnecessary reconnect", startsBefore, backend.startedEndpoints.size)
    }

    @Test
    fun dataSaverBalancedPassesMeteredTrueAndCapsDpiPreset() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.updateSettings {
            it.copy(
                dpiPreset = DpiPreset.AGGRESSIVE,
                dataSaverPreset = DataSaverPreset.BALANCED,
            )
        }
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()

        val status = manager.state.value.status as TunnelStatus.Connected
        assertEquals(DpiPreset.BALANCED, status.activePreset)
        assertEquals(true, backend.lastIsMetered)

        // Switching to LIGHT should turn forceMetered back to false
        store.updateSettings { it.copy(dataSaverPreset = DataSaverPreset.LIGHT) }
        manager.connect()
        advanceUntilIdle()
        assertEquals(false, backend.lastIsMetered)
    }

    @Test
    fun dataSaverBalancedPassesMeteredTrueOnCustomProfile() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val kp = KeyPair()
        val peerKp = KeyPair()
        val customConf = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.8.0.2/24
            DNS = 10.8.0.1

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.10:51820
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()
        store.upsertCustomProfile(CustomProfile("c1", "Custom", customConf, 1L))
        store.updateSettings {
            it.copy(
                activeProfileId = "c1",
                dataSaverPreset = DataSaverPreset.BALANCED,
            )
        }
        val backend = FakeBackend(workingEndpoints = setOf("198.51.100.10:51820"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()

        assertTrue(manager.state.value.status is TunnelStatus.Connected)
        assertEquals(true, backend.lastIsMetered)
    }

    @Test
    fun dataSaverUltraSkipsIdleStallCheckOnNetworkSwitchWithoutRememberedRoute() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.updateSettings {
            it.copy(
                dpiPreset = DpiPreset.AGGRESSIVE,
                dataSaverPreset = DataSaverPreset.ULTRA,
            )
        }
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
            networkStallCheckMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()
        val status = manager.state.value.status as TunnelStatus.Connected
        assertEquals(DpiPreset.LIGHT, status.activePreset)
        assertEquals(true, backend.lastIsMetered)
        val startsBefore = backend.startedEndpoints.size

        // Simulate stale handshake timestamp + flat RX while idle across network switch
        backend.fakeHandshakeEpochMs = 1L
        manager.onUnderlyingNetworkChanged("wifi:2")
        advanceUntilIdle()

        assertEquals(
            "ULTRA (keepalive=0) must skip idle stall check and avoid reconnect loop",
            startsBefore,
            backend.startedEndpoints.size,
        )
    }

    @Test
    fun dataSaverUltraProbeTriggersHandshakeAndReusesSingleTraceResult() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.updateSettings {
            it.copy(
                dpiPreset = DpiPreset.BALANCED,
                dataSaverPreset = DataSaverPreset.ULTRA,
            )
        }
        val backend = FakeBackend(
            workingEndpoints = setOf("162.159.192.1:2408"),
            requireOutboundTrafficForHandshake = true,
        )
        val api = FakeWarpApi(
            onFetchTrace = { backend.outboundTrafficTriggered = true },
        )
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 200L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
        )

        manager.connect()
        advanceUntilIdle()

        assertTrue(manager.state.value.status is TunnelStatus.Connected)
        assertEquals("Probe trace should be reused without a duplicate fetchTrace call", 1, api.traceCalls)
        assertEquals("IST", manager.state.value.trace?.colo)
    }

    @Test
    fun dataSaverUltraRecoversOnNetworkSwitchWhenOutboundTxGrowsWithoutRxReply() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.updateSettings {
            it.copy(
                dpiPreset = DpiPreset.BALANCED,
                dataSaverPreset = DataSaverPreset.ULTRA,
            )
        }
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
            networkStallCheckMs = 100L,
        )

        manager.connect()
        advanceUntilIdle()
        val startsBefore = backend.startedEndpoints.size

        // Simulate stale handshake + app sending outbound bytes (tx grows) with zero RX reply
        backend.fakeHandshakeEpochMs = 1L
        manager.onUnderlyingNetworkChanged("cell:28601")
        testScheduler.advanceTimeBy(75L) // past debounce, inside stall check window
        backend.fakeTxBytes = 8192L
        advanceUntilIdle()

        assertTrue(
            "ULTRA should auto-recover when outbound TX grows without RX/handshake progress",
            backend.startedEndpoints.size > startsBefore,
        )
    }

    @Test
    fun pcWarpIdentityIsIsolatedFromPhoneIdentityAndReusedAcrossExports() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()
        val phoneId = store.getWarpIdentity()
        assertNotNull(phoneId)
        assertNull(store.getPcWarpIdentity())

        val firstPc = manager.getOrCreatePcWarpIdentity().getOrThrow()
        assertEquals(phoneId, store.getWarpIdentity())
        assertTrue(
            "PC WARP identity must use a separate keypair from the phone identity",
            firstPc.privateKey != phoneId!!.privateKey,
        )

        val regCountAfterFirst = api.registerCalls
        val secondPc = manager.getOrCreatePcWarpIdentity().getOrThrow()
        assertEquals(firstPc, secondPc)
        assertEquals("Existing PC identity should be reused without re-registering", regCountAfterFirst, api.registerCalls)

        // Refreshing phone identity must NEVER overwrite PC identity.
        manager.refreshWarpIdentity().getOrThrow()
        assertEquals(firstPc, store.getPcWarpIdentity())
        assertTrue(store.getWarpIdentity()!!.privateKey != phoneId.privateKey)
    }

    @Test
    fun refreshPcWarpIdentityPreservesExistingPcIdentityOnFailureAndNeverTouchesPhoneIdentity() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()
        val phoneId = store.getWarpIdentity()!!
        val originalPc = manager.getOrCreatePcWarpIdentity().getOrThrow()

        // Failing refresh keeps existing PC identity intact
        api.failRegister = true
        val failed = manager.refreshPcWarpIdentity()
        assertTrue(failed.isFailure)
        assertEquals(originalPc, store.getPcWarpIdentity())
        assertEquals(phoneId, store.getWarpIdentity())

        // Succeeding refresh replaces ONLY PC identity
        api.failRegister = false
        val renewedPc = manager.refreshPcWarpIdentity().getOrThrow()
        assertTrue(renewedPc.privateKey != originalPc.privateKey)
        assertEquals(renewedPc, store.getPcWarpIdentity())
        assertEquals(phoneId, store.getWarpIdentity())
    }

    @Test
    fun customProfileWithKeepaliveFailsAndTearsDownWhenPeerUnresponsive() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val kp = KeyPair()
        val peerKp = KeyPair()
        val customConf = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.8.0.2/24

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.99:51820
            AllowedIPs = 10.8.0.0/24
            PersistentKeepalive = 25
        """.trimIndent()
        store.upsertCustomProfile(CustomProfile("c-dead", "DeadOffice", customConf, 1L))
        store.updateSettings { it.copy(activeProfileId = "c-dead") }

        val backend = FakeBackend(workingEndpoints = emptySet())
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()

        assertTrue("Unresponsive custom peer must report Error, got ${manager.state.value.status}", manager.state.value.status is TunnelStatus.Error)
        assertEquals("Failed custom peer must tear down tunnel", 1, backend.setDownCalls)
        assertEquals("Keepalive custom config should not trigger trace probe", 0, api.traceCalls)
    }

    @Test
    fun customFullTunnelProfileWithoutKeepaliveProbesAndFailsWhenUnresponsive() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val kp = KeyPair()
        val peerKp = KeyPair()
        val customConf = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.8.0.2/24

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.99:51820
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()
        store.upsertCustomProfile(CustomProfile("c-dead-full", "DeadFull", customConf, 1L))
        store.updateSettings { it.copy(activeProfileId = "c-dead-full") }

        val backend = FakeBackend(workingEndpoints = emptySet())
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()

        assertTrue(manager.state.value.status is TunnelStatus.Error)
        assertEquals(1, backend.setDownCalls)
    }

    @Test
    fun repeatedNetworkCapabilitiesForSamePendingNetworkDoNotResetStallCheck() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
            networkStallCheckMs = 100L,
        )

        manager.connect()
        advanceUntilIdle()
        val startsBefore = backend.startedEndpoints.size

        // Simulate stalled tunnel after switching to cellular, while RSSI signal changes fire every 40ms.
        backend.fakeHandshakeEpochMs = 1L
        manager.onUnderlyingNetworkChanged("cell:28601")
        testScheduler.advanceTimeBy(40L)
        manager.onUnderlyingNetworkChanged("cell:28601")
        testScheduler.advanceTimeBy(40L)
        manager.onUnderlyingNetworkChanged("cell:28601")
        testScheduler.advanceTimeBy(40L)
        manager.onUnderlyingNetworkChanged("cell:28601")
        advanceUntilIdle()

        assertTrue(
            "Repeated events for the same pending network must not cancel the stall recovery timer",
            backend.startedEndpoints.size > startsBefore,
        )
    }

    @Test
    fun applyWarpPlusLicenseUpgradesIdentityAndReconnectsUnderMutex() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:1" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()
        val startsBefore = backend.startedEndpoints.size

        val res = manager.applyWarpPlusLicense("AAAA-BBBB-CCCC")
        advanceUntilIdle()

        assertTrue(res.isSuccess)
        assertEquals("AAAA-BBBB-CCCC", store.getWarpIdentity()?.licenseKey)
        assertEquals(true, store.getWarpIdentity()?.warpPlus)
        assertTrue(
            "Applying WARP+ license while connected should reconnect cleanly",
            backend.startedEndpoints.size > startsBefore,
        )
    }

    @Test
    fun networkChangeRecoveryWithSuspendingStoreAndBackendDoesNotSelfCancel() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore(yieldOnSuspend = true)
        store.saveWorkingEndpoint(
            networkKey = "cell:28601",
            record = WorkingEndpointRecord(
                endpoint = "162.159.192.1:500",
                preset = DpiPreset.AGGRESSIVE,
                lastSuccessEpochMs = 1L,
            ),
        )
        val backend = FakeBackend(
            workingEndpoints = setOf("162.159.192.1:2408", "162.159.192.1:500"),
            yieldOnSuspend = true,
        )
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
            networkStallCheckMs = 80L,
        )

        manager.connect()
        advanceUntilIdle()
        assertTrue(manager.state.value.status is TunnelStatus.Connected)

        // 1) Remembered-route network switch with real suspending calls must not self-cancel.
        manager.onUnderlyingNetworkChanged("cell:28601")
        advanceUntilIdle()

        val afterRemembered = manager.state.value.status as? TunnelStatus.Connected
        assertNotNull("Expected Connected after remembered-route switch, got ${manager.state.value.status}", afterRemembered)
        assertEquals("cell:28601", afterRemembered?.networkKey)
        assertEquals("162.159.192.1:500", afterRemembered?.activeEndpoint)
        assertEquals("Recovery must swap atomically without calling setDown", 0, backend.setDownCalls)

        // 2) Stall-recovery network switch with real suspending calls must also succeed without self-cancelling.
        backend.fakeHandshakeEpochMs = 1L
        manager.onUnderlyingNetworkChanged("wifi:office")
        advanceUntilIdle()

        val afterStall = manager.state.value.status as? TunnelStatus.Connected
        assertNotNull("Expected Connected after stall recovery, got ${manager.state.value.status}", afterStall)
        assertEquals("wifi:office", afterStall?.networkKey)
        assertEquals(0, backend.setDownCalls)
    }

    @Test
    fun externalVpnRevocationTransitionsConnectedTunnelToError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val notifiedStatuses = mutableListOf<TunnelStatus>()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            onNotificationStateChanged = { notifiedStatuses += it.status },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()
        assertTrue(manager.state.value.status is TunnelStatus.Connected)

        // Simulate transient DOWN callback while tunnel is still UP (atomic swap): must be ignored.
        backend.stateChangeCb?.invoke(TunnelManager.TUNNEL_NAME, false)
        advanceUntilIdle()
        assertTrue(manager.state.value.status is TunnelStatus.Connected)

        // Simulate real OS / other-VPN revocation: backend is now DOWN and fires stateChange(false).
        backend.up = false
        backend.stateChangeCb?.invoke(TunnelManager.TUNNEL_NAME, false)
        advanceUntilIdle()

        assertTrue("Expected Error on external VPN revocation, got ${manager.state.value.status}", manager.state.value.status is TunnelStatus.Error)
        assertTrue(notifiedStatuses.last() is TunnelStatus.Error)
    }

    @Test
    fun rapidConnectAndDisconnectPreserveLastCallerOrder() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore(yieldOnSuspend = true)
        val backend = FakeBackend(
            workingEndpoints = setOf("162.159.192.1:2408"),
            yieldOnSuspend = true,
        )
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        manager.disconnect()
        manager.connect()
        advanceUntilIdle()
        assertTrue("Last call connect() must win, got ${manager.state.value.status}", manager.state.value.status is TunnelStatus.Connected)

        manager.connect()
        manager.disconnect()
        advanceUntilIdle()
        assertEquals(TunnelStatus.Disconnected, manager.state.value.status)
    }

    @Test
    fun speedBoostTurboAppliesLightDpiStartWarmKeepaliveAndFastDns() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.updateSettings {
            it.copy(
                dpiPreset = DpiPreset.BALANCED,
                dnsPreset = DnsPreset.ADGUARD,
                speedBoostPreset = SpeedBoostPreset.TURBO,
            )
        }
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:fast" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()

        val connected = manager.state.value.status as? TunnelStatus.Connected
        assertNotNull(connected)
        assertEquals(DpiPreset.LIGHT, connected?.activePreset)
        assertEquals(SpeedBoostPreset.TURBO, connected?.activeSpeedBoost)
        val appliedConfig = backend.startedConfigs.last()
        assertEquals(15, appliedConfig.peers.first().persistentKeepalive.orElse(0))
        assertTrue(appliedConfig.`interface`.dnsServers.any { it.hostAddress == "1.1.1.1" })
    }

    @Test
    fun refreshWarpIdentityDeletesOldRegistrationOnSuccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()
        assertEquals("dev-1", store.getWarpIdentity()?.deviceId)

        val res = manager.refreshWarpIdentity()
        advanceUntilIdle()

        assertTrue(res.isSuccess)
        assertEquals("dev-2", store.getWarpIdentity()?.deviceId)
        assertEquals(listOf("dev-1"), api.deletedDeviceIds)
    }

    @Test
    fun gamingPresetMeasuresRttAutomaticallyAfterConnect() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.updateSettings { it.copy(speedBoostPreset = SpeedBoostPreset.GAMING) }
        val backend = FakeBackend(workingEndpoints = setOf("162.159.192.1:2408"))
        val api = FakeWarpApi()
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:game" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()

        assertEquals(1, api.measureRttCalls)
        assertEquals(34L, manager.state.value.rtt?.medianMs)
        assertEquals(3L, manager.state.value.rtt?.jitterMs)
        assertEquals("IST", manager.state.value.rtt?.colo)
    }

    @Test
    fun findLowestPingRouteSelectsFastestRangeAtomicallyAndSavesMemory() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.updateSettings {
            it.copy(
                dpiPreset = DpiPreset.AGGRESSIVE,
                speedBoostPreset = SpeedBoostPreset.GAMING,
            )
        }
        val backend = FakeBackend(
            workingEndpoints = setOf(
                "162.159.192.1:2408",
                "162.159.193.1:2408",
                "162.159.195.1:2408",
                "188.114.96.1:2408",
            ),
            yieldOnSuspend = true,
        )
        val rttByHost = mapOf(
            "162.159.192.1" to RttMeasurement(52L, 8L, 45L, 65L, 3, "FRA"),
            "162.159.193.1" to RttMeasurement(21L, 2L, 19L, 24L, 3, "IST"),
            "162.159.195.1" to RttMeasurement(38L, 5L, 34L, 45L, 3, "SOF"),
            "188.114.96.1" to RttMeasurement(21L, 6L, 18L, 31L, 3, "IST"),
        )
        val api = FakeWarpApi(
            rttProvider = {
                val host = backend.currentEndpoint.substringBefore(":")
                rttByHost[host] ?: RttMeasurement(99L, 10L, 90L, 110L, 3, "CF")
            },
        )
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "cell:28601" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()
        assertEquals("162.159.192.1:2408", (manager.state.value.status as TunnelStatus.Connected).activeEndpoint)

        manager.findLowestPingRoute()
        advanceUntilIdle()

        val connected = manager.state.value.status as? TunnelStatus.Connected
        assertNotNull(connected)
        assertEquals("162.159.193.1:2408", connected?.activeEndpoint)
        assertEquals(DpiPreset.LIGHT, connected?.activePreset)
        assertEquals(21L, manager.state.value.rtt?.medianMs)
        assertEquals(2L, manager.state.value.rtt?.jitterMs)
        assertNull(manager.state.value.pingOptimization)
        assertEquals("Lowest-ping optimization must swap UP->UP without setDown", 0, backend.setDownCalls)

        val mem = store.getNetworkMemory()["cell:28601"]
        assertEquals("162.159.193.1:2408", mem?.endpoint)
        assertEquals(DpiPreset.LIGHT, mem?.preset)
    }

    @Test
    fun findLowestPingRouteRestoresOriginalEndpointWhenAllMeasurementsFail() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        store.updateSettings { it.copy(speedBoostPreset = SpeedBoostPreset.GAMING) }
        val backend = FakeBackend(
            workingEndpoints = setOf(
                "162.159.192.1:2408",
                "162.159.193.1:2408",
                "162.159.195.1:2408",
                "188.114.96.1:2408",
            ),
            yieldOnSuspend = true,
        )
        val api = FakeWarpApi(
            rttProvider = { throw IOException("Transient measurement failure") },
        )
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = api,
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )

        manager.connect()
        advanceUntilIdle()
        assertEquals("162.159.192.1:2408", (manager.state.value.status as TunnelStatus.Connected).activeEndpoint)

        manager.findLowestPingRoute()
        advanceUntilIdle()

        val connected = manager.state.value.status as? TunnelStatus.Connected
        assertNotNull(connected)
        assertEquals("162.159.192.1:2408", connected?.activeEndpoint)
        assertEquals("162.159.192.1:2408", backend.currentEndpoint)
        assertNull(manager.state.value.pingOptimization)
        assertEquals(0, backend.setDownCalls)
    }

    @Test
    fun restoreRouteReturnsToPreviousRouteWithoutDroppingTunnel() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(
            workingEndpoints = setOf("162.159.192.1:2408", "162.159.193.1:2408"),
            yieldOnSuspend = true,
        )
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = FakeWarpApi(),
            logStore = ConnectionLogStore(),
            networkKeyProvider = { "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
        )
        assertNull(manager.restoreRoute("162.159.193.1:2408", DpiPreset.LIGHT))
        manager.connect()
        advanceUntilIdle()

        manager.restoreRoute("162.159.193.1:2408", DpiPreset.LIGHT)
        advanceUntilIdle()

        val connected = manager.state.value.status as TunnelStatus.Connected
        assertEquals("162.159.193.1:2408", connected.activeEndpoint)
        assertEquals(DpiPreset.LIGHT, connected.activePreset)
        assertEquals("162.159.193.1:2408", backend.currentEndpoint)
        assertEquals("162.159.193.1:2408", store.getNetworkMemory()["wifi:home"]?.endpoint)
        assertEquals(0, backend.setDownCalls)
    }

    @Test
    fun networkThatChangedWhileConnectingIsRecordedSoTheWayBackRecovers() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPerdeStore()
        val backend = FakeBackend(yieldOnSuspend = true)
        val manager = TunnelManager(
            store = store,
            backend = backend,
            warpApi = FakeWarpApi(),
            logStore = ConnectionLogStore(),
            // Wi-Fi drops while the tunnel is coming up, so the handshake completes over mobile data.
            networkKeyProvider = { if (backend.up) "cell:28601" else "wifi:home" },
            scope = this,
            ioDispatcher = dispatcher,
            watchdogTimeoutMs = 100L,
            watchdogPollMs = 20L,
            networkSwitchDebounceMs = 50L,
            networkStallCheckMs = 50L,
        )
        manager.connect()
        advanceUntilIdle()
        assertEquals("cell:28601", (manager.state.value.status as TunnelStatus.Connected).networkKey)
        assertEquals(setOf("cell:28601"), store.getNetworkMemory().keys)

        // Wi-Fi returns and the old session gets no replies on it.
        backend.fakeHandshakeEpochMs = 1L
        val before = backend.startedEndpoints.size
        manager.onUnderlyingNetworkChanged("wifi:home")
        advanceUntilIdle()
        assertTrue("The tunnel must be renewed on the new network", backend.startedEndpoints.size > before)
    }
}
