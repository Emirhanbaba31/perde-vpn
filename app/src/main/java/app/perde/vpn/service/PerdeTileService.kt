package app.perde.vpn.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.perde.vpn.PerdeApplication
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

object PerdeIntents {
    const val EXTRA_REQUEST_CONNECT = "app.perde.vpn.EXTRA_REQUEST_CONNECT"
    const val ACTION_DISCONNECT = "app.perde.vpn.ACTION_DISCONNECT"
    const val ACTION_CONNECT = "app.perde.vpn.ACTION_CONNECT"
}

data class TileRenderModel(
    val tileState: Int,
    val label: String,
    val subtitle: String,
)

object TileStateMapper {
    fun toTileRenderModel(uiState: TunnelUiState): TileRenderModel {
        return when (val status = uiState.status) {
            is TunnelStatus.Connected -> {
                val coloSuffix = uiState.trace?.colo?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                TileRenderModel(
                    tileState = Tile.STATE_ACTIVE,
                    label = "Kadife",
                    subtitle = "Korunuyor$coloSuffix",
                )
            }

            is TunnelStatus.Connecting -> {
                val suffix = if (status.totalAttempts > 1) " (${status.attempt}/${status.totalAttempts})" else ""
                TileRenderModel(
                    tileState = Tile.STATE_ACTIVE,
                    label = "Kadife",
                    subtitle = "Bağlanıyor$suffix",
                )
            }

            is TunnelStatus.Error -> TileRenderModel(
                tileState = Tile.STATE_INACTIVE,
                label = "Kadife",
                subtitle = "Hata",
            )

            TunnelStatus.Disconnected -> TileRenderModel(
                tileState = Tile.STATE_INACTIVE,
                label = "Kadife",
                subtitle = "Kapalı",
            )
        }
    }
}

class PerdeTileService : TileService() {

    private var tileScope: CoroutineScope? = null
    private var collectJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        val app = application as? PerdeApplication ?: return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        tileScope = scope
        collectJob = scope.launch {
            app.container.tunnelManager.state.collect { uiState ->
                applyRenderModel(TileStateMapper.toTileRenderModel(uiState))
            }
        }
    }

    override fun onStopListening() {
        collectJob?.cancel()
        tileScope?.cancel()
        collectJob = null
        tileScope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { handleTileClick() }
        } else {
            handleTileClick()
        }
    }

    private fun handleTileClick() {
        val app = application as? PerdeApplication ?: return
        val manager = app.container.tunnelManager
        when (manager.state.value.status) {
            is TunnelStatus.Connected, is TunnelStatus.Connecting -> {
                manager.disconnect()
            }

            is TunnelStatus.Disconnected, is TunnelStatus.Error -> {
                val prepareIntent = VpnService.prepare(this)
                if (prepareIntent == null) {
                    manager.connect()
                } else {
                    launchAppForVpnPermission()
                }
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchAppForVpnPermission() {
        val intent = Intent().apply {
            setClassName(packageName, "app.perde.vpn.MainActivity")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(PerdeIntents.EXTRA_REQUEST_CONNECT, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                1001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun applyRenderModel(model: TileRenderModel) {
        val tile = qsTile ?: return
        tile.state = model.tileState
        tile.label = model.label
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = model.subtitle
        }
        tile.updateTile()
    }

    companion object {
        fun requestListeningUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, PerdeTileService::class.java),
                )
            }
        }
    }
}
