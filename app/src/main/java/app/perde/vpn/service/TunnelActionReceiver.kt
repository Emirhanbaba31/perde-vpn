package app.perde.vpn.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.perde.vpn.PerdeApplication

class TunnelActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == PerdeIntents.ACTION_DISCONNECT) {
            val app = context.applicationContext as? PerdeApplication ?: return
            app.container.tunnelManager.disconnect()
        }
    }
}
