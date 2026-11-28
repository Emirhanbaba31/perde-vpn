package app.perde.vpn.service

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter

object QrCodeHelper {

    fun generateQrMatrix(content: String, sizePx: Int = 512): BitMatrix {
        require(content.isNotBlank()) { "QR içeriği boş olamaz." }
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 2,
        )
        return QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap {
        val matrix = generateQrMatrix(content, sizePx)
        val pixels = IntArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            val offset = y * matrix.width
            for (x in 0 until matrix.width) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, matrix.width, 0, 0, matrix.width, matrix.height)
        }
    }

    fun scanQrCode(
        activity: Activity,
        onResult: (String) -> Unit,
        onUnavailable: () -> Unit,
        onError: (String) -> Unit,
    ) {
        try {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build()
            val scanner = GmsBarcodeScanning.getClient(activity, options)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue
                    if (!raw.isNullOrBlank()) {
                        onResult(raw)
                    } else {
                        onError("QR kod içeriği okunamadı.")
                    }
                }
                .addOnCanceledListener { /* User dismissed scanner */ }
                .addOnFailureListener { err ->
                    val msg = err.message.orEmpty()
                    if (msg.contains("API", ignoreCase = true) ||
                        msg.contains("Google Play", ignoreCase = true) ||
                        msg.contains("module", ignoreCase = true)
                    ) {
                        onUnavailable()
                    } else {
                        onError("QR tarama hatası: ${msg.ifBlank { "Bilinmeyen hata" }}")
                    }
                }
        } catch (_: Throwable) {
            onUnavailable()
        }
    }
}
