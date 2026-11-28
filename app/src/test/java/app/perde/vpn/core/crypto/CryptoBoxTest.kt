package app.perde.vpn.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.security.GeneralSecurityException
import java.util.Base64

class CryptoBoxTest {

    @Test
    fun encryptDecryptRoundTrip() {
        val box = AesGcmCryptoBox(ByteArray(32) { it.toByte() })
        val secret = "super-secret-warp-private-key-base64=="
        val cipher = box.encrypt(secret)
        assertNotEquals(secret, cipher)
        assertEquals(secret, box.decrypt(cipher))
    }

    @Test
    fun randomIvProducesDistinctCiphertexts() {
        val box = AesGcmCryptoBox(ByteArray(32) { 7 })
        val first = box.encrypt("same-plaintext")
        val second = box.encrypt("same-plaintext")
        assertNotEquals(first, second)
        assertEquals("same-plaintext", box.decrypt(first))
        assertEquals("same-plaintext", box.decrypt(second))
    }

    @Test(expected = GeneralSecurityException::class)
    fun tamperedCiphertextFailsAuthentication() {
        val box = AesGcmCryptoBox(ByteArray(32) { 3 })
        val bytes = Base64.getDecoder().decode(box.encrypt("secret"))
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0xFF).toByte()
        box.decrypt(Base64.getEncoder().encodeToString(bytes))
    }
}
