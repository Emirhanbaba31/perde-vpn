package app.perde.vpn.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.perde.vpn.AppContainer
import app.perde.vpn.core.tunnel.AppSettings
import app.perde.vpn.core.tunnel.AppSplitMode
import app.perde.vpn.core.tunnel.BUILTIN_WARP_ID
import app.perde.vpn.core.tunnel.CustomProfile
import app.perde.vpn.core.tunnel.DataSaverPreset
import app.perde.vpn.core.filter.FilterSettings
import app.perde.vpn.core.tunnel.DnsPreset
import app.perde.vpn.core.update.UpdateLogic
import app.perde.vpn.core.update.UpdateState
import app.perde.vpn.core.tunnel.DpiPreset
import app.perde.vpn.core.tunnel.FallbackPlanner
import app.perde.vpn.core.tunnel.ImportResult
import app.perde.vpn.core.tunnel.PcWarpBundleBuilder
import app.perde.vpn.core.tunnel.PcWarpBundleEntry
import app.perde.vpn.core.tunnel.PerdeConfigCodec
import app.perde.vpn.core.tunnel.SpeedBoostPreset
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.core.tunnel.WarpIdentity
import app.perde.vpn.core.tunnel.WorkingEndpointRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
)

class PerdeViewModel(
    private val container: AppContainer,
) : ViewModel() {

    val tunnelState: StateFlow<TunnelUiState> = container.tunnelManager.state
    val settings: StateFlow<AppSettings> = container.repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AppSettings(),
    )
    val warpIdentity: StateFlow<WarpIdentity?> = container.repository.warpIdentityFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = null,
    )
    val pcWarpIdentity: StateFlow<WarpIdentity?> = container.repository.pcWarpIdentityFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = null,
    )
    private val _pcBundleLoading = MutableStateFlow(false)
    val pcBundleLoading: StateFlow<Boolean> = _pcBundleLoading.asStateFlow()
    val customProfiles: StateFlow<List<CustomProfile>> = container.repository.customProfilesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )
    val networkMemory: StateFlow<Map<String, WorkingEndpointRecord>> =
        container.repository.networkMemoryFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyMap(),
        )
    val logs: StateFlow<List<String>> = container.logStore.logs

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading.asStateFlow()

    private val _snackbarMessages = Channel<String>(Channel.BUFFERED)
    val snackbarMessages = _snackbarMessages.receiveAsFlow()

    private var decryptWarningEmitted = false

    init {
        viewModelScope.launch {
            container.repository.decryptFailureCount.collect { failures ->
                if (failures > 0 && !decryptWarningEmitted) {
                    decryptWarningEmitted = true
                    _snackbarMessages.trySend(
                        "Şifreli verilerden biri Keystore ile çözülemedi. Ayrıntı için Bağlantı Günlüğü'nü kontrol edin.",
                    )
                }
            }
        }
    }

    fun connect() = container.tunnelManager.connect()
    fun disconnect() = container.tunnelManager.disconnect()
    fun cancelConnecting() = container.tunnelManager.cancelConnecting()
    fun refreshVerification() = container.tunnelManager.refreshVerification()
    fun measureLiveRtt() = container.tunnelManager.measureLiveRtt()
    fun findLowestPingRoute() = container.tunnelManager.findLowestPingRoute()
    fun cancelPingOptimization() = container.tunnelManager.cancelPingOptimization()
    suspend fun sampleLiveStats() = container.tunnelManager.sampleLiveStats()

    fun selectProfile(profileId: String) {
        viewModelScope.launch {
            val wasConnected = tunnelState.value.status is TunnelStatus.Connected
            container.repository.updateSettings { it.copy(activeProfileId = profileId) }
            if (wasConnected) {
                container.tunnelManager.connect()
            }
        }
    }

    fun updateDpiPreset(preset: DpiPreset, reconnectAlways: Boolean = false) {
        viewModelScope.launch {
            container.repository.updateSettings { it.copy(dpiPreset = preset) }
            val shouldReconnect = reconnectAlways ||
                (tunnelState.value.status is TunnelStatus.Connected && tunnelState.value.isBuiltinWarp)
            if (shouldReconnect) {
                container.tunnelManager.connect()
            }
        }
    }

    fun updateDataSaverPreset(preset: DataSaverPreset, reconnectAlways: Boolean = false) {
        viewModelScope.launch {
            container.repository.updateSettings { it.copy(dataSaverPreset = preset) }
            val shouldReconnect = reconnectAlways || tunnelState.value.status is TunnelStatus.Connected
            if (shouldReconnect) {
                container.tunnelManager.connect()
            }
        }
    }

    fun updateSpeedBoostPreset(preset: SpeedBoostPreset, reconnectAlways: Boolean = false) {
        viewModelScope.launch {
            container.repository.updateSettings { it.copy(speedBoostPreset = preset) }
            val shouldReconnect = reconnectAlways || tunnelState.value.status is TunnelStatus.Connected
            if (shouldReconnect) {
                container.tunnelManager.connect()
            }
        }
    }

    fun updateDns(preset: DnsPreset, customDns: String = settings.value.customDns) {
        viewModelScope.launch {
            container.repository.updateSettings {
                it.copy(dnsPreset = preset, customDns = customDns.trim())
            }
            if (tunnelState.value.status is TunnelStatus.Connected) {
                container.tunnelManager.connect()
            }
        }
    }

    fun setLanBypass(enabled: Boolean) {
        viewModelScope.launch {
            container.repository.updateSettings { it.copy(lanBypassEnabled = enabled) }
            if (tunnelState.value.status is TunnelStatus.Connected) {
                container.tunnelManager.connect()
            }
        }
    }

    fun setAppSplitMode(mode: AppSplitMode) {
        viewModelScope.launch {
            container.repository.updateSettings { it.copy(appSplitMode = mode) }
        }
    }

    fun toggleExcludedApp(packageName: String, selfPackageName: String) {
        if (packageName == selfPackageName) return
        viewModelScope.launch {
            container.repository.updateSettings { current ->
                val next = current.excludedPackages.toMutableSet()
                if (!next.add(packageName)) {
                    next.remove(packageName)
                }
                next.remove(selfPackageName)
                current.copy(excludedPackages = next)
            }
        }
    }

    fun toggleIncludedApp(packageName: String, selfPackageName: String) {
        if (packageName == selfPackageName) return
        viewModelScope.launch {
            container.repository.updateSettings { current ->
                val next = current.includedPackages.toMutableSet()
                if (!next.add(packageName)) {
                    next.remove(packageName)
                }
                next.remove(selfPackageName)
                current.copy(includedPackages = next)
            }
        }
    }

    fun applyAppSplitChangesIfConnected() {
        if (tunnelState.value.status is TunnelStatus.Connected) {
            container.tunnelManager.connect()
        }
    }

    fun importConfig(rawText: String, customName: String? = null): ImportResult {
        val result = PerdeConfigCodec.validateAndNormalizeImport(rawText)
        when (result) {
            is ImportResult.Valid -> {
                val finalName = customName?.trim().takeIf { !it.isNullOrBlank() } ?: result.suggestedName
                val profile = CustomProfile(
                    id = UUID.randomUUID().toString(),
                    name = finalName,
                    rawConf = result.normalizedConf,
                    createdAtMs = System.currentTimeMillis(),
                )
                viewModelScope.launch {
                    container.repository.upsertCustomProfile(profile)
                    _snackbarMessages.trySend("\"$finalName\" profili eklendi.")
                }
            }

            ImportResult.AmneziaUriUnsupported -> {
                _snackbarMessages.trySend(
                    "Bu AmneziaVPN'in paketli formatı (vpn://). Lütfen Amnezia'dan '.conf olarak paylaş' seçeneğini kullanın.",
                )
            }

            is ImportResult.Invalid -> {
                _snackbarMessages.trySend("Geçersiz yapılandırma: ${result.reason}")
            }
        }
        return result
    }

    fun deleteCustomProfile(id: String) {
        viewModelScope.launch {
            val wasActive = settings.value.activeProfileId == id
            container.repository.deleteCustomProfile(id)
            if (wasActive && tunnelState.value.status is TunnelStatus.Connected) {
                container.tunnelManager.disconnect()
            }
            _snackbarMessages.trySend("Profil silindi.")
        }
    }

    fun buildExportConfForProfile(profileId: String): Pair<String, String>? {
        if (profileId == BUILTIN_WARP_ID) {
            val identity = warpIdentity.value ?: return null
            val connected = tunnelState.value.status as? TunnelStatus.Connected
            val endpoint = connected?.activeEndpoint
                ?: networkMemory.value.values.maxByOrNull { it.lastSuccessEpochMs }?.endpoint
                ?: FallbackPlanner.curatedEndpoints.first()
            val preset = connected?.activePreset ?: settings.value.dpiPreset
            val conf = PerdeConfigCodec.buildWarpExportConf(
                identity = identity,
                endpoint = endpoint,
                dpiPreset = preset,
                dnsServers = settings.value.resolveDnsServers(),
            )
            return "perde-warp.conf" to conf
        }
        val custom = customProfiles.value.firstOrNull { it.id == profileId } ?: return null
        val safeFileName = custom.name.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifBlank { "perde-profil" }
        return "$safeFileName.conf" to custom.rawConf
    }

    fun clearNetworkMemory() {
        viewModelScope.launch {
            container.repository.clearNetworkMemory()
            _snackbarMessages.trySend("Ağ hafızası temizlendi.")
        }
    }

    fun refreshWarpIdentity() {
        viewModelScope.launch {
            _snackbarMessages.trySend("Yeni WARP kimliği alınıyor...")
            val res = container.tunnelManager.refreshWarpIdentity()
            if (res.isSuccess) {
                _snackbarMessages.trySend("WARP kimliği yenilendi.")
            } else {
                _snackbarMessages.trySend(
                    "Yenilenemedi (eski kimlik korundu): ${res.exceptionOrNull()?.message ?: "Hata"}",
                )
            }
        }
    }

    fun preparePcWarpBundle(onReady: (List<PcWarpBundleEntry>) -> Unit) {
        if (_pcBundleLoading.value) return
        viewModelScope.launch {
            _pcBundleLoading.value = true
            try {
                val res = container.tunnelManager.getOrCreatePcWarpIdentity()
                val pcId = res.getOrNull()
                if (pcId == null) {
                    _snackbarMessages.trySend(
                        "PC WARP kimliği alınamadı: ${res.exceptionOrNull()?.message ?: "Bağlantını kontrol et."}",
                    )
                    return@launch
                }
                val connected = tunnelState.value.status as? TunnelStatus.Connected
                val preferredEndpoint = connected?.activeEndpoint?.takeIf { it.contains(":") }
                    ?: networkMemory.value.values.maxByOrNull { it.lastSuccessEpochMs }?.endpoint
                val bundle = PcWarpBundleBuilder.buildThreeProfileBundle(
                    pcIdentity = pcId,
                    preferredEndpoint = preferredEndpoint,
                    dnsServers = settings.value.effectiveDnsServers(),
                )
                onReady(bundle)
            } finally {
                _pcBundleLoading.value = false
            }
        }
    }

    fun refreshPcWarpIdentity() {
        if (_pcBundleLoading.value) return
        viewModelScope.launch {
            _pcBundleLoading.value = true
            try {
                _snackbarMessages.trySend("PC için yeni WARP kimliği alınıyor...")
                val res = container.tunnelManager.refreshPcWarpIdentity()
                if (res.isSuccess) {
                    _snackbarMessages.trySend("PC WARP kimliği yenilendi. Yeni paketi PC'ye aktarabilirsin.")
                } else {
                    _snackbarMessages.trySend(
                        "PC kimliği yenilenemedi (eski PC kimliği korundu): ${res.exceptionOrNull()?.message ?: "Hata"}",
                    )
                }
            } finally {
                _pcBundleLoading.value = false
            }
        }
    }

    fun applyWarpPlusLicense(licenseKey: String) {
        viewModelScope.launch {
            val res = container.tunnelManager.applyWarpPlusLicense(licenseKey)
            if (res.isSuccess) {
                _snackbarMessages.trySend("WARP+ lisans anahtarı uygulandı.")
            } else {
                _snackbarMessages.trySend(res.exceptionOrNull()?.message ?: "Lisans uygulanamadı.")
            }
        }
    }

    val iyilestirme = container.iyilestirici.durum
    fun iyilestir() = container.iyilestirici.basla()
    fun iyilestirmeyiDurdur() = container.iyilestirici.durdur()
    fun iyilestirmeyiGeriAl() {
        container.iyilestirici.geriAl()
        _snackbarMessages.trySend("Önceki yola dönülüyor.")
    }
    fun mobilAgda(): Boolean = container.networkFingerprintProvider.currentNetworkKey().startsWith("cell")

    val filterState = container.filter.durum
    val updateState = container.updater.durum
    private var updateJob: kotlinx.coroutines.Job? = null

    fun refreshFilter() = container.filter.yenile()
    fun onScreenOpened() = container.filter.tazele()
    fun clearFilterHistory() = container.filter.gecmisiSil()

    fun updateFilter(transform: (FilterSettings) -> FilterSettings) {
        viewModelScope.launch { container.repository.updateSettings { it.copy(filter = transform(it.filter)) } }
    }

    /** minutes null ise süresiz izin. */
    fun allowDomain(domain: String, minutes: Int?) = updateFilter { f ->
        val now = System.currentTimeMillis() / 1000
        val live = f.izin.filterValues { it == 0L || it > now }
        f.copy(izin = live + (domain to (minutes?.let { now + it * 60L } ?: 0L)), engel = f.engel - domain)
    }

    fun blockDomain(domain: String) = updateFilter { it.copy(izin = it.izin - domain, engel = it.engel + domain) }

    fun forgetDomainRule(domain: String) = updateFilter { it.copy(izin = it.izin - domain, engel = it.engel - domain) }

    fun setAppFiltered(packageName: String, filtered: Boolean) =
        updateFilter { it.copy(muaf = if (filtered) it.muaf - packageName else it.muaf + packageName) }

    /** Tek dokunuş: engelleme listeleri ve uygulamanın kendisi. */
    fun updateEverything() {
        if (updateJob?.isActive == true) return
        val updater = container.updater
        updateJob = container.applicationScope.launch {
            try {
                updater.yaz(UpdateState.Suruyor("Listeler güncelleniyor"))
                val lists = runCatching { container.filter.guncelle() }
                updater.yaz(UpdateState.Suruyor("Yeni sürüm aranıyor"))
                val release = updater.yeniSurum()
                if (release != null) {
                    updater.indirVeKur(release)
                } else {
                    updater.yaz(
                        if (lists.isSuccess) UpdateState.Tamam("Her şey güncel")
                        else UpdateState.Hata("Uygulama güncel, listeler inemedi"),
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                updater.yaz(UpdateState.Hata(UpdateLogic.hataYazisi(e)))
            }
        }
    }

    fun clearLogs() = container.logStore.clear()

    fun showMessage(message: String) {
        _snackbarMessages.trySend(message)
    }

    fun loadInstalledApps(context: Context) {
        if (_installedApps.value.isNotEmpty() || _appsLoading.value) return
        viewModelScope.launch {
            _appsLoading.value = true
            try {
                val selfPkg = context.packageName
                val list = withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    val apps = pm.getInstalledApplications(0)
                    apps.asSequence()
                        .filter { it.packageName != selfPkg }
                        .map { info ->
                            val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                            val label = runCatching { pm.getApplicationLabel(info).toString() }
                                .getOrDefault(info.packageName)
                            InstalledAppItem(
                                packageName = info.packageName,
                                label = label,
                                isSystemApp = isSys,
                            )
                        }
                        .sortedBy { it.label.lowercase() }
                        .toList()
                }
                _installedApps.value = list
            } catch (e: Exception) {
                _snackbarMessages.trySend("Uygulama listesi yüklenemedi: ${e.message ?: "Bilinmeyen hata"}")
            } finally {
                _appsLoading.value = false
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PerdeViewModel(container) as T
        }
    }
}
