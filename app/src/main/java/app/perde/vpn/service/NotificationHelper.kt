package app.perde.vpn.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.perde.vpn.R
import app.perde.vpn.core.filter.FilterSettings
import app.perde.vpn.core.filter.FilterUiState
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState

class NotificationHelper(
    private val context: Context,
) {
    private val appContext = context.applicationContext

    init {
        ensureChannel()
    }

    fun updateForState(state: TunnelUiState, ayar: FilterSettings, suzgec: FilterUiState) {
        val manager = NotificationManagerCompat.from(appContext)
        when (val status = state.status) {
            TunnelStatus.Disconnected, is TunnelStatus.Error -> {
                manager.cancel(NOTIFICATION_ID)
            }

            is TunnelStatus.Connecting -> {
                val notification = baseBuilder(
                    title = "Kadife bağlanıyor",
                    text = status.message,
                )
                    .setShowWhen(false)
                    .setUsesChronometer(false)
                    .setProgress(0, 0, true)
                    .build()
                postNotificationSafely(manager, notification)
            }

            is TunnelStatus.Connected -> {
                val (title, text) = bildirimYazisi(state, ayar, suzgec)
                val notification = baseBuilder(
                    title = title,
                    text = text,
                )
                    .setWhen(status.connectedAtEpochMs)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .build()
                postNotificationSafely(manager, notification)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun postNotificationSafely(
        manager: NotificationManagerCompat,
        notification: android.app.Notification,
    ) {
        if (!canPostNotifications()) return
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }

    private fun baseBuilder(title: String, text: String): NotificationCompat.Builder {
        val openIntent = Intent().apply {
            setClassName(appContext.packageName, "app.perde.vpn.MainActivity")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPending = PendingIntent.getActivity(
            appContext,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val disconnectIntent = Intent(appContext, TunnelActionReceiver::class.java).apply {
            action = PerdeIntents.ACTION_DISCONNECT
        }
        val disconnectPending = PendingIntent.getBroadcast(
            appContext,
            101,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_perde_shield)
            .setColor(NOTIFICATION_ACCENT_COLOR)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(0, "Bağlantıyı kes", disconnectPending)
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannel() {
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Kadife VPN durumu",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Aktif şifreli Kadife tünel bağlantısını gösterir."
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "perde_vpn_status"
        private const val NOTIFICATION_ID = 4201
        private const val NOTIFICATION_ACCENT_COLOR = 0xFF2D2724.toInt()
    }
}
