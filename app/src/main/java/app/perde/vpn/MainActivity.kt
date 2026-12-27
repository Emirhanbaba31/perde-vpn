package app.perde.vpn

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.service.PerdeIntents
import app.perde.vpn.ui.KadifeApp
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.kadife.KadifeTheme

class MainActivity : ComponentActivity() {

    private val viewModel: PerdeViewModel by viewModels {
        PerdeViewModel.Factory((application as PerdeApplication).container)
    }

    private var hasPromptedNotificationPermission = false

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            requestNotificationPermissionIfNeeded()
            viewModel.connect()
        } else {
            viewModel.showMessage("VPN izni verilmediği için bağlantı kurulamadı.")
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Optional notification permission */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        setContent {
            KadifeTheme {
                KadifeApp(
                    viewModel = viewModel,
                    onRequestConnect = { startConnectWithPermissionCheck() },
                )
            }
        }

        handleTileConnectIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleTileConnectIntent(intent)
    }

    private fun handleTileConnectIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(PerdeIntents.EXTRA_REQUEST_CONNECT, false) == true) {
            intent.removeExtra(PerdeIntents.EXTRA_REQUEST_CONNECT)
            // Kısayol VPN açıkken de seçilebilir; çalışan bağlantı yeniden kurulmasın.
            val durum = viewModel.tunnelState.value.status
            if (durum is TunnelStatus.Connected || durum is TunnelStatus.Connecting) return
            startConnectWithPermissionCheck()
        }
    }

    private fun startConnectWithPermissionCheck() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            requestNotificationPermissionIfNeeded()
            viewModel.connect()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (hasPromptedNotificationPermission) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                hasPromptedNotificationPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
