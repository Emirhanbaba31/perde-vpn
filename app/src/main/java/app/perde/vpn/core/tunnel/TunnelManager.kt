package app.perde.vpn.core.tunnel

import app.perde.vpn.core.data.ConnectionLogStore
import app.perde.vpn.core.data.PerdeStore
import app.perde.vpn.core.warp.WarpApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.amnezia.awg.crypto.KeyPair

class TunnelManager(
    private val store: PerdeStore,
    private val backend: TunnelBackend,
    private val warpApi: WarpApi,
    private val logStore: ConnectionLogStore,
    private val networkKeyProvider: () -> String,
    private val observeNetworkChanges: ((onChanged: (String) -> Unit) -> AutoCloseable)? = null,
    private val onNotificationStateChanged: ((TunnelUiState) -> Unit)? = null,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val watchdogTimeoutMs: Long? = null,
    private val watchdogPollMs: Long? = null,
    private val networkSwitchDebounceMs: Long? = null,
    private val networkStallCheckMs: Long? = null,
    private val selfPackageName: String = "app.perde.vpn",
) : RotaKontrol {
    private val opMutex = Mutex()
    private val pcIdentityMutex = Mutex()
    private val opJobLock = Any()
    private val networkChangeLock = Any()
    @Volatile
    private var currentOpJob: Job? = null
    @Volatile
    private var restoreOnOptimizeCancel: Boolean = false
    private var networkChangeJob: Job? = null
    private var pendingNetworkKey: String? = null
    private var networkObserverHandle: AutoCloseable? = null

    @Volatile
    private var lastSampledRx: Long = 0L
    @Volatile
    private var lastSampledTx: Long = 0L
    @Volatile
    private var lastSampleTimeMs: Long = 0L

    private val _state = MutableStateFlow(TunnelUiState())
    override val state: StateFlow<TunnelUiState> = _state.asStateFlow()

    init {
        backend.setAlwaysOnCallback {
            val current = _state.value.status
            if (current is TunnelStatus.Connected || current is TunnelStatus.Connecting) {
                return@setAlwaysOnCallback
            }
            logStore.log("ALWAYS_ON", "Sistem Always-On VPN tetiklendi; son profil başlatılıyor.")
            connect()
        }
        backend.setStateChangeCallback { name, isUp ->
            if (name == TUNNEL_NAME && !isUp) {
                handleExternalTunnelDown()
            }
        }
    }

    private fun enqueueOp(block: suspend () -> Unit): Job =
        synchronized(opJobLock) {
            val previous = currentOpJob
            previous?.cancel()
            scope.launch(ioDispatcher) {
                previous?.join()
                opMutex.withLock {
                    block()
                }
            }.also { currentOpJob = it }
        }

    private fun handleExternalTunnelDown() {
        scope.launch(ioDispatcher) {
            opMutex.withLock {
                val current = _state.value
                if (current.status !is TunnelStatus.Connected) return@withLock
                if (backend.isUp(TUNNEL_NAME)) return@withLock
                stopNetworkObserver()
                lastSampledRx = 0L
                lastSampledTx = 0L
                lastSampleTimeMs = 0L
                logStore.log("VPN", "VPN bağlantısı sistem veya başka bir uygulama tarafından kapatıldı.")
                setError(
                    message = "VPN bağlantısı sistem veya başka bir VPN uygulaması tarafından kapatıldı.",
                    isWarp = current.isBuiltinWarp,
                    profileName = current.activeProfileName,
                )
            }
        }
    }

    fun toggle() {
        when (_state.value.status) {
            is TunnelStatus.Connected, is TunnelStatus.Connecting -> disconnect()
            is TunnelStatus.Disconnected, is TunnelStatus.Error -> connect()
        }
    }

    fun cancelConnecting() {
        disconnect()
    }

    fun connect(forcedNetworkKey: String? = null) {
        restoreOnOptimizeCancel = false
        enqueueOp {
            connectInternal(forcedNetworkKey = forcedNetworkKey)
        }
    }

    fun disconnect() {
        restoreOnOptimizeCancel = false
        synchronized(networkChangeLock) {
            pendingNetworkKey = null
            networkChangeJob?.cancel()
            networkChangeJob = null
        }
        enqueueOp {
            stopNetworkObserver()
            runCatching { backend.setDown(TUNNEL_NAME) }
                .onFailure { logStore.log("VPN", "Kapatma uyarısı: ${it.message}") }
            lastSampledRx = 0L
            lastSampledTx = 0L
            lastSampleTimeMs = 0L
            val settings = runCatching { store.getSettings() }.getOrDefault(AppSettings())
            val profiles = runCatching { store.getCustomProfiles() }.getOrDefault(emptyList())
            val profileName = resolveActiveProfileName(settings.activeProfileId, profiles)
            val isWarp = settings.activeProfileId == BUILTIN_WARP_ID
            updateState {
                TunnelUiState(
                    status = TunnelStatus.Disconnected,
                    isBuiltinWarp = isWarp,
                    activeProfileName = profileName,
                )
            }
            logStore.log("VPN", "Bağlantı kesildi.")
        }
    }

    fun refreshVerification() {
        scope.launch(ioDispatcher) {
            if (_state.value.status !is TunnelStatus.Connected) return@launch
            runVerificationInternal()
        }
    }

    fun measureLiveRtt() {
        scope.launch(ioDispatcher) {
            val snapshot = _state.value
            if (snapshot.status !is TunnelStatus.Connected || snapshot.pingOptimization != null) return@launch
            runRttMeasurementInternal(samples = 5)
        }
    }

    override fun cancelPingOptimization() {
        if (_state.value.pingOptimization == null) return
        restoreOnOptimizeCancel = true
        synchronized(opJobLock) {
            currentOpJob?.cancel()
        }
    }

    override fun findLowestPingRoute(): Job? {
        val snapshot = _state.value
        val connected = snapshot.status as? TunnelStatus.Connected ?: return null
        if (!snapshot.isBuiltinWarp) return null
        if (snapshot.pingOptimization != null) return null

        restoreOnOptimizeCancel = false
        return enqueueOp {
            findLowestPingRouteInternal(connected)
        }
    }

    /** İyileştirme kazandırmadıysa ya da geri alındıysa önceki yola döner. */
    override fun restoreRoute(endpoint: String, preset: DpiPreset): Job? {
        val snapshot = _state.value
        if (snapshot.status !is TunnelStatus.Connected || !snapshot.isBuiltinWarp) return null
        restoreOnOptimizeCancel = false
        return enqueueOp { restoreRouteInternal(endpoint, preset) }
    }

    suspend fun sampleLiveStats(): TunnelStats? {
        if (_state.value.status !is TunnelStatus.Connected) return null
        val sampled = withContext(ioDispatcher) {
            val stats = backend.getStats(TUNNEL_NAME) ?: return@withContext null
            Triple(stats, backend.isAlwaysOnActive(), backend.isLockdownActive())
        } ?: return null
        val (stats, alwaysOn, lockdown) = sampled
        val now = System.currentTimeMillis()
        val elapsedMs = (now - lastSampleTimeMs).coerceAtLeast(1L)
        val rxPerSec = if (lastSampleTimeMs > 0 && stats.rxBytes >= lastSampledRx) {
            ((stats.rxBytes - lastSampledRx) * 1000L) / elapsedMs
        } else {
            0L
        }
        val txPerSec = if (lastSampleTimeMs > 0 && stats.txBytes >= lastSampledTx) {
            ((stats.txBytes - lastSampledTx) * 1000L) / elapsedMs
        } else {
            0L
        }
        lastSampledRx = stats.rxBytes
        lastSampledTx = stats.txBytes
        lastSampleTimeMs = now

        _state.update {
            it.copy(
                stats = stats,
                rxBytesPerSec = rxPerSec,
                txBytesPerSec = txPerSec,
                isAlwaysOn = alwaysOn,
                isLockdown = lockdown,
            )
        }
        return stats
    }

    fun onUnderlyingNetworkChanged(newNetworkKey: String) {
        val current = _state.value
        val connected = current.status as? TunnelStatus.Connected ?: return
        if (!current.isBuiltinWarp) return

        synchronized(networkChangeLock) {
            if (newNetworkKey == connected.networkKey) {
                pendingNetworkKey = null
                networkChangeJob?.cancel()
                networkChangeJob = null
                return
            }
            // Do not cancel or reset an in-flight debounce/stall check when the same underlying
            // network fires repeated capability callbacks (e.g., RSSI signal changes).
            if (newNetworkKey == pendingNetworkKey && networkChangeJob?.isActive == true) {
                return
            }
            pendingNetworkKey = newNetworkKey
            networkChangeJob?.cancel()
            networkChangeJob = scope.launch(ioDispatcher) {
                try {
                    val initialTuning = runCatching { store.getSettings().effectiveTuning() }
                        .getOrDefault(AppSettings().effectiveTuning())
                    val effectiveDebounceMs = networkSwitchDebounceMs ?: initialTuning.networkSwitchDebounceMs
                    delay(effectiveDebounceMs)
                    val latest = _state.value
                    val latestConnected = latest.status as? TunnelStatus.Connected ?: return@launch
                    if (!latest.isBuiltinWarp) return@launch
                    if (newNetworkKey == latestConnected.networkKey) return@launch

                    logStore.log("NET", "Alt ağ değişti: ${latestConnected.networkKey} -> $newNetworkKey")
                    val settings = store.getSettings()
                    val tuning = settings.effectiveTuning()
                    val remembered = store.getNetworkMemory()[newNetworkKey]
                    val effectiveRememberedPreset = remembered?.preset?.cappedAt(tuning.maxDpiPreset)
                    if (remembered != null &&
                        (remembered.endpoint != latestConnected.activeEndpoint || effectiveRememberedPreset != latestConnected.activePreset)
                    ) {
                        logStore.log("NET", "Yeni ağ için kayıtlı yol uygulanıyor: ${remembered.endpoint} ($effectiveRememberedPreset)")
                        // Enqueue recovery via connect() instead of calling connectInternal() on networkChangeJob,
                        // otherwise stopNetworkObserver() cancels the running coroutine itself.
                        connect(forcedNetworkKey = newNetworkKey)
                        return@launch
                    }

                    // No distinct remembered route — check if handshake refreshed or RX traffic progressed.
                    val switchStartMs = System.currentTimeMillis()
                    val baselineStats = backend.getStats(TUNNEL_NAME)
                    val baselineRx = baselineStats?.rxBytes ?: 0L
                    val baselineTx = baselineStats?.txBytes ?: 0L
                    val effectiveStallCheckMs = networkStallCheckMs ?: tuning.networkStallCheckMs
                    delay(effectiveStallCheckMs)
                    val afterStats = backend.getStats(TUNNEL_NAME)
                    val progressed = afterStats != null && (
                        afterStats.rxBytes > baselineRx ||
                            afterStats.latestHandshakeEpochMs >= switchStartMs
                        )
                    val keepaliveDisabledAndIdle = tuning.keepaliveSec == 0 &&
                        (afterStats == null || afterStats.txBytes <= baselineTx)
                    if (keepaliveDisabledAndIdle && !progressed) {
                        logStore.log("NET", "Keepalive kapalı ve tünel boşta; gereksiz yeniden bağlanma atlandı.")
                        return@launch
                    }
                    if (!progressed && _state.value.status is TunnelStatus.Connected) {
                        logStore.log("NET", "Ağ geçişi sonrası trafik durakladı; otomatik kurtarma başlatılıyor.")
                        connect(forcedNetworkKey = newNetworkKey)
                    }
                } finally {
                    synchronized(networkChangeLock) {
                        if (pendingNetworkKey == newNetworkKey) {
                            pendingNetworkKey = null
                        }
                    }
                }
            }
        }
    }

    suspend fun refreshWarpIdentity(): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            logStore.log("WARP", "Yeni WARP kimliği oluşturuluyor...")
            val previousIdentity = store.getWarpIdentity()
            val kp = KeyPair()
            // Register BEFORE deleting/replacing old identity so Lockdown Mode never locks user out.
            val newIdentity = warpApi.register(
                publicKey = kp.publicKey.toBase64(),
                privateKey = kp.privateKey.toBase64(),
            )
            store.saveWarpIdentity(newIdentity)
            logStore.log("WARP", "Yeni WARP kimliği güvenle kaydedildi.")

            // Re-check connected state INSIDE opMutex so a concurrent disconnect() is never undone.
            var reconnectFailed = false
            opMutex.withLock {
                if (_state.value.status is TunnelStatus.Connected && _state.value.isBuiltinWarp) {
                    connectInternal()
                    if (_state.value.status !is TunnelStatus.Connected) {
                        reconnectFailed = true
                        if (previousIdentity != null) {
                            logStore.log("WARP", "Yeni kimlik bağlanamadı; eski kimliğe geri dönülüyor.")
                            store.saveWarpIdentity(previousIdentity)
                            connectInternal()
                        }
                    }
                }
            }
            if (reconnectFailed) {
                throw IllegalStateException("Yeni WARP kimliği ile bağlantı kurulamadı; eski kimlik geri yüklendi.")
            }
            if (previousIdentity != null) {
                runCatching { warpApi.deleteRegistration(previousIdentity) }
            }
        }.onFailure { err ->
            logStore.log("WARP", "Kimlik yenileme başarısız (eski kimlik korundu): ${err.message}")
        }
    }

    suspend fun getOrCreatePcWarpIdentity(): Result<WarpIdentity> = withContext(ioDispatcher) {
        pcIdentityMutex.withLock {
            runCatching {
                store.getPcWarpIdentity()?.let { return@runCatching it }
                logStore.log("PC_BUNDLE", "PC için ayrı anonim Cloudflare WARP kimliği oluşturuluyor...")
                val kp = KeyPair()
                val fresh = warpApi.register(
                    publicKey = kp.publicKey.toBase64(),
                    privateKey = kp.privateKey.toBase64(),
                )
                store.savePcWarpIdentity(fresh)
                logStore.log("PC_BUNDLE", "PC WARP kimliği telefon kimliğinden ayrı olarak kaydedildi.")
                fresh
            }.onFailure { err ->
                logStore.log("PC_BUNDLE", "PC WARP kimliği oluşturulamadı: ${err.message}")
            }
        }
    }

    suspend fun refreshPcWarpIdentity(): Result<WarpIdentity> = withContext(ioDispatcher) {
        pcIdentityMutex.withLock {
            runCatching {
                logStore.log("PC_BUNDLE", "PC için yeni WARP kimliği oluşturuluyor...")
                val kp = KeyPair()
                // Register BEFORE replacing old PC identity so failure never loses the existing PC key.
                val fresh = warpApi.register(
                    publicKey = kp.publicKey.toBase64(),
                    privateKey = kp.privateKey.toBase64(),
                )
                store.savePcWarpIdentity(fresh)
                logStore.log("PC_BUNDLE", "Yeni PC WARP kimliği güvenle kaydedildi (telefon kimliği değişmedi).")
                fresh
            }.onFailure { err ->
                logStore.log("PC_BUNDLE", "PC kimliği yenilenemedi (eski PC kimliği korundu): ${err.message}")
            }
        }
    }

    suspend fun applyWarpPlusLicense(licenseKey: String): Result<Unit> = withContext(ioDispatcher) {
        opMutex.withLock {
            runCatching {
                var identity = store.getWarpIdentity()
                if (identity == null) {
                    val kp = KeyPair()
                    identity = warpApi.register(kp.publicKey.toBase64(), kp.privateKey.toBase64())
                    store.saveWarpIdentity(identity)
                }
                val upgraded = warpApi.applyLicense(identity, licenseKey)
                store.saveWarpIdentity(upgraded)
                logStore.log("WARP", "WARP+ lisans anahtarı uygulandı.")
                if (_state.value.status is TunnelStatus.Connected && _state.value.isBuiltinWarp) {
                    connectInternal()
                }
            }.onFailure { err ->
                logStore.log("WARP", "WARP+ lisans hatası: ${err.message}")
            }
        }
    }

    private suspend fun connectInternal(forcedNetworkKey: String? = null) {
        val settings = store.getSettings()
        val profiles = store.getCustomProfiles()
        val isWarp = settings.activeProfileId == BUILTIN_WARP_ID
        val profileName = resolveActiveProfileName(settings.activeProfileId, profiles)
        val networkKey = forcedNetworkKey ?: networkKeyProvider()

        stopNetworkObserver()
        lastSampledRx = 0L
        lastSampledTx = 0L
        lastSampleTimeMs = 0L

        if (!isWarp) {
            val custom = profiles.firstOrNull { it.id == settings.activeProfileId }
            if (custom == null) {
                setError("Seçili özel profil bulunamadı.", isWarp = false, profileName = profileName)
                return
            }
            connectCustomProfile(custom, settings, networkKey)
            return
        }

        connectBuiltinWarp(settings, networkKey)
    }

    private suspend fun connectBuiltinWarp(settings: AppSettings, startNetworkKey: String) {
        val keyAtStart = networkKeyProvider()
        updateState {
            TunnelUiState(
                status = TunnelStatus.Connecting("WARP kimliği hazırlanıyor..."),
                isBuiltinWarp = true,
                activeProfileName = "Otomatik WARP",
            )
        }

        val identity = try {
            store.getWarpIdentity() ?: run {
                logStore.log("WARP", "İlk açılış anonim Cloudflare WARP kaydı yapılıyor...")
                val kp = KeyPair()
                val registered = warpApi.register(kp.publicKey.toBase64(), kp.privateKey.toBase64())
                store.saveWarpIdentity(registered)
                logStore.log("WARP", "WARP kaydı başarıyla tamamlandı.")
                registered
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logStore.log("WARP", "Kayıt hatası: ${e.message}")
            setError(
                message = "Cloudflare WARP kaydı yapılamadı. Operatör erişimi kısıtlıyor veya Android Kilitli Mod açık olabilir. İstersen hazır bir .conf profili içe aktarabilirsin.",
                isWarp = true,
                profileName = "Otomatik WARP",
                suggestImport = true,
            )
            return
        }

        val connectStartMs = System.currentTimeMillis()
        val tuning = settings.effectiveTuning()
        val effectiveWatchdogTimeoutMs = watchdogTimeoutMs ?: tuning.watchdogTimeoutMs
        val effectiveWatchdogPollMs = watchdogPollMs ?: tuning.watchdogPollMs

        val remembered = store.getNetworkMemory()[startNetworkKey]
        val candidates = FallbackPlanner.planAttempts(
            preferredPreset = tuning.effectivePreferredDpi,
            remembered = remembered,
            maxAttempts = 6,
            maxDpiPreset = tuning.maxDpiPreset,
        )

        var lastException: Exception? = null
        var connectedProbeDeferred: kotlinx.coroutines.Deferred<TraceResult?>? = null
        var connectedSuccess = false
        for ((index, candidate) in candidates.withIndex()) {
            val attemptNum = index + 1
            val progressMsg = if (attemptNum == 1) {
                "Güvenli tünel kuruluyor..."
            } else {
                "En hızlı yol aranıyor ($attemptNum/${candidates.size})..."
            }
            updateState {
                it.copy(
                    status = TunnelStatus.Connecting(progressMsg, attemptNum, candidates.size),
                    isBuiltinWarp = true,
                    activeProfileName = "Otomatik WARP",
                )
            }
            logStore.log(
                "TUNNEL",
                "Deneme $attemptNum/${candidates.size}: ${candidate.endpoint} (DPI: ${candidate.preset}, Tasarruf: ${settings.dataSaverPreset}, Hız: ${settings.speedBoostPreset})",
            )

            try {
                val confText = PerdeConfigCodec.buildWarpRuntimeConf(
                    identity = identity,
                    endpoint = candidate.endpoint,
                    dpiPreset = candidate.preset,
                    settings = settings,
                )
                val config = PerdeConfigCodec.parseToAwgConfig(
                    confText = confText,
                    excludedPackages = settings.excludedPackages,
                    selfPackageName = selfPackageName,
                    appSplitMode = settings.appSplitMode,
                    includedPackages = settings.includedPackages,
                    onOverrideNote = { note -> logStore.log("SPLIT", note) },
                )
                val attemptStartMs = System.currentTimeMillis()
                backend.setUp(
                    name = TUNNEL_NAME,
                    config = config,
                    isMetered = tuning.forceMetered,
                )

                // Without PersistentKeepalive, WireGuard will not send a handshake on bring-up
                // until outbound traffic enters the tunnel; run an in-tunnel trace probe so the
                // watchdog does not falsely time out on an idle device, and reuse its result on
                // success to avoid a second TLS handshake.
                val probeDeferred = if (tuning.keepaliveSec == 0) {
                    scope.async(ioDispatcher) {
                        runCatching { warpApi.fetchTrace() }.getOrNull()
                    }
                } else {
                    null
                }
                val handshakeReady = try {
                    waitForTunnelHandshakeOrRx(
                        attemptStartMs = attemptStartMs,
                        timeoutMs = effectiveWatchdogTimeoutMs,
                        pollMs = effectiveWatchdogPollMs,
                    )
                } catch (e: CancellationException) {
                    probeDeferred?.cancel()
                    throw e
                }
                if (!handshakeReady) {
                    probeDeferred?.cancel()
                }

                if (handshakeReady) {
                    val nowMs = System.currentTimeMillis()
                    // Wi-Fi may drop while connecting. Recording the network the handshake really used keeps the
                    // switch back from being ignored as "same network", which left the tunnel silent for ~40 s.
                    val networkKey = networkKeyProvider().takeIf { it != keyAtStart && it != "other" } ?: startNetworkKey
                    val connectDurationMs = (nowMs - connectStartMs).coerceAtLeast(0L)
                    val handshakeDurationMs = (nowMs - attemptStartMs).coerceAtLeast(0L)
                    store.saveWorkingEndpoint(
                        networkKey = networkKey,
                        record = WorkingEndpointRecord(
                            endpoint = candidate.endpoint,
                            preset = candidate.preset,
                            lastSuccessEpochMs = nowMs,
                        ),
                    )
                    logStore.log(
                        "TUNNEL",
                        "Bağlantı kuruldu: ${candidate.endpoint} (${candidate.preset}) [$networkKey] • toplam=${connectDurationMs}ms, el sıkışma=${handshakeDurationMs}ms, hız=${settings.speedBoostPreset}",
                    )
                    val initialStats = backend.getStats(TUNNEL_NAME) ?: TunnelStats()
                    lastSampledRx = initialStats.rxBytes
                    lastSampledTx = initialStats.txBytes
                    lastSampleTimeMs = nowMs
                    updateState {
                        TunnelUiState(
                            status = TunnelStatus.Connected(
                                connectedAtEpochMs = nowMs,
                                activeEndpoint = candidate.endpoint,
                                activePreset = candidate.preset,
                                networkKey = networkKey,
                                connectDurationMs = connectDurationMs,
                                activeSpeedBoost = settings.speedBoostPreset,
                            ),
                            isBuiltinWarp = true,
                            activeProfileName = "Otomatik WARP",
                            traceLoading = true,
                            stats = initialStats,
                            isAlwaysOn = backend.isAlwaysOnActive(),
                            isLockdown = backend.isLockdownActive(),
                        )
                    }
                    startNetworkObserver()
                    connectedProbeDeferred = probeDeferred
                    connectedSuccess = true
                    break
                }
                logStore.log("TUNNEL", "Deneme $attemptNum yanıt vermedi; sonraki yola geçiliyor.")
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    runCatching { backend.setDown(TUNNEL_NAME) }
                }
                throw e
            } catch (e: Exception) {
                lastException = e
                logStore.log("TUNNEL", "Deneme $attemptNum hata verdi: ${e.message}")
            }
        }

        if (connectedSuccess) {
            // Post-connect verification runs outside the try/catch(CancellationException)->setDown block
            // so cancelling a pending trace during an UP->UP config swap never tears down the tunnel.
            val reusedTrace = if (connectedProbeDeferred != null) {
                try {
                    withTimeoutOrNull(2_000L) { connectedProbeDeferred.await() }
                } finally {
                    connectedProbeDeferred.cancel()
                }
            } else {
                null
            }
            if (reusedTrace != null) {
                logStore.log(
                    "VERIFY",
                    "Doğrulandı: WARP=${reusedTrace.warpState}, PoP=${reusedTrace.colo}, Loc=${reusedTrace.loc}",
                )
                _state.update { it.copy(trace = reusedTrace, traceLoading = false) }
            } else {
                runVerificationInternal()
            }
            if (settings.speedBoostPreset == SpeedBoostPreset.GAMING) {
                measureLiveRtt()
            }
            return
        }

        withContext(NonCancellable) {
            runCatching { backend.setDown(TUNNEL_NAME) }
        }
        val reason = lastException?.message?.let { " ($it)" }.orEmpty()
        val failureHint = if (tuning.maxDpiPreset < DpiPreset.AGGRESSIVE) {
            "Ağında sıkı DPI olabilir; Veri Tasarrufu seviyesini düşürmeyi veya özel bir .conf profilini deneyebilirsin."
        } else {
            "Ağında sıkı DPI olabilir; Agresif DPI modunu veya özel bir .conf profilini deneyebilirsin."
        }
        setError(
            message = "Hiçbir WARP yolu yanıt vermedi$reason. $failureHint",
            isWarp = true,
            profileName = "Otomatik WARP",
            suggestImport = true,
        )
    }

    private suspend fun connectCustomProfile(
        profile: CustomProfile,
        settings: AppSettings,
        networkKey: String,
    ) {
        val connectStartMs = System.currentTimeMillis()
        val tuning = settings.effectiveTuning()
        val effectiveWatchdogTimeoutMs = watchdogTimeoutMs ?: tuning.watchdogTimeoutMs
        val effectiveWatchdogPollMs = watchdogPollMs ?: tuning.watchdogPollMs
        updateState {
            TunnelUiState(
                status = TunnelStatus.Connecting("${profile.name} bağlanıyor..."),
                isBuiltinWarp = false,
                activeProfileName = profile.name,
            )
        }
        try {
            val isFullTunnel = PerdeConfigCodec.isCustomConfFullTunnel(profile.rawConf)
            val runtimeConf = PerdeConfigCodec.buildCustomRuntimeConf(profile, settings)
            val config = PerdeConfigCodec.parseToAwgConfig(
                confText = runtimeConf,
                excludedPackages = settings.excludedPackages,
                selfPackageName = selfPackageName,
                appSplitMode = settings.appSplitMode,
                includedPackages = settings.includedPackages,
                onOverrideNote = { note -> logStore.log("SPLIT", note) },
            )
            val hasKeepalive = config.peers.any { it.persistentKeepalive.orElse(0) > 0 }
            val attemptStartMs = System.currentTimeMillis()
            backend.setUp(
                name = TUNNEL_NAME,
                config = config,
                isMetered = tuning.forceMetered,
            )

            // Verify peer responsiveness for keepalive or full-tunnel custom configs so dead
            // servers do not falsely show "Connected". Split-route configs without keepalive
            // handshake lazily on first private-subnet packet, so skip active probing for those.
            if (hasKeepalive || isFullTunnel) {
                val probeDeferred = if (!hasKeepalive && isFullTunnel) {
                    scope.async(ioDispatcher) {
                        runCatching { warpApi.fetchTrace() }.getOrNull()
                    }
                } else {
                    null
                }
                val handshakeReady = try {
                    waitForTunnelHandshakeOrRx(
                        attemptStartMs = attemptStartMs,
                        timeoutMs = effectiveWatchdogTimeoutMs,
                        pollMs = effectiveWatchdogPollMs,
                    )
                } catch (e: CancellationException) {
                    probeDeferred?.cancel()
                    throw e
                }
                probeDeferred?.cancel()
                if (!handshakeReady) {
                    withContext(NonCancellable) {
                        runCatching { backend.setDown(TUNNEL_NAME) }
                    }
                    logStore.log("TUNNEL", "Özel profil yanıt vermedi (el sıkışma alınamadı): ${profile.name}")
                    setError(
                        message = "Özel profil sunucusu yanıt vermedi (el sıkışma alınamadı). Endpoint, port veya anahtarları kontrol et.",
                        isWarp = false,
                        profileName = profile.name,
                    )
                    return
                }
            } else {
                logStore.log(
                    "TUNNEL",
                    "Özel split-route profil keepalive olmadan başlatıldı; ilk trafikte el sıkışma yapılacak.",
                )
            }

            val nowMs = System.currentTimeMillis()
            val connectDurationMs = (nowMs - connectStartMs).coerceAtLeast(0L)
            val endpoint = config.peers.firstOrNull()?.endpoint?.orElse(null)?.toString().orEmpty()
            logStore.log("TUNNEL", "Özel profil bağlandı: ${profile.name} ($endpoint) • ${connectDurationMs}ms")
            updateState {
                TunnelUiState(
                    status = TunnelStatus.Connected(
                        connectedAtEpochMs = nowMs,
                        activeEndpoint = endpoint.ifBlank { profile.name },
                        activePreset = null,
                        networkKey = networkKey,
                        connectDurationMs = connectDurationMs,
                        activeSpeedBoost = settings.speedBoostPreset,
                    ),
                    isBuiltinWarp = false,
                    activeProfileName = profile.name,
                    trace = null,
                    traceLoading = false,
                    stats = backend.getStats(TUNNEL_NAME) ?: TunnelStats(),
                    isAlwaysOn = backend.isAlwaysOnActive(),
                    isLockdown = backend.isLockdownActive(),
                )
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runCatching { backend.setDown(TUNNEL_NAME) }
            }
            throw e
        } catch (e: Exception) {
            logStore.log("TUNNEL", "Özel profil bağlantı hatası: ${e.message}")
            setError(
                message = "Özel profil başlatılamadı: ${e.message ?: "Bilinmeyen hata"}",
                isWarp = false,
                profileName = profile.name,
            )
        }
    }

    private suspend fun waitForTunnelHandshakeOrRx(
        attemptStartMs: Long,
        timeoutMs: Long,
        pollMs: Long,
    ): Boolean {
        val safePollMs = pollMs.coerceAtLeast(10L)
        var waited = 0L
        while (waited < timeoutMs) {
            val stats = backend.getStats(TUNNEL_NAME)
            if (stats != null && (stats.rxBytes > 0L || stats.latestHandshakeEpochMs >= attemptStartMs)) {
                return true
            }
            delay(safePollMs)
            waited += safePollMs
        }
        val finalStats = backend.getStats(TUNNEL_NAME)
        return finalStats != null && (finalStats.rxBytes > 0L || finalStats.latestHandshakeEpochMs >= attemptStartMs)
    }

    private suspend fun runVerificationInternal() {
        _state.update { it.copy(traceLoading = true) }
        val result = runCatching { warpApi.fetchTrace() }
        result.onSuccess { trace ->
            logStore.log("VERIFY", "Doğrulandı: WARP=${trace.warpState}, PoP=${trace.colo}, Loc=${trace.loc}")
            _state.update { it.copy(trace = trace, traceLoading = false) }
        }.onFailure { err ->
            logStore.log("VERIFY", "Doğrulama alınamadı: ${err.message}")
            _state.update { it.copy(traceLoading = false) }
        }
    }

    private suspend fun runRttMeasurementInternal(samples: Int = 5) {
        val currentConnected = _state.value.status as? TunnelStatus.Connected ?: return
        _state.update { it.copy(rttLoading = true) }
        try {
            val rtt = warpApi.measureRtt(samples = samples)
            if (_state.value.pingOptimization != null) {
                _state.update { it.copy(rttLoading = false) }
                return
            }
            val latestConnected = _state.value.status as? TunnelStatus.Connected
            if (latestConnected == null || latestConnected.activeEndpoint != currentConnected.activeEndpoint) {
                _state.update { it.copy(rttLoading = false) }
                return
            }
            val enriched = rtt.copy(endpoint = currentConnected.activeEndpoint)
            val coloLabel = enriched.colo.ifBlank { "CF" }
            logStore.log(
                "PING",
                "Cloudflare ($coloLabel) gecikmesi: ${enriched.medianMs} ms (±${enriched.jitterMs} ms, min=${enriched.minMs}, max=${enriched.maxMs}) [${enriched.endpoint}]",
            )
            _state.update { it.copy(rtt = enriched, rttLoading = false) }
        } catch (e: CancellationException) {
            _state.update { it.copy(rttLoading = false) }
            throw e
        } catch (err: Exception) {
            logStore.log("PING", "Gecikme ölçümü alınamadı: ${err.message}")
            _state.update { it.copy(rttLoading = false) }
        }
    }

    /** Çalışan tüneli `DOWN` olmadan başka bir WARP yoluna geçirir; yol yanıt verdiyse true. */
    private suspend fun applyRoute(
        identity: WarpIdentity,
        settings: AppSettings,
        endpoint: String,
        preset: DpiPreset,
    ): Boolean {
        val tuning = settings.effectiveTuning()
        val config = PerdeConfigCodec.parseToAwgConfig(
            confText = PerdeConfigCodec.buildWarpRuntimeConf(
                identity = identity,
                endpoint = endpoint,
                dpiPreset = preset,
                settings = settings,
            ),
            excludedPackages = settings.excludedPackages,
            selfPackageName = selfPackageName,
            appSplitMode = settings.appSplitMode,
            includedPackages = settings.includedPackages,
        )
        val startMs = System.currentTimeMillis()
        backend.setUp(name = TUNNEL_NAME, config = config, isMetered = tuning.forceMetered)
        val probeDeferred = if (tuning.keepaliveSec == 0) {
            scope.async(ioDispatcher) { runCatching { warpApi.fetchTrace() }.getOrNull() }
        } else {
            null
        }
        return try {
            waitForTunnelHandshakeOrRx(
                attemptStartMs = startMs,
                timeoutMs = (watchdogTimeoutMs ?: tuning.watchdogTimeoutMs).coerceAtMost(2_500L),
                pollMs = watchdogPollMs ?: tuning.watchdogPollMs,
            )
        } finally {
            probeDeferred?.cancel()
        }
    }

    private suspend fun restoreRouteInternal(endpoint: String, preset: DpiPreset) {
        val connected = _state.value.status as? TunnelStatus.Connected ?: return
        if (connected.activeEndpoint == endpoint && connected.activePreset == preset) return
        val identity = store.getWarpIdentity() ?: return
        val ready = try {
            applyRoute(identity, store.getSettings(), endpoint, preset)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!ready) {
            logStore.log("PING_OPT", "Önceki yol yanıt vermedi; yeniden bağlanılıyor.")
            connectInternal(forcedNetworkKey = connected.networkKey)
            return
        }
        store.saveWorkingEndpoint(
            networkKey = connected.networkKey,
            record = WorkingEndpointRecord(endpoint, preset, System.currentTimeMillis()),
        )
        updateState { current ->
            val c = current.status as? TunnelStatus.Connected ?: return@updateState current
            current.copy(status = c.copy(activeEndpoint = endpoint, activePreset = preset), rtt = null)
        }
        logStore.log("PING_OPT", "Önceki yola dönüldü: $endpoint ($preset)")
    }

    private suspend fun findLowestPingRouteInternal(initialConnected: TunnelStatus.Connected) {
        val latestConnected = _state.value.status as? TunnelStatus.Connected ?: return
        if (!_state.value.isBuiltinWarp) return

        val settings = store.getSettings()
        val tuning = settings.effectiveTuning()
        val identity = store.getWarpIdentity() ?: return
        val originalEndpoint = latestConnected.activeEndpoint
        val originalPreset = latestConnected.activePreset ?: tuning.effectivePreferredDpi
        val networkKey = latestConnected.networkKey
        val candidates = FallbackPlanner.gamingProbeEndpoints(originalEndpoint)
        if (candidates.isEmpty()) return

        val preferredProbePreset = DpiPreset.LIGHT.cappedAt(tuning.maxDpiPreset)

        data class ProbeWinner(
            val endpoint: String,
            val preset: DpiPreset,
            val rtt: RttMeasurement,
        )

        var lastAppliedEndpoint = originalEndpoint
        var lastAppliedPreset = originalPreset
        val measured = mutableListOf<ProbeWinner>()
        val results = arrayOfNulls<Int>(candidates.size)

        suspend fun swapTo(endpoint: String, preset: DpiPreset): Boolean {
            // Record target BEFORE setUp so cancellation mid-setUp still knows to restore original route.
            lastAppliedEndpoint = endpoint
            lastAppliedPreset = preset
            return applyRoute(identity, settings, endpoint, preset)
        }

        suspend fun safeSwap(endpoint: String, preset: DpiPreset): Boolean {
            return try {
                swapTo(endpoint, preset)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }

        logStore.log(
            "PING_OPT",
            "En düşük pingli yol aranıyor (${candidates.size} Cloudflare aralığı, başlangıç DPI: $preferredProbePreset)...",
        )

        try {
            for ((idx, endpoint) in candidates.withIndex()) {
                _state.update {
                    it.copy(
                        pingOptimization = PingOptimizationProgress(
                            currentIndex = idx + 1,
                            totalCandidates = candidates.size,
                            testingEndpoint = endpoint,
                            results = results.toList(),
                        ),
                    )
                }

                // Prefer LIGHT DPI to eliminate rekey jitter spikes; fall back to originalPreset if ISP blocks LIGHT.
                var usedPreset = preferredProbePreset
                var ready = safeSwap(endpoint, usedPreset)
                if (!ready && originalPreset.ordinal > preferredProbePreset.ordinal) {
                    usedPreset = originalPreset.cappedAt(tuning.maxDpiPreset)
                    ready = safeSwap(endpoint, usedPreset)
                }
                if (!ready) {
                    logStore.log("PING_OPT", "Deneme ${idx + 1}/${candidates.size}: $endpoint yanıt vermedi.")
                    continue
                }

                val rtt = try {
                    warpApi.measureRtt(samples = 3)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (rtt != null) {
                    val enriched = rtt.copy(endpoint = endpoint)
                    measured += ProbeWinner(endpoint = endpoint, preset = usedPreset, rtt = enriched)
                    results[idx] = enriched.medianMs.toInt()
                    _state.update { s -> s.copy(pingOptimization = s.pingOptimization?.copy(results = results.toList())) }
                    logStore.log(
                        "PING_OPT",
                        "Deneme ${idx + 1}/${candidates.size}: $endpoint ($usedPreset) -> ${enriched.medianMs} ms (±${enriched.jitterMs} ms, ${enriched.colo.ifBlank { "CF" }})",
                    )
                }
            }

            val best = measured.minWithOrNull(compareBy<ProbeWinner>({ it.rtt.medianMs }, { it.rtt.jitterMs }))
            if (best == null) {
                val restored = if (lastAppliedEndpoint != originalEndpoint || lastAppliedPreset != originalPreset) {
                    safeSwap(originalEndpoint, originalPreset)
                } else {
                    true
                }
                _state.update { it.copy(pingOptimization = null) }
                if (!restored) {
                    logStore.log("PING_OPT", "Ölçüm başarısız ve önceki yol yanıt vermedi; yeniden bağlanılıyor.")
                    connectInternal(forcedNetworkKey = networkKey)
                } else {
                    logStore.log("PING_OPT", "Ölçüm tamamlanamadı; mevcut yol korundu ($originalEndpoint).")
                }
                return
            }

            val finalReady = if (lastAppliedEndpoint != best.endpoint || lastAppliedPreset != best.preset) {
                safeSwap(best.endpoint, best.preset)
            } else {
                true
            }
            if (!finalReady) {
                logStore.log("PING_OPT", "Seçilen yol (${best.endpoint}) son geçişte yanıt vermedi; önceki yola dönülüyor.")
                val restored = safeSwap(originalEndpoint, originalPreset)
                _state.update { it.copy(pingOptimization = null) }
                if (!restored) {
                    connectInternal(forcedNetworkKey = networkKey)
                }
                return
            }

            val nowMs = System.currentTimeMillis()
            store.saveWorkingEndpoint(
                networkKey = networkKey,
                record = WorkingEndpointRecord(
                    endpoint = best.endpoint,
                    preset = best.preset,
                    lastSuccessEpochMs = nowMs,
                ),
            )
            val coloLabel = best.rtt.colo.ifBlank { "CF" }
            logStore.log(
                "PING_OPT",
                "En düşük pingli yol seçildi: ${best.endpoint} (${best.preset}) • Cloudflare ($coloLabel): ${best.rtt.medianMs} ms (±${best.rtt.jitterMs} ms)",
            )
            updateState { current ->
                val curConn = current.status as? TunnelStatus.Connected ?: initialConnected
                current.copy(
                    status = curConn.copy(
                        activeEndpoint = best.endpoint,
                        activePreset = best.preset,
                    ),
                    rtt = best.rtt,
                    rttLoading = false,
                    pingOptimization = null,
                    trace = current.trace?.copy(colo = best.rtt.colo.ifBlank { current.trace.colo }),
                )
            }
            if (best.endpoint != originalEndpoint) {
                refreshVerification()
            }
        } catch (e: CancellationException) {
            if (restoreOnOptimizeCancel && (lastAppliedEndpoint != originalEndpoint || lastAppliedPreset != originalPreset)) {
                withContext(NonCancellable) {
                    runCatching { swapTo(originalEndpoint, originalPreset) }
                    logStore.log("PING_OPT", "Ping testi iptal edildi; önceki yol geri yüklendi ($originalEndpoint).")
                }
            }
            restoreOnOptimizeCancel = false
            _state.update { it.copy(pingOptimization = null) }
            throw e
        }
    }

    private fun startNetworkObserver() {
        stopNetworkObserver()
        networkObserverHandle = observeNetworkChanges?.invoke { newKey ->
            onUnderlyingNetworkChanged(newKey)
        }
    }

    private fun stopNetworkObserver() {
        synchronized(networkChangeLock) {
            pendingNetworkKey = null
            networkChangeJob?.cancel()
            networkChangeJob = null
        }
        runCatching { networkObserverHandle?.close() }
        networkObserverHandle = null
    }

    private fun setError(
        message: String,
        isWarp: Boolean,
        profileName: String,
        suggestImport: Boolean = false,
    ) {
        updateState {
            TunnelUiState(
                status = TunnelStatus.Error(message, suggestImportFallback = suggestImport),
                isBuiltinWarp = isWarp,
                activeProfileName = profileName,
                isAlwaysOn = backend.isAlwaysOnActive(),
                isLockdown = backend.isLockdownActive(),
            )
        }
    }

    private fun updateState(transform: (TunnelUiState) -> TunnelUiState) {
        val next = _state.updateAndGet(transform)
        onNotificationStateChanged?.invoke(next)
    }

    private fun resolveActiveProfileName(activeId: String, profiles: List<CustomProfile>): String {
        if (activeId == BUILTIN_WARP_ID) return "Otomatik WARP"
        return profiles.firstOrNull { it.id == activeId }?.name ?: "Otomatik WARP"
    }

    companion object {
        const val TUNNEL_NAME = "perde0"
    }
}
