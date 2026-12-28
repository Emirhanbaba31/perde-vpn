package app.perde.vpn.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun yeniMiComparesSemanticVersionsCorrectly() {
        assertTrue(UpdateLogic.yeniMi("v2.0.1", "2.0.0"))
        assertTrue(UpdateLogic.yeniMi("v2.1.0", "2.0.9"))
        assertTrue(UpdateLogic.yeniMi("v3.0.0", "2.9.9"))
        assertTrue(UpdateLogic.yeniMi("V2.0.1", "2.0.0"))
        assertTrue(UpdateLogic.yeniMi("v2.0.0.1", "2.0.0"))

        assertFalse(UpdateLogic.yeniMi("v2.0.0", "2.0.0"))
        assertFalse(UpdateLogic.yeniMi("v2.0", "2.0.0"))
        assertFalse(UpdateLogic.yeniMi("v2.0.0-beta.1", "2.0.0"))
        assertFalse(UpdateLogic.yeniMi("v1.9.9", "2.0.0"))
        assertFalse(UpdateLogic.yeniMi("v1.5.0", "2.0.0"))
    }

    @Test
    fun etiketReadsVersionFromReleaseRedirect() {
        assertEquals("v2.1.0", UpdateLogic.etiket("https://github.com/Emirhanbaba31/perde-vpn/releases/tag/v2.1.0"))
        assertNull(UpdateLogic.etiket("https://github.com/Emirhanbaba31/perde-vpn/releases"))
        assertNull(UpdateLogic.etiket("https://github.com/login?return_to=x"))
        assertNull(UpdateLogic.etiket(null))
    }

    @Test
    fun networkErrorsAreShownInTurkishAndOwnMessagesStay() {
        for (e in listOf(java.net.SocketException("Connection reset"), java.net.UnknownHostException("api.github.com"), java.net.SocketTimeoutException("timeout"))) {
            assertEquals("Bağlantı koptu. İnternetini denetleyip yeniden dene.", UpdateLogic.hataYazisi(e))
        }
        assertEquals("Dosya bozuk indi", UpdateLogic.hataYazisi(java.io.IOException("Dosya bozuk indi")))
    }

    @Test
    fun secPrefersMatchingAbiOrderThenUniversalThenNull() {
        val arm64 = ReleaseAsset("Kadife-v2.0.1-arm64-v8a.apk", "https://example.test/arm64.apk")
        val arm32 = ReleaseAsset("Kadife-v2.0.1-armeabi-v7a.apk", "https://example.test/arm32.apk")
        val universal = ReleaseAsset("Kadife-v2.0.1-universal.apk", "https://example.test/universal.apk")
        val release = Release("v2.0.1", listOf(universal, arm32, arm64))

        assertEquals(arm64, UpdateLogic.sec(release, listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(arm32, UpdateLogic.sec(release, listOf("x86_64", "armeabi-v7a")))
        assertEquals(universal, UpdateLogic.sec(release, listOf("x86_64")))

        val abiOnly = Release("v2.0.1", listOf(arm64))
        assertNull(UpdateLogic.sec(abiOnly, listOf("x86_64")))
    }
}
