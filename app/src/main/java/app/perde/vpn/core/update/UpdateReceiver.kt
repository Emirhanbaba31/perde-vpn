package app.perde.vpn.core.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.VpnService
import androidx.core.content.IntentCompat
import app.perde.vpn.PerdeApplication

/** Kurulum sonucunu ve güncelleme sonrası ilk açılışı karşılar. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? PerdeApplication ?: return
        when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val t = AppUpdater.tercih(context)
                val bagla = t.getBoolean(AppUpdater.GERI_BAGLAN, false)
                t.edit().clear().apply()
                if (bagla && VpnService.prepare(context) == null) app.container.tunnelManager.connect()
            }

            SONUC -> when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    app.container.updater.yaz(UpdateState.OnayBekliyor)
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                        ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }

                PackageInstaller.STATUS_SUCCESS -> app.container.updater.yaz(UpdateState.Tamam("Güncellendi"))
                PackageInstaller.STATUS_FAILURE_ABORTED -> app.container.updater.yaz(UpdateState.Hata("Kurulum iptal edildi"))
                PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                    app.container.updater.yaz(UpdateState.Hata("Kurulu sürümün imzası farklı"))

                else -> app.container.updater.yaz(UpdateState.Hata("Kurulamadı"))
            }
        }
    }

    companion object {
        const val SONUC = "app.perde.vpn.GUNCELLEME_SONUC"
    }
}
