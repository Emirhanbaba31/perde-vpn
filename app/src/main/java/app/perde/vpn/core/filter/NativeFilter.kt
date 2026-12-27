package app.perde.vpn.core.filter

import android.net.ConnectivityManager
import android.os.Build
import androidx.annotation.Keep
import java.net.InetAddress
import java.net.InetSocketAddress

/** Tünel çekirdeğinin (libam-go.so) içindeki DNS süzgecine köprü. Adlar native/kopru ile eşleşir. */
@Keep
object NativeFilter {
    @Volatile
    private var baglanti: ConnectivityManager? = null

    @Volatile
    var hazir: Boolean = false
        private set

    /** Süzgeçsiz bir çekirdekle derlendiyse false; uygulama AdGuard DNS'e düşer. */
    fun yukle(cm: ConnectivityManager?): Boolean {
        baglanti = cm
        return try {
            System.loadLibrary("am-go")
            kur().also { hazir = it }
        } catch (_: UnsatisfiedLinkError) {
            hazir = false
            false
        }
    }

    @JvmStatic external fun kur(): Boolean
    @JvmStatic external fun ayar(acik: Boolean, dotEngel: Boolean, kendiUid: Int, dilimSn: Long)
    @JvmStatic external fun liste(tanim: String): Int
    @JvmStatic external fun kural(metin: String)
    @JvmStatic external fun dosya(yol: String)
    @JvmStatic external fun kaydet(temizle: Boolean)
    @JvmStatic external fun durum(sonra: Long): String?
    @JvmStatic external fun dene(ad: String): Int
    @JvmStatic external fun yol(istek: String): Int
    @JvmStatic external fun yigin()

    /** Çekirdek takıldıysa işlerinin nerede beklediğini sistem kaydına yazar. */
    fun yiginYaz() {
        if (hazir) try { yigin() } catch (_: UnsatisfiedLinkError) { }
    }

    /** Çalışan tünelin sunucusunu, VPN arayüzüne dokunmadan değiştirir. Eski çekirdekte false. */
    fun yolDegistir(istek: String): Boolean = hazir && try {
        yol(istek) == 0
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    /** Çekirdek, engellenen isteğin hangi uygulamadan geldiğini buradan sorar. */
    @Keep
    @JvmStatic
    fun uidBul(proto: Int, kay: String, kayP: Int, hed: String, hedP: Int): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1
        return try {
            baglanti?.getConnectionOwnerUid(
                proto,
                InetSocketAddress(InetAddress.getByName(kay), kayP),
                InetSocketAddress(InetAddress.getByName(hed), hedP),
            ) ?: -1
        } catch (_: Exception) {
            -1
        }
    }
}
