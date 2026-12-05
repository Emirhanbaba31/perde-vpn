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

    private class InMemoryPerdeStore : PerdeStore {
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

        override suspend fun getSettings(): AppSettings = settings.value
        override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
            settings.value = transform(settings.value)
        }

        override suspend fun getWarpIdentity(): WarpIdentity? = identity.value
        override suspend fun saveWarpIdentity(identity: WarpIdentity) {
            this.identity.value = identity
        }

        override suspend fun clearWarpIdentity() {
            identity.value = null
        }

        override suspend fun getPcWarpIdentity(): WarpIdentity? = pcIdentity.value
        override suspend fun savePcWarpIdentity(identity: WarpIdentity) {
            pcIdentity.value = identity
        }

        override suspend fun clearPcWarpIdentity() {
            pcIdentity.value = null
        }

        override suspend fun getCustomProfiles(): List<CustomProfile> = profiles.value
        override suspend fun upsertCustomProfile(profile: CustomProfile) {
            profiles.value = profiles.value.filterNot { it.id == profile.id } + profile
        }

        override suspend fun deleteCustomProfile(id: String) {
            profiles.value = profiles.value.filterNot { it.id == id }
        }

        override suspend fun getNetworkMemory(): Map<String, WorkingEndpointRecord> = memory.value
        override suspend fun saveWorkingEndpoint(networkKey: String, record: WorkingEndpointRecord) {
            memory.value = memory.value + (networkKey to record)
        }

        override suspend fun clearNetworkMemory() {
            memory.value = emptyMap()
        }
    }

    private class FakeBackend(
        private val workingEndpoints: Set<String> = setOf("162.159.192.1:2408"),
        private val requireOutboundTrafficForHandshake: Boolean = false,
    ) : TunnelBackend {
        val startedEndpoints = mutableListOf<String>()
        val meteredHistory = mutableListOf<Boolean>()
        var lastIsMetered: Boolean = false
        var setDownCalls = 0
        var alwaysOnCb: (() -> Unit)? = null
        var up = false
        var currentEndpoint: String = ""
        var fakeHandshakeEpochMs: Long? = null
        var fakeTxBytes: Long = 1024L
        var outboundTrafficTriggered: Boolean = false

        override suspend fun setUp(name: String, config: Config, isMetered: Boolean) {
            val ep = config.peers.first().endpoint.orElse(null)?.toString().orEmpty()
            currentEndpoint = ep
            lastIsMetered = isMetered
            meteredHistory += isMetered
            startedEndpoints += ep
            outboundTrafficTriggered = false
            up = true
        }

        override suspend fun setDown(name: String) {
            setDownCalls++
            up = false
        }

        override fun getStats(name: String): TunnelStats? {
            if (!up) return null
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

        override fun isAlwaysOnActive(): Boolean? = false
        override fun isLockdownActive(): Boolean? = false
    }

    private class FakeWarpApi(
        var failRegister: Boolean = false,
        var onFetchTrace: (() -> Unit)? = null,
    ) : WarpApi {
        var registerCalls = 0
        var traceCalls = 0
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

        override suspend fun fetchTrace(): TraceResult {
            traceCalls++
            onFetchTrace?.invoke()
            return TraceResult(ip = "104.28.201.4", warpState = WarpTraceState.ON, colo = "IST", loc = "TR")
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
}
