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
    private val watchdogTimeoutMs: Long = 4_500L,
    private val watchdogPollMs: Long = 300L,
    private val networkSwitchDebounceMs: Long = 1_500L,
    private val networkStallCheckMs: Long = 3_500L,
    private val selfPackageName: String = "app.perde.vpn",
) {
    private val opMutex = Mutex()
    private val pcIdentityMutex = Mutex()
    private val networkChangeLock = Any()
    private var activeConnectJob: Job? = null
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
    val state: StateFlow<TunnelUiState> = _state.asStateFlow()

    init {
        backend.setAlwaysOnCallback {
            val current = _state.value.status
            if (current is TunnelStatus.Connected || current is TunnelStatus.Connecting) {
                return@setAlwaysOnCallback
            }
            logStore.log("ALWAYS_ON", "Sistem Always-On VPN tetiklendi; son profil başlatılıyor.")
            connect()
        }
    }

    fun toggle() {
        when (_state.value.status) {
            is TunnelStatus.Connected, is TunnelStatus.Connecting -> disconnect()
            is TunnelStatus.Disconnected, is TunnelStatus.Error -> connect()
        }
    }

    fun cancelConnecting() {
        activeConnectJob?.cancel()
        disconnect()
    }

    fun connect() {
        activeConnectJob?.cancel()
        activeConnectJob = scope.launch(ioDispatcher) {
            opMutex.withLock {
                connectInternal()
            }
        }
    }

    fun disconnect() {
        activeConnectJob?.cancel()
        synchronized(networkChangeLock) {
            pendingNetworkKey = null
            networkChangeJob?.cancel()
            networkChangeJob = null
        }
        scope.launch(ioDispatcher) {
            opMutex.withLock {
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
    }

    fun refreshVerification() {
        scope.launch(ioDispatcher) {
            if (_state.value.status !is TunnelStatus.Connected) return@launch
            runVerificationInternal()
        }
    }

    fun sampleLiveStats(): TunnelStats? {
        if (_state.value.status !is TunnelStatus.Connected) return null
        val stats = backend.getStats(TUNNEL_NAME) ?: return null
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
                isAlwaysOn = backend.isAlwaysOnActive(),
                isLockdown = backend.isLockdownActive(),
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
                    delay(networkSwitchDebounceMs)
                    val latest = _state.value
                    val latestConnected = latest.status as? TunnelStatus.Connected ?: return@launch
                    if (!latest.isBuiltinWarp) return@launch
                    if (newNetworkKey == latestConnected.networkKey) return@launch

                    logStore.log("NET", "Alt ağ değişti: ${latestConnected.networkKey} -> $newNetworkKey")
                    val settings = store.getSettings()
                    val remembered = store.getNetworkMemory()[newNetworkKey]
                    val effectiveRememberedPreset = remembered?.preset?.cappedAt(settings.dataSaverPreset.maxDpiPreset)
                    if (remembered != null &&
                        (remembered.endpoint != latestConnected.activeEndpoint || effectiveRememberedPreset != latestConnected.activePreset)
                    ) {
                        logStore.log("NET", "Yeni ağ için kayıtlı yol uygulanıyor: ${remembered.endpoint} ($effectiveRememberedPreset)")
                        opMutex.withLock {
                            connectInternal(forcedNetworkKey = newNetworkKey)
                        }
                        return@launch
                    }

                    // No distinct remembered route — check if handshake refreshed or RX traffic progressed.
                    val switchStartMs = System.currentTimeMillis()
                    val baselineStats = backend.getStats(TUNNEL_NAME)
                    val baselineRx = baselineStats?.rxBytes ?: 0L
                    val baselineTx = baselineStats?.txBytes ?: 0L
                    delay(networkStallCheckMs)
                    val afterStats = backend.getStats(TUNNEL_NAME)
                    val progressed = afterStats != null && (
                        afterStats.rxBytes > baselineRx ||
                            afterStats.latestHandshakeEpochMs >= switchStartMs
                        )
                    val keepaliveDisabledAndIdle = settings.dataSaverPreset.keepaliveSec == 0 &&
                        (afterStats == null || afterStats.txBytes <= baselineTx)
                    if (keepaliveDisabledAndIdle && !progressed) {
                        logStore.log("NET", "Keepalive kapalı ve tünel boşta; gereksiz yeniden bağlanma atlandı.")
                        return@launch
                    }
                    if (!progressed && _state.value.status is TunnelStatus.Connected) {
                        logStore.log("NET", "Ağ geçişi sonrası trafik durakladı; otomatik kurtarma başlatılıyor.")
                        opMutex.withLock {
                            connectInternal(forcedNetworkKey = newNetworkKey)
                        }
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
            val kp = KeyPair()
            // Register BEFORE deleting/replacing old identity so Lockdown Mode never locks user out.
            val newIdentity = warpApi.register(
                publicKey = kp.publicKey.toBase64(),
                privateKey = kp.privateKey.toBase64(),
            )
            store.saveWarpIdentity(newIdentity)
            logStore.log("WARP", "Yeni WARP kimliği güvenle kaydedildi.")

            // Re-check connected state INSIDE opMutex so a concurrent disconnect() is never undone.
            opMutex.withLock {
                if (_state.value.status is TunnelStatus.Connected && _state.value.isBuiltinWarp) {
                    connectInternal()
                }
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

    private suspend fun connectBuiltinWarp(settings: AppSettings, networkKey: String) {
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

        val remembered = store.getNetworkMemory()[networkKey]
        val candidates = FallbackPlanner.planAttempts(
            preferredPreset = settings.dpiPreset,
            remembered = remembered,
            maxAttempts = 6,
            maxDpiPreset = settings.dataSaverPreset.maxDpiPreset,
        )

        var lastException: Exception? = null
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
                "Deneme $attemptNum/${candidates.size}: ${candidate.endpoint} (DPI: ${candidate.preset}, Tasarruf: ${settings.dataSaverPreset})",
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
                )
                val attemptStartMs = System.currentTimeMillis()
                backend.setUp(
                    name = TUNNEL_NAME,
                    config = config,
                    isMetered = settings.dataSaverPreset.forceMetered,
                )

                // Without PersistentKeepalive, WireGuard will not send a handshake on bring-up
                // until outbound traffic enters the tunnel; run an in-tunnel trace probe so the
                // watchdog does not falsely time out on an idle device, and reuse its result on
                // success to avoid a second TLS handshake.
                val probeDeferred = if (settings.dataSaverPreset.keepaliveSec == 0) {
                    scope.async(ioDispatcher) {
                        runCatching { warpApi.fetchTrace() }.getOrNull()
                    }
                } else {
                    null
                }
                val handshakeReady = try {
                    waitForTunnelHandshakeOrRx(attemptStartMs)
                } catch (e: CancellationException) {
                    probeDeferred?.cancel()
                    throw e
                }
                if (!handshakeReady) {
                    probeDeferred?.cancel()
                }

                if (handshakeReady) {
                    store.saveWorkingEndpoint(
                        networkKey = networkKey,
                        record = WorkingEndpointRecord(
                            endpoint = candidate.endpoint,
                            preset = candidate.preset,
                            lastSuccessEpochMs = System.currentTimeMillis(),
                        ),
                    )
                    logStore.log("TUNNEL", "Bağlantı kuruldu: ${candidate.endpoint} (${candidate.preset}) [$networkKey]")
                    val initialStats = backend.getStats(TUNNEL_NAME) ?: TunnelStats()
                    lastSampledRx = initialStats.rxBytes
                    lastSampledTx = initialStats.txBytes
                    lastSampleTimeMs = System.currentTimeMillis()
                    updateState {
                        TunnelUiState(
                            status = TunnelStatus.Connected(
                                connectedAtEpochMs = System.currentTimeMillis(),
                                activeEndpoint = candidate.endpoint,
                                activePreset = candidate.preset,
                                networkKey = networkKey,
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
                    val reusedTrace = if (probeDeferred != null) {
                        try {
                            withTimeoutOrNull(2_000L) { probeDeferred.await() }
                        } finally {
                            probeDeferred.cancel()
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
                    return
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

        withContext(NonCancellable) {
            runCatching { backend.setDown(TUNNEL_NAME) }
        }
        val reason = lastException?.message?.let { " ($it)" }.orEmpty()
        val failureHint = if (settings.dataSaverPreset.maxDpiPreset < DpiPreset.AGGRESSIVE) {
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
            )
            val hasKeepalive = config.peers.any { it.persistentKeepalive.orElse(0) > 0 }
            val attemptStartMs = System.currentTimeMillis()
            backend.setUp(
                name = TUNNEL_NAME,
                config = config,
                isMetered = settings.dataSaverPreset.forceMetered,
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
                    waitForTunnelHandshakeOrRx(attemptStartMs)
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

            val endpoint = config.peers.firstOrNull()?.endpoint?.orElse(null)?.toString().orEmpty()
            logStore.log("TUNNEL", "Özel profil bağlandı: ${profile.name} ($endpoint)")
            updateState {
                TunnelUiState(
                    status = TunnelStatus.Connected(
                        connectedAtEpochMs = System.currentTimeMillis(),
                        activeEndpoint = endpoint.ifBlank { profile.name },
                        activePreset = null,
                        networkKey = networkKey,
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

    private suspend fun waitForTunnelHandshakeOrRx(attemptStartMs: Long): Boolean {
        var waited = 0L
        while (waited < watchdogTimeoutMs) {
            val stats = backend.getStats(TUNNEL_NAME)
            if (stats != null && (stats.rxBytes > 0L || stats.latestHandshakeEpochMs >= attemptStartMs)) {
                return true
            }
            delay(watchdogPollMs)
            waited += watchdogPollMs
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
