package app.perde.vpn

import android.content.Context
import app.perde.vpn.core.crypto.AndroidKeystoreCryptoBox
import app.perde.vpn.core.data.ConnectionLogStore
import app.perde.vpn.core.data.PerdeRepository
import app.perde.vpn.core.filter.FilterController
import app.perde.vpn.core.network.NetworkFingerprintProvider
import app.perde.vpn.core.network.WifiOlcer
import app.perde.vpn.core.tunnel.AmneziaGoBackendAdapter
import app.perde.vpn.core.tunnel.BaglantiIyilestirici
import app.perde.vpn.core.tunnel.TunnelManager
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.core.update.AppUpdater
import app.perde.vpn.core.warp.WarpApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(
    private val appContext: Context,
    private val onNotificationStateChanged: ((TunnelUiState) -> Unit)? = null,
) {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val cryptoBox = AndroidKeystoreCryptoBox()
    val logStore = ConnectionLogStore(maxLines = 200)
    val repository = PerdeRepository(
        context = appContext,
        cryptoBox = cryptoBox,
        onDecryptFailure = { msg -> logStore.log("CRYPTO", msg) },
    )
    val networkFingerprintProvider = NetworkFingerprintProvider(appContext)
    val backend = AmneziaGoBackendAdapter(appContext)
    val warpApi = WarpApiClient(socketProtector = { socket -> backend.protectSocket(socket) })

    val tunnelManager = TunnelManager(
        store = repository,
        backend = backend,
        warpApi = warpApi,
        logStore = logStore,
        networkKeyProvider = { networkFingerprintProvider.currentNetworkKey() },
        observeNetworkChanges = { cb -> networkFingerprintProvider.observeUnderlyingNetworkChanges(cb) },
        onNotificationStateChanged = onNotificationStateChanged,
        scope = applicationScope,
        selfPackageName = appContext.packageName,
    )

    val iyilestirici = BaglantiIyilestirici(
        rota = tunnelManager,
        ayarOku = repository::getSettings,
        ayarYaz = repository::updateSettings,
        agOlc = WifiOlcer(appContext, networkFingerprintProvider::underlyingNetwork, backend::protectSocket, ::bagliMi)::olc,
        gecikmeOlc = { warpApi.measureRtt(samples = 7) },
        scope = applicationScope,
        log = { logStore.log("IYILESTIR", it) },
    )

    private fun bagliMi() = tunnelManager.state.value.status is TunnelStatus.Connected

    val filter = FilterController(
        context = appContext,
        store = repository,
        log = logStore,
        scope = applicationScope,
        bagliMi = ::bagliMi,
        yenidenBaglan = { tunnelManager.connect() },
    )
    val updater = AppUpdater(appContext, ::bagliMi)
}
