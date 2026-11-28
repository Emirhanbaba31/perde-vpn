package app.perde.vpn.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionLogStoreTest {

    @Test
    fun redactsPrivateKeyPresharedKeyAndBearerTokensFromLogs() {
        val store = ConnectionLogStore(maxLines = 50)
        store.log("CFG", "PrivateKey = AbCdEf1234567890+/AbCdEf1234567890+/AbCdEf0=")
        store.log("CFG", "PresharedKey = ZzYyXx1234567890+/ZzYyXx1234567890+/ZzYyXx0=")
        store.log("API", "Authorization: Bearer 706115c2-87ac-466c-8309-02444c3de45e failed")
        store.log("API", """{"token":"secret-warp-token-123","id":"ok"}""")

        val entries = store.logs.value
        assertEquals(4, entries.size)
        for (line in entries) {
            assertFalse("Leaked private key: $line", line.contains("AbCdEf123456"))
            assertFalse("Leaked preshared key: $line", line.contains("ZzYyXx123456"))
            assertFalse("Leaked bearer token: $line", line.contains("706115c2"))
            assertFalse("Leaked json token: $line", line.contains("secret-warp-token-123"))
            assertTrue("Expected redaction marker in: $line", line.contains("[REDACTED]"))
        }
    }

    @Test
    fun evictsOldestLinesBeyondCapacity() {
        val store = ConnectionLogStore(maxLines = 200)
        for (i in 1..250) {
            store.log("TEST", "line-$i")
        }
        val entries = store.logs.value
        assertEquals(200, entries.size)
        assertTrue(entries.first().contains("line-51"))
        assertTrue(entries.last().contains("line-250"))
    }

    @Test
    fun redactsBareBase64WireGuardKeys() {
        val store = ConnectionLogStore(maxLines = 20)
        val bareKey = "AbCdEf1234567890+/AbCdEf1234567890+/AbCdEf0="
        store.log("CFG", "Parse error near $bareKey in section Interface")
        val line = store.logs.value.single()
        assertFalse("Bare base64 WG key leaked: $line", line.contains(bareKey))
        assertTrue(line.contains("[REDACTED]"))
    }
}
