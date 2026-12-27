package app.perde.vpn.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.FontRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import app.perde.vpn.R
import app.perde.vpn.ui.kadife.KadifeRenk
import kotlin.math.max
import kotlin.math.min

/**
 * Widget tek bir resimdir: ana ekran yalnız hazır görünümleri çizebildiği için kumaş, uygulamanın yazı tipleri ve
 * çentikli kurdele burada, uygulamanın renkleriyle hazırlanır.
 */
internal class WidgetCizer(private val context: Context) {
    private val r = context.resources
    private val yazilar = HashMap<Int, Typeface?>()

    /** [enDp] x [boyDp] boyunda çizer. Çok yoğun ekranlarda bellek sınırına takılmasın diye 2,5 px/dp ile sınırlı. */
    fun ciz(m: WidgetModeli, enDp: Float, boyDp: Float): Bitmap {
        val d = min(r.displayMetrics.density, 2.5f)
        val w = (enDp * d).toInt().coerceIn(1, 1600)
        val h = (boyDp * d).toInt().coerceIn(1, 1600)
        val bmp = createBitmap(w, h)
        val c = Canvas(bmp)
        val kose = kosePx(d)
        c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), kose, kose, Path.Direction.CW) })
        kumas(c, m, w, h)
        karart(c, w, h)
        yazi(c, m, w, h, d)
        kurdele(c, m, w, h, d)
        return bmp
    }

    private fun kosePx(d: Float): Float {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 22f * d
        val sistem = r.getDimension(android.R.dimen.system_app_widget_background_radius) / r.displayMetrics.density
        return sistem.coerceIn(8f, 32f) * d
    }

    private fun kumas(c: Canvas, m: WidgetModeli, w: Int, h: Int) {
        val kaynak = BitmapFactory.decodeResource(
            r,
            if (m.perdeKapali) R.drawable.widget_perde_kapali else R.drawable.widget_perde_acik,
            BitmapFactory.Options().apply { inScaled = false },
        ) ?: return c.drawColor(Color.BLACK)
        // Üstten hizalı, taşan kenarlar iki yandan kırpılır; etek hep görünür kalır.
        val olcek = max(w / kaynak.width.toFloat(), h / kaynak.height.toFloat())
        val kw = (w / olcek).toInt().coerceIn(1, kaynak.width)
        val kh = (h / olcek).toInt().coerceIn(1, kaynak.height)
        val sol = (kaynak.width - kw) / 2
        c.drawBitmap(kaynak, Rect(sol, 0, sol + kw, kh), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        kaynak.recycle()
    }

    /** Yazılar kumaşın üstünde okunsun. */
    private fun karart(c: Canvas, w: Int, h: Int) {
        val p = Paint()
        p.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0x00000000, 0x73000000, 0xB3000000.toInt()), floatArrayOf(0.1f, 0.6f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    private fun yazi(c: Canvas, m: WidgetModeli, w: Int, h: Int, d: Float) {
        val olcek = r.configuration.fontScale.coerceIn(0.9f, 1.2f)
        val kenar = 16f * d
        val alan = w - kenar * 2
        val tepe = 13f * d
        var taban = h - (KURDELE_DP + ALT_PAY_DP + 11f) * d
        // En küçük boyda alt yazı çıkar, yer sayıya kalır; ekran okuyucu ikisini de okur.
        if (h >= ALT_YAZI_EN_AZ_DP * d) {
            val alt = boya(R.font.albert_sans, 500, null, KadifeRenk.altYazi.toArgb(), 13f * d * olcek)
            sigdir(alt, m.alt, alan)
            c.drawText(m.alt, kenar, taban, alt)
            taban -= alt.textSize + 5f * d
        }

        val buyuk = boya(R.font.bodoni_moda, 400, 60, KadifeRenk.ink.toArgb(), 54f * d * olcek)
        buyuk.letterSpacing = -0.04f
        buyuk.fontFeatureSettings = "lnum"
        sigdir(buyuk, m.baslik, alan)
        val sinir = Rect()
        buyuk.getTextBounds(m.baslik, 0, m.baslik.length, sinir)
        // Harflerin kuyruğu (p, ğ, y) alt yazıya değmesin: yükseklik gerçek sınırlardan hesaplanır.
        val yer = taban - tepe
        if (sinir.height() > yer) {
            buyuk.textSize *= yer / sinir.height()
            buyuk.getTextBounds(m.baslik, 0, m.baslik.length, sinir)
        }
        val kuyruk = sinir.bottom.coerceAtLeast(0)
        c.drawText(m.baslik, kenar - sinir.left, taban - kuyruk - (if (kuyruk > 2f * d) 0f else 3f * d), buyuk)

        // Marka yalnız büyük yazının üstünde yer kalırsa.
        val marka = boya(R.font.bodoni_moda_italic, 500, 18, KadifeRenk.ink.toArgb(), 17f * d * olcek)
        val markaTaban = tepe + marka.textSize * 0.8f
        if (taban - sinir.height() > markaTaban + 9f * d) c.drawText("Kadife", kenar, markaTaban, marka)
    }

    private fun kurdele(c: Canvas, m: WidgetModeli, w: Int, h: Int, d: Float) {
        val sol = 14f * d
        val sag = w - 14f * d
        val altY = h - ALT_PAY_DP * d
        val ustY = altY - KURDELE_DP * d
        val orta = (altY + ustY) / 2
        val centik = 11f * d
        val koyu = m.isi == WidgetIsi.KES
        fun yol(dy: Float) = Path().apply {
            moveTo(sol, ustY + dy)
            lineTo(sag, ustY + dy)
            lineTo(sag - centik, orta + dy)
            lineTo(sag, altY + dy)
            lineTo(sol, altY + dy)
            lineTo(sol + centik, orta + dy)
            close()
        }
        c.drawPath(yol(3f * d), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() })
        val duraklar = if (koyu) KadifeRenk.satinKoyuDuraklari else KadifeRenk.satinAcikDuraklari
        val saten = Paint(Paint.ANTI_ALIAS_FLAG)
        saten.shader = LinearGradient(
            sol, ustY, sag, ustY + (sag - sol) * 0.19f,
            duraklar.map { it.second.toArgb() }.toIntArray(), duraklar.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP,
        )
        c.drawPath(yol(0f), saten)
        val dikis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * d
            color = if (koyu) KadifeRenk.dikisKoyu.toArgb() else KadifeRenk.dikisAcik.toArgb()
            pathEffect = DashPathEffect(floatArrayOf(4f * d, 3f * d), 0f)
        }
        for (y in floatArrayOf(ustY + 5f * d, altY - 5f * d)) c.drawLine(sol + centik, y, sag - centik, y, dikis)

        val yazi = boya(
            R.font.bodoni_moda, 500, 24, if (koyu) KadifeRenk.ink.toArgb() else KadifeRenk.koyuYazi.toArgb(), 21f * d, golge = false,
        )
        yazi.textAlign = Paint.Align.CENTER
        sigdir(yazi, m.dugme, sag - sol - centik * 4)
        c.drawText(m.dugme, (sol + sag) / 2, orta - (yazi.ascent() + yazi.descent()) / 2, yazi)
    }

    private fun sigdir(p: Paint, s: String, en: Float) {
        val g = p.measureText(s)
        if (g > en) p.textSize *= en / g
    }

    private fun boya(@FontRes yaziTipi: Int, agirlik: Int, opsz: Int?, renk: Int, boy: Float, golge: Boolean = true) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = yazilar.getOrPut(yaziTipi) { runCatching { ResourcesCompat.getFont(context, yaziTipi) }.getOrNull() }
            textSize = boy
            fontVariationSettings = "'wght' $agirlik" + (opsz?.let { ", 'opsz' $it" } ?: "")
            color = renk
            if (golge) setShadowLayer(boy * 0.16f, 0f, boy * 0.03f, 0xB3000000.toInt())
        }

    companion object {
        /** res/layout/widget_kadife.xml içindeki düğme alanı bu ölçüleri 6'şar dp aşar. */
        const val KURDELE_DP = 44f
        const val ALT_PAY_DP = 12f
        private const val ALT_YAZI_EN_AZ_DP = 135f
    }
}
