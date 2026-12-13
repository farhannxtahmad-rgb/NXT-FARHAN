package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.DevicePreferencesState
import com.example.model.PairedDeviceRecord
import com.example.model.SyncSettings
import com.example.model.TransportMode
import com.example.model.VolumeState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "fam_sound_prefs")

class PreferencesRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val TARGET_BUFFER_MS = intPreferencesKey("target_buffer_ms")
        val CALIBRATION_OFFSET_MS = intPreferencesKey("calibration_offset_ms")
        val ADAPTIVE_BUFFER = booleanPreferencesKey("adaptive_buffer")
        val DRIFT_CORRECTION = booleanPreferencesKey("drift_correction")
        val LOW_LATENCY_MODE = booleanPreferencesKey("low_latency_mode")
        val TCP_AUDIO_FALLBACK = booleanPreferencesKey("tcp_audio_fallback")

        val LAPTOP_VOLUME = floatPreferencesKey("laptop_volume")
        val ANDROID_VOLUME = floatPreferencesKey("android_volume")
        val LINK_VOLUMES = booleanPreferencesKey("link_volumes")

        val PREFERRED_TRANSPORT = stringPreferencesKey("preferred_transport")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val AUTO_PAIR_WIFI = booleanPreferencesKey("auto_pair_wifi")
        val AUTO_PAIR_USB = booleanPreferencesKey("auto_pair_usb")
        val AUTO_RUN_ON_INTERNET = booleanPreferencesKey("auto_run_on_internet")
        val KEEP_AWAKE = booleanPreferencesKey("keep_awake")
        val BATTERY_SAVER_AUDIO = booleanPreferencesKey("battery_saver_audio")
        val COMPLETED_WELCOME = booleanPreferencesKey("completed_welcome")
        val LAST_PAIRED_JSON = stringPreferencesKey("last_paired_json")
    }

    val syncSettingsFlow: Flow<SyncSettings> = context.dataStore.data.map { prefs ->
        SyncSettings(
            targetBufferMs = prefs[Keys.TARGET_BUFFER_MS] ?: 35,
            latencyCalibrationMs = prefs[Keys.CALIBRATION_OFFSET_MS] ?: 0,
            adaptiveBuffering = prefs[Keys.ADAPTIVE_BUFFER] ?: true,
            driftCorrection = prefs[Keys.DRIFT_CORRECTION] ?: true,
            lowLatencyMode = prefs[Keys.LOW_LATENCY_MODE] ?: true,
            useTcpAudioFallback = prefs[Keys.TCP_AUDIO_FALLBACK] ?: false
        )
    }

    val volumeDefaultsFlow: Flow<VolumeState> = context.dataStore.data.map { prefs ->
        VolumeState(
            laptopVolume = prefs[Keys.LAPTOP_VOLUME] ?: 0.85f,
            androidVolume = prefs[Keys.ANDROID_VOLUME] ?: 0.85f,
            linkVolumes = prefs[Keys.LINK_VOLUMES] ?: false
        )
    }

    val devicePreferencesFlow: Flow<DevicePreferencesState> = context.dataStore.data.map { prefs ->
        val transport = runCatching {
            TransportMode.valueOf(prefs[Keys.PREFERRED_TRANSPORT] ?: TransportMode.WIFI.name)
        }.getOrDefault(TransportMode.WIFI)
        val lastPaired = prefs[Keys.LAST_PAIRED_JSON]?.let { raw ->
            runCatching { json.decodeFromString<PairedDeviceRecord>(raw) }.getOrNull()
        }
        DevicePreferencesState(
            preferredTransport = transport,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            autoPairWifi = prefs[Keys.AUTO_PAIR_WIFI] ?: true,
            autoPairUsb = prefs[Keys.AUTO_PAIR_USB] ?: true,
            autoRunOnInternet = prefs[Keys.AUTO_RUN_ON_INTERNET] ?: true,
            keepScreenAwakeWhileStreaming = prefs[Keys.KEEP_AWAKE] ?: false,
            batterySaverAudioMode = prefs[Keys.BATTERY_SAVER_AUDIO] ?: false,
            hasCompletedWelcome = prefs[Keys.COMPLETED_WELCOME] ?: false,
            lastPairedDevice = lastPaired
        )
    }

    suspend fun saveSyncSettings(settings: SyncSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.TARGET_BUFFER_MS] = settings.targetBufferMs
            prefs[Keys.CALIBRATION_OFFSET_MS] = settings.latencyCalibrationMs
            prefs[Keys.ADAPTIVE_BUFFER] = settings.adaptiveBuffering
            prefs[Keys.DRIFT_CORRECTION] = settings.driftCorrection
            prefs[Keys.LOW_LATENCY_MODE] = settings.lowLatencyMode
            prefs[Keys.TCP_AUDIO_FALLBACK] = settings.useTcpAudioFallback
        }
    }

    suspend fun saveVolumes(volume: VolumeState) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAPTOP_VOLUME] = volume.laptopVolume
            prefs[Keys.ANDROID_VOLUME] = volume.androidVolume
            prefs[Keys.LINK_VOLUMES] = volume.linkVolumes
        }
    }

    suspend fun savePreferredTransport(mode: TransportMode) {
        context.dataStore.edit { prefs -> prefs[Keys.PREFERRED_TRANSPORT] = mode.name }
    }

    suspend fun saveAutoReconnect(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun saveAutoPairWifi(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.AUTO_PAIR_WIFI] = enabled }
    }

    suspend fun saveAutoPairUsb(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.AUTO_PAIR_USB] = enabled }
    }

    suspend fun saveAutoRunOnInternet(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.AUTO_RUN_ON_INTERNET] = enabled }
    }

    suspend fun saveKeepAwake(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.KEEP_AWAKE] = enabled }
    }

    suspend fun saveBatterySaverAudio(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.BATTERY_SAVER_AUDIO] = enabled }
    }

    suspend fun setWelcomeCompleted() {
        context.dataStore.edit { prefs -> prefs[Keys.COMPLETED_WELCOME] = true }
    }

    suspend fun saveLastPairedDevice(record: PairedDeviceRecord?) {
        context.dataStore.edit { prefs ->
            if (record == null) {
                prefs.remove(Keys.LAST_PAIRED_JSON)
            } else {
                prefs[Keys.LAST_PAIRED_JSON] = json.encodeToString(record)
            }
        }
    }
}
