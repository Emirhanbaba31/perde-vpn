package app.perde.vpn

import android.app.Application
import app.perde.vpn.service.CanliYuzeyler
import app.perde.vpn.service.NotificationHelper
import app.perde.vpn.service.PcBundleShareHelper
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.service.PerdeTileService
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class PerdeApplication : Application() {

    lateinit var container: AppContainer
        private set
    lateinit var canli: CanliYuzeyler
        private set

    override fun onCreate() {
        super.onCreate()
        PcBundleShareHelper.clearCachedExports(this)
        val notificationHelper = NotificationHelper(this)
        container = AppContainer(
            appContext = this,
            onNotificationStateChanged = { PerdeTileService.requestListeningUpdate(this) },
        )
        canli = CanliYuzeyler(this, container, notificationHelper).also { it.basla() }
        container.filter.basla()
        container.applicationScope.launch {
            container.tunnelManager.state.map { it.status::class }.distinctUntilChanged().collect {
                if (it == TunnelStatus.Connected::class) container.filter.tazele() else container.filter.kaydet()
            }
        }
    }
}
