package app.perde.vpn.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.perde.vpn.MainActivity
import app.perde.vpn.PerdeApplication
import app.perde.vpn.core.tunnel.TunnelStatus

/** Bildirim ve widget düğmeleri. */
class TunnelActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? PerdeApplication ?: return
        val manager = app.container.tunnelManager
        when (intent?.action) {
            PerdeIntents.ACTION_DISCONNECT -> manager.disconnect()
            PerdeIntents.ACTION_CONNECT -> {
                val durum = manager.state.value.status
                if (durum is TunnelStatus.Connected || durum is TunnelStatus.Connecting) return
                if (KadifeWidget.izinVar(context)) {
                    manager.connect()
                } else {
                    // İzin widget çizildikten sonra geri alınmış; uygulama açılıp yeniden ister.
                    runCatching {
                        context.startActivity(
                            Intent(context, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                .putExtra(PerdeIntents.EXTRA_REQUEST_CONNECT, true),
                        )
                    }
                }
            }
        }
    }
}
