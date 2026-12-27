package app.perde.vpn.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import app.perde.vpn.MainActivity
import app.perde.vpn.PerdeApplication
import app.perde.vpn.R
import kotlinx.coroutines.launch

class KadifeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = yenile(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = yenile(context)

    private fun yenile(context: Context) {
        val app = context.applicationContext as? PerdeApplication ?: return
        val bekleyen = goAsync()
        app.container.applicationScope.launch {
            try {
                app.canli.simdi(zorla = true)
            } finally {
                bekleyen.finish()
            }
        }
    }

    companion object {
        private fun ad(c: Context) = ComponentName(c, KadifeWidget::class.java)

        fun kimlikler(c: Context): IntArray =
            runCatching { AppWidgetManager.getInstance(c).getAppWidgetIds(ad(c)) }.getOrNull() ?: IntArray(0)

        fun eklenebilirMi(c: Context): Boolean =
            runCatching { AppWidgetManager.getInstance(c).isRequestPinAppWidgetSupported }.getOrDefault(false)

        /** Ana ekranın kendi "widget ekle" penceresini açar. */
        fun eklemeIste(c: Context): Boolean =
            runCatching { AppWidgetManager.getInstance(c).requestPinAppWidget(ad(c), null, null) }.getOrDefault(false)

        fun izinVar(c: Context): Boolean = runCatching { VpnService.prepare(c) == null }.getOrDefault(false)

        fun ciz(c: Context, model: WidgetModeli, idler: IntArray) {
            val yonetici = AppWidgetManager.getInstance(c)
            val cizer = WidgetCizer(c)
            for (id in idler) {
                runCatching { yonetici.updateAppWidget(id, gorunum(c, cizer, model, yonetici.getAppWidgetOptions(id))) }
            }
        }

        private fun gorunum(c: Context, cizer: WidgetCizer, m: WidgetModeli, o: Bundle): RemoteViews {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                val boylar = o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                    ?.filter { it.width > 0 && it.height > 0 }?.distinct()?.take(2)
                if (!boylar.isNullOrEmpty()) return RemoteViews(boylar.associateWith { tek(c, cizer, m, it.width, it.height) })
            }
            fun oku(k: String, yedek: Int) = o.getInt(k).takeIf { it > 0 } ?: yedek
            // Dik ekranda en küçük genişlik ile en büyük yükseklik, yatayda tersi geçerlidir.
            val dik = tek(
                c, cizer, m,
                oku(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160).toFloat(),
                oku(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 160).toFloat(),
            )
            val yatay = tek(
                c, cizer, m,
                oku(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 160).toFloat(),
                oku(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 130).toFloat(),
            )
            return RemoteViews(yatay, dik)
        }

        private fun tek(c: Context, cizer: WidgetCizer, m: WidgetModeli, en: Float, boy: Float) =
            RemoteViews(c.packageName, R.layout.widget_kadife).apply {
                setImageViewBitmap(R.id.widget_resim, cizer.ciz(m, en, boy))
                setContentDescription(R.id.widget_ac, m.anlatim)
                setContentDescription(R.id.widget_dugme, m.dugme)
                setOnClickPendingIntent(R.id.widget_ac, uygulamayiAc(c, baglan = false))
                setOnClickPendingIntent(
                    R.id.widget_dugme,
                    when (m.isi) {
                        WidgetIsi.IZIN_ISTE -> uygulamayiAc(c, baglan = true)
                        WidgetIsi.BAGLAN -> yayin(c, PerdeIntents.ACTION_CONNECT, 202)
                        WidgetIsi.KES -> yayin(c, PerdeIntents.ACTION_DISCONNECT, 203)
                    },
                )
            }

        private const val BAYRAK = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private fun uygulamayiAc(c: Context, baglan: Boolean): PendingIntent = PendingIntent.getActivity(
            c,
            if (baglan) 201 else 200,
            Intent(c, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply { if (baglan) putExtra(PerdeIntents.EXTRA_REQUEST_CONNECT, true) },
            BAYRAK,
        )

        private fun yayin(c: Context, eylem: String, kod: Int): PendingIntent =
            PendingIntent.getBroadcast(c, kod, Intent(c, TunnelActionReceiver::class.java).setAction(eylem), BAYRAK)
    }
}
