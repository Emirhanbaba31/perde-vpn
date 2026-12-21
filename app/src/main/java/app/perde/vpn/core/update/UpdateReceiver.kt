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
                    val onay = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    if (onay == null) {
                        geriBaglanSil(context)
                        app.container.updater.yaz(UpdateState.Hata("Kurulum ekranı açılamadı"))
                    } else {
                        try {
                            context.startActivity(onay.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {
                            geriBaglanSil(context)
                            app.container.updater.yaz(UpdateState.Hata("Kurulum onayı açılamadı"))
                        }
                    }
                }

                PackageInstaller.STATUS_SUCCESS -> app.container.updater.yaz(UpdateState.Tamam("Güncellendi"))
                PackageInstaller.STATUS_FAILURE_ABORTED -> {
                    geriBaglanSil(context)
                    app.container.updater.yaz(UpdateState.Hata("Kurulum iptal edildi"))
                }
                PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                    geriBaglanSil(context)
                    app.container.updater.yaz(UpdateState.Hata("Kurulu sürümün imzası farklı"))
                }
                PackageInstaller.STATUS_FAILURE_STORAGE -> {
                    geriBaglanSil(context)
                    app.container.updater.yaz(UpdateState.Hata("Yetersiz depolama alanı"))
                }
                PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                    geriBaglanSil(context)
                    app.container.updater.yaz(UpdateState.Hata("Kurulum sistem tarafından engellendi"))
                }
                PackageInstaller.STATUS_FAILURE_INVALID -> {
                    geriBaglanSil(context)
                    app.container.updater.yaz(UpdateState.Hata("Kurulum paketi geçersiz"))
                }

                else -> {
                    geriBaglanSil(context)
                    app.container.updater.yaz(UpdateState.Hata("Kurulamadı"))
                }
            }
        }
    }

    private fun geriBaglanSil(context: Context) {
        AppUpdater.tercih(context).edit().remove(AppUpdater.GERI_BAGLAN).apply()
    }

    companion object {
        const val SONUC = "app.perde.vpn.GUNCELLEME_SONUC"
    }
}
