package app.perde.vpn.core.data

import android.content.Context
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.perdeDataStore by preferencesDataStore(name = "perde_prefs_v1")

interface PerdeStore {
    val settingsFlow: Flow<AppSettings>
    val warpIdentityFlow: Flow<WarpIdentity?>
    val pcWarpIdentityFlow: Flow<WarpIdentity?>
    val customProfilesFlow: Flow<List<CustomProfile>>
    val networkMemoryFlow: Flow<Map<String, WorkingEndpointRecord>>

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
}

@Serializable
private data class EncryptedCustomProfile(
    val id: String,
    val name: String,
    val encryptedRawConf: String,
    val createdAtMs: Long,
)

class PerdeRepository(
    private val context: Context,
    private val cryptoBox: CryptoBox,
) : PerdeStore {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val settingsFlow: Flow<AppSettings> = context.perdeDataStore.data.map { prefs ->
        decodeSettings(prefs)
    }

    override val warpIdentityFlow: Flow<WarpIdentity?> = context.perdeDataStore.data.map { prefs ->
        decodeIdentityByKey(prefs, KEY_WARP_IDENTITY_ENC)
    }

    override val pcWarpIdentityFlow: Flow<WarpIdentity?> = context.perdeDataStore.data.map { prefs ->
        decodeIdentityByKey(prefs, KEY_PC_WARP_IDENTITY_ENC)
    }

    override val customProfilesFlow: Flow<List<CustomProfile>> = context.perdeDataStore.data.map { prefs ->
        decodeCustomProfiles(prefs)
    }

    override val networkMemoryFlow: Flow<Map<String, WorkingEndpointRecord>> =
        context.perdeDataStore.data.map { prefs ->
            decodeNetworkMemory(prefs)
        }

    override suspend fun getSettings(): AppSettings = settingsFlow.first()

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.perdeDataStore.edit { prefs ->
            val current = decodeSettings(prefs)
            val updated = transform(current)
            prefs[KEY_SETTINGS] = json.encodeToString(AppSettings.serializer(), updated)
        }
    }

    override suspend fun getWarpIdentity(): WarpIdentity? = warpIdentityFlow.first()

    override suspend fun saveWarpIdentity(identity: WarpIdentity) {
        val raw = json.encodeToString(WarpIdentity.serializer(), identity)
        val encrypted = cryptoBox.encrypt(raw)
        context.perdeDataStore.edit { prefs ->
            prefs[KEY_WARP_IDENTITY_ENC] = encrypted
        }
    }

    override suspend fun clearWarpIdentity() {
        context.perdeDataStore.edit { prefs ->
            prefs.remove(KEY_WARP_IDENTITY_ENC)
        }
    }

    override suspend fun getPcWarpIdentity(): WarpIdentity? = pcWarpIdentityFlow.first()

    override suspend fun savePcWarpIdentity(identity: WarpIdentity) {
        val raw = json.encodeToString(WarpIdentity.serializer(), identity)
        val encrypted = cryptoBox.encrypt(raw)
        context.perdeDataStore.edit { prefs ->
            prefs[KEY_PC_WARP_IDENTITY_ENC] = encrypted
        }
    }

    override suspend fun clearPcWarpIdentity() {
        context.perdeDataStore.edit { prefs ->
            prefs.remove(KEY_PC_WARP_IDENTITY_ENC)
        }
    }

    override suspend fun getCustomProfiles(): List<CustomProfile> = customProfilesFlow.first()

    override suspend fun upsertCustomProfile(profile: CustomProfile) {
        context.perdeDataStore.edit { prefs ->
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
        context.perdeDataStore.edit { prefs ->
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
        context.perdeDataStore.edit { prefs ->
            val map = decodeNetworkMemory(prefs).toMutableMap()
            map[networkKey] = record
            prefs[KEY_NETWORK_MEMORY] = json.encodeToString(
                MapSerializer(String.serializer(), WorkingEndpointRecord.serializer()),
                map,
            )
        }
    }

    override suspend fun clearNetworkMemory() {
        context.perdeDataStore.edit { prefs ->
            prefs.remove(KEY_NETWORK_MEMORY)
        }
    }

    private fun decodeSettings(prefs: Preferences): AppSettings {
        val raw = prefs[KEY_SETTINGS] ?: return AppSettings()
        return runCatching { json.decodeFromString(AppSettings.serializer(), raw) }
            .getOrDefault(AppSettings())
    }

    private fun decodeIdentityByKey(
        prefs: Preferences,
        key: Preferences.Key<String>,
    ): WarpIdentity? {
        val enc = prefs[key] ?: return null
        return runCatching {
            val decrypted = cryptoBox.decrypt(enc)
            json.decodeFromString(WarpIdentity.serializer(), decrypted)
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
