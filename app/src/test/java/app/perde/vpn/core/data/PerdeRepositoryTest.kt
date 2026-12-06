package app.perde.vpn.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import app.perde.vpn.core.crypto.CryptoBox
import app.perde.vpn.core.tunnel.CustomProfile
import app.perde.vpn.core.tunnel.SpeedBoostPreset
import app.perde.vpn.core.tunnel.WarpIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException

class PerdeRepositoryTest {

    private class FakePreferencesDataStore : DataStore<Preferences> {
        private val mutex = Mutex()
        private val state = MutableStateFlow(emptyPreferences())

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            return mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
        }
    }

    private class ToggleableCryptoBox(
        var failDecrypt: Boolean = false,
    ) : CryptoBox {
        override fun encrypt(plaintext: String): String = "ENC:$plaintext"

        override fun decrypt(ciphertext: String): String {
            if (failDecrypt) throw GeneralSecurityException("Keystore key invalidated")
            require(ciphertext.startsWith("ENC:"))
            return ciphertext.removePrefix("ENC:")
        }
    }

    @Test
    fun settingsPersistSpeedBoostPresetAcrossReads() = runTest {
        val repo = PerdeRepository(FakePreferencesDataStore(), ToggleableCryptoBox())
        repo.updateSettings { it.copy(speedBoostPreset = SpeedBoostPreset.TURBO) }
        assertEquals(SpeedBoostPreset.TURBO, repo.getSettings().speedBoostPreset)
    }

    @Test
    fun decryptFailureIncrementsCounterLogsAndPreservesEncryptedData() = runTest {
        val crypto = ToggleableCryptoBox()
        val failures = mutableListOf<String>()
        val repo = PerdeRepository(FakePreferencesDataStore(), crypto) { failures += it }

        val identity = WarpIdentity(
            deviceId = "d1",
            token = "t1",
            privateKey = "priv",
            publicKey = "pub",
            peerPublicKey = "peer",
            ipv4Address = "172.16.0.2",
            ipv6Address = "2606:4700::2",
        )
        repo.saveWarpIdentity(identity)
        repo.upsertCustomProfile(CustomProfile("p1", "Ev", "[Interface]", 1L))

        // Simulate Android Keystore invalidation
        crypto.failDecrypt = true
        assertNull(repo.getWarpIdentity())
        assertTrue(repo.getCustomProfiles().isEmpty())
        assertTrue(repo.decryptFailureCount.value >= 2)
        assertTrue(failures.any { it.contains("WARP kimliği") })
        assertTrue(failures.any { it.contains("Ev") })

        // Saving a new profile must keep previously encrypted profile intact on disk
        repo.upsertCustomProfile(CustomProfile("p2", "Ofis", "[Interface]", 2L))
        crypto.failDecrypt = false
        val recoveredIds = repo.getCustomProfiles().map { it.id }.toSet()
        assertEquals(setOf("p1", "p2"), recoveredIds)
    }
}
