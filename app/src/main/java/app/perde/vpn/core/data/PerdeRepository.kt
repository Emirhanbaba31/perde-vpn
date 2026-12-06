package app.perde.vpn.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.perde.vpn.core.crypto.CryptoBox
import app.perde.vpn.core.tunnel.AppSettings
import app.perde.vpn.core.tunnel.BUILTIN_WARP_ID
import app.perde.vpn.core.tunnel.CustomProfile
import app.perde.vpn.core.tunnel.WarpIdentity
import app.perde.vpn.core.tunnel.WorkingEndpointRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

private val Context.perdeDataStore by preferencesDataStore(name = "perde_prefs_v1")

interface PerdeStore {
    val settingsFlow: Flow<AppSettings>
    val warpIdentityFlow: Flow<WarpIdentity?>
    val pcWarpIdentityFlow: Flow<WarpIdentity?>
    val customProfilesFlow: Flow<List<CustomProfile>>
    val networkMemoryFlow: Flow<Map<String, WorkingEndpointRecord>>
    val decryptFailureCount: StateFlow<Int>
        get() = ZERO_DECRYPT_FAILURES

    suspend fun getSettings(): AppSettings
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings)

    suspend fun getWarpIdentity(): WarpIdentity?
    suspend fun saveWarpIdentity(identity: WarpIdentity)
    suspend fun clearWarpIdentity()

    suspend fun getPcWarpIdentity(): WarpIdentity?
    suspend fun savePcWarpIdentity(identity: WarpIdentity)
    suspend fun clearPcWarpIdentity()

    suspend fun getCustomProfiles(): List<CustomProfile>
    suspend fun upsertCustomProfile(profile: CustomProfile)
    suspend fun deleteCustomProfile(id: String)

    suspend fun getNetworkMemory(): Map<String, WorkingEndpointRecord>
    suspend fun saveWorkingEndpoint(networkKey: String, record: WorkingEndpointRecord)
    suspend fun clearNetworkMemory()

    companion object {
        private val ZERO_DECRYPT_FAILURES: StateFlow<Int> = MutableStateFlow(0).asStateFlow()
    }
}

@Serializable
private data class EncryptedCustomProfile(
    val id: String,
    val name: String,
    val encryptedRawConf: String,
    val createdAtMs: Long,
)

class PerdeRepository internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val cryptoBox: CryptoBox,
    private val onDecryptFailure: ((String) -> Unit)? = null,
) : PerdeStore {

    constructor(
        context: Context,
        cryptoBox: CryptoBox,
        onDecryptFailure: ((String) -> Unit)? = null,
    ) : this(
        dataStore = context.applicationContext.perdeDataStore,
        cryptoBox = cryptoBox,
        onDecryptFailure = onDecryptFailure,
    )

    private val _decryptFailureCount = MutableStateFlow(0)
    override val decryptFailureCount: StateFlow<Int> = _decryptFailureCount.asStateFlow()
    private val loggedDecryptLabels = ConcurrentHashMap.newKeySet<String>()

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    override val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        decodeSettings(prefs)
    }

    override val warpIdentityFlow: Flow<WarpIdentity?> = dataStore.data.map { prefs ->
        decodeIdentityByKey(prefs, KEY_WARP_IDENTITY_ENC, "WARP kimliği")
    }

    override val pcWarpIdentityFlow: Flow<WarpIdentity?> = dataStore.data.map { prefs ->
        decodeIdentityByKey(prefs, KEY_PC_WARP_IDENTITY_ENC, "PC WARP kimliği")
    }

    override val customProfilesFlow: Flow<List<CustomProfile>> = dataStore.data.map { prefs ->
        decodeCustomProfiles(prefs)
    }

    override val networkMemoryFlow: Flow<Map<String, WorkingEndpointRecord>> =
        dataStore.data.map { prefs ->
            decodeNetworkMemory(prefs)
        }

    override suspend fun getSettings(): AppSettings = settingsFlow.first()

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val current = decodeSettings(prefs)
            val updated = transform(current)
            prefs[KEY_SETTINGS] = json.encodeToString(AppSettings.serializer(), updated)
        }
    }

    override suspend fun getWarpIdentity(): WarpIdentity? = warpIdentityFlow.first()

    override suspend fun saveWarpIdentity(identity: WarpIdentity) {
        val raw = json.encodeToString(WarpIdentity.serializer(), identity)
        val encrypted = cryptoBox.encrypt(raw)
        dataStore.edit { prefs ->
            prefs[KEY_WARP_IDENTITY_ENC] = encrypted
        }
    }

    override suspend fun clearWarpIdentity() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_WARP_IDENTITY_ENC)
        }
    }

    override suspend fun getPcWarpIdentity(): WarpIdentity? = pcWarpIdentityFlow.first()

    override suspend fun savePcWarpIdentity(identity: WarpIdentity) {
        val raw = json.encodeToString(WarpIdentity.serializer(), identity)
        val encrypted = cryptoBox.encrypt(raw)
        dataStore.edit { prefs ->
            prefs[KEY_PC_WARP_IDENTITY_ENC] = encrypted
        }
    }

    override suspend fun clearPcWarpIdentity() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_PC_WARP_IDENTITY_ENC)
        }
    }

    override suspend fun getCustomProfiles(): List<CustomProfile> = customProfilesFlow.first()

    override suspend fun upsertCustomProfile(profile: CustomProfile) {
        dataStore.edit { prefs ->
            val current = decodeEncryptedProfiles(prefs).toMutableList()
            val wrapped = EncryptedCustomProfile(
                id = profile.id,
                name = profile.name,
                encryptedRawConf = cryptoBox.encrypt(profile.rawConf),
                createdAtMs = profile.createdAtMs,
            )
            val idx = current.indexOfFirst { it.id == profile.id }
            if (idx >= 0) current[idx] = wrapped else current += wrapped
            prefs[KEY_CUSTOM_PROFILES_ENC] = json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(EncryptedCustomProfile.serializer()),
                current,
            )
        }
    }

    override suspend fun deleteCustomProfile(id: String) {
        dataStore.edit { prefs ->
            val remaining = decodeEncryptedProfiles(prefs).filterNot { it.id == id }
            prefs[KEY_CUSTOM_PROFILES_ENC] = json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(EncryptedCustomProfile.serializer()),
                remaining,
            )
            val settings = decodeSettings(prefs)
            if (settings.activeProfileId == id) {
                prefs[KEY_SETTINGS] = json.encodeToString(
                    AppSettings.serializer(),
                    settings.copy(activeProfileId = BUILTIN_WARP_ID),
                )
            }
        }
    }

    override suspend fun getNetworkMemory(): Map<String, WorkingEndpointRecord> = networkMemoryFlow.first()

    override suspend fun saveWorkingEndpoint(networkKey: String, record: WorkingEndpointRecord) {
        dataStore.edit { prefs ->
            val map = decodeNetworkMemory(prefs).toMutableMap()
            map[networkKey] = record
            prefs[KEY_NETWORK_MEMORY] = json.encodeToString(
                MapSerializer(String.serializer(), WorkingEndpointRecord.serializer()),
                map,
            )
        }
    }

    override suspend fun clearNetworkMemory() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_NETWORK_MEMORY)
        }
    }

    private fun decodeSettings(prefs: Preferences): AppSettings {
        val raw = prefs[KEY_SETTINGS] ?: return AppSettings()
        return runCatching { json.decodeFromString(AppSettings.serializer(), raw) }
            .getOrDefault(AppSettings())
    }

    private fun recordDecryptFailure(label: String, error: Throwable) {
        _decryptFailureCount.update { it + 1 }
        if (loggedDecryptLabels.add(label)) {
            onDecryptFailure?.invoke("Keystore çözme hatası ($label): ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun decodeIdentityByKey(
        prefs: Preferences,
        key: Preferences.Key<String>,
        label: String,
    ): WarpIdentity? {
        val enc = prefs[key] ?: return null
        return runCatching {
            val decrypted = cryptoBox.decrypt(enc)
            json.decodeFromString(WarpIdentity.serializer(), decrypted)
        }.onFailure { err ->
            recordDecryptFailure(label, err)
        }.getOrNull()
    }

    private fun decodeEncryptedProfiles(prefs: Preferences): List<EncryptedCustomProfile> {
        val raw = prefs[KEY_CUSTOM_PROFILES_ENC] ?: return emptyList()
        return runCatching {
            json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(EncryptedCustomProfile.serializer()),
                raw,
            )
        }.getOrDefault(emptyList())
    }

    private fun decodeCustomProfiles(prefs: Preferences): List<CustomProfile> {
        return decodeEncryptedProfiles(prefs).mapNotNull { item ->
            runCatching {
                CustomProfile(
                    id = item.id,
                    name = item.name,
                    rawConf = cryptoBox.decrypt(item.encryptedRawConf),
                    createdAtMs = item.createdAtMs,
                )
            }.onFailure { err ->
                recordDecryptFailure("Özel profil '${item.name}'", err)
            }.getOrNull()
        }
    }

    private fun decodeNetworkMemory(prefs: Preferences): Map<String, WorkingEndpointRecord> {
        val raw = prefs[KEY_NETWORK_MEMORY] ?: return emptyMap()
        return runCatching {
            json.decodeFromString(
                MapSerializer(String.serializer(), WorkingEndpointRecord.serializer()),
                raw,
            )
        }.getOrDefault(emptyMap())
    }

    companion object {
        private val KEY_SETTINGS = stringPreferencesKey("settings_json")
        private val KEY_WARP_IDENTITY_ENC = stringPreferencesKey("warp_identity_enc")
        private val KEY_PC_WARP_IDENTITY_ENC = stringPreferencesKey("pc_warp_identity_enc")
        private val KEY_CUSTOM_PROFILES_ENC = stringPreferencesKey("custom_profiles_enc")
        private val KEY_NETWORK_MEMORY = stringPreferencesKey("network_memory_json")
    }
}
