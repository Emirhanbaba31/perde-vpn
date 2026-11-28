package app.perde.vpn

import android.app.Application
import app.perde.vpn.service.NotificationHelper
import app.perde.vpn.service.PerdeTileService

class PerdeApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val notificationHelper = NotificationHelper(this)
        container = AppContainer(
            appContext = this,
            onNotificationStateChanged = { uiState ->
                notificationHelper.updateForState(uiState)
                PerdeTileService.requestListeningUpdate(this)
            },
        )
    }
}
