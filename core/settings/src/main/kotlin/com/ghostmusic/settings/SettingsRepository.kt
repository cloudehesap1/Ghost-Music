package com.ghostmusic.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class HandMode { ONE_HAND, TWO_HANDS }

/** Ayarlarda yalnızca gerçekten çalışan enstrümanlar listelenir. */
enum class Instrument(val displayName: String) {
    /** 10 parmak = 10 nota (piyano kayıtları). */
    PIANO("Parmak notaları"),
    /** İki elle tel ger, parmak ucuyla çal (tel sentezi). */
    AIR_GUITAR("Hava gitarı"),
    /** Baş + işaret parmağıyla havada çizim (ses yok). */
    AIR_DRAW("Havada çizim"),
}

data class AppSettings(
    val instrument: Instrument = Instrument.PIANO,
    val volume: Float = 0.8f,
    /** 0 = az hassas (yanlış notaya dayanıklı), 1 = çok hassas (hafif hareketle çalar). */
    val sensitivity: Float = 0.5f,
    val handMode: HandMode = HandMode.TWO_HANDS,
    val showCamera: Boolean = true,
    val effects: Boolean = true,
    /** Kalibrasyon profili (instruments/piano CalibrationProfile.serialize biçimi); boş = kalibre edilmedi. */
    val calibration: String = "",
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ghost_settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val instrument = stringPreferencesKey("instrument")
        val volume = floatPreferencesKey("volume")
        val sensitivity = floatPreferencesKey("sensitivity")
        val handMode = stringPreferencesKey("hand_mode")
        val showCamera = booleanPreferencesKey("show_camera")
        val effects = booleanPreferencesKey("effects")
        val calibration = stringPreferencesKey("calibration_v1")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            instrument = p[Keys.instrument]?.let { v -> Instrument.entries.firstOrNull { it.name == v } } ?: d.instrument,
            volume = p[Keys.volume] ?: d.volume,
            sensitivity = p[Keys.sensitivity] ?: d.sensitivity,
            handMode = p[Keys.handMode]?.let { v -> HandMode.entries.firstOrNull { it.name == v } } ?: d.handMode,
            showCamera = p[Keys.showCamera] ?: d.showCamera,
            effects = p[Keys.effects] ?: d.effects,
            calibration = p[Keys.calibration] ?: d.calibration,
        )
    }

    suspend fun setInstrument(v: Instrument) {
        context.dataStore.edit { it[Keys.instrument] = v.name }
    }
    suspend fun setVolume(v: Float) {
        context.dataStore.edit { it[Keys.volume] = v.coerceIn(0f, 1f) }
    }
    suspend fun setSensitivity(v: Float) {
        context.dataStore.edit { it[Keys.sensitivity] = v.coerceIn(0f, 1f) }
    }
    suspend fun setHandMode(v: HandMode) {
        context.dataStore.edit { it[Keys.handMode] = v.name }
    }
    suspend fun setShowCamera(v: Boolean) {
        context.dataStore.edit { it[Keys.showCamera] = v }
    }
    suspend fun setEffects(v: Boolean) {
        context.dataStore.edit { it[Keys.effects] = v }
    }
    suspend fun setCalibration(v: String) {
        context.dataStore.edit { it[Keys.calibration] = v }
    }
}
