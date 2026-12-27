package app.perde.vpn.ui.kadife

/**
 * Boşta kalan sahneyi yumuşakça durdurur: [bekleSn] hareketsizlikten sonra akış [gecisSn] içinde sıfıra iner,
 * yeni bir hareket gelince aynı sürede geri açılır. Durunca çizim döngüsü kare istemez.
 */
internal class Dinlenme(private val bekleSn: Float = 6f, private val gecisSn: Float = 1.5f) {
    private var bosSn = 0f
    private var oran = 1f

    /** Zamanın akış hızı, 0..1. */
    val hiz: Float get() = oran * oran * (3f - 2f * oran)
    val durdu: Boolean get() = oran <= 0f

    fun adim(dt: Float, hareketVar: Boolean) {
        bosSn = if (hareketVar) 0f else bosSn + dt
        val pay = dt / gecisSn
        oran = if (bosSn < bekleSn) (oran + pay).coerceAtMost(1f) else (oran - pay).coerceAtLeast(0f)
    }
}
