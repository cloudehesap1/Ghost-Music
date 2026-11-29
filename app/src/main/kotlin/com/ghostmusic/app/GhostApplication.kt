package com.ghostmusic.app

import android.app.Application
import com.ghostmusic.audio.PianoAudioEngine
import com.ghostmusic.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface AudioState {
    data object Loading : AudioState
    data class Ready(val loadMs: Long) : AudioState
    data class Failed(val message: String) : AudioState
}

class GhostApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: SettingsRepository
        private set
    val audio = PianoAudioEngine()
    private val _audioState = MutableStateFlow<AudioState>(AudioState.Loading)
    val audioState: StateFlow<AudioState> = _audioState

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        // Piyano örneklerinin başlangıçlarını (≈28 MB) uygulama açılırken arka planda belleğe çöz.
        appScope.launch(Dispatchers.IO) {
            val t0 = System.nanoTime()
            val ok = try {
                audio.load(assets, "piano")
            } catch (t: Throwable) {
                false
            }
            _audioState.value = if (ok) {
                AudioState.Ready((System.nanoTime() - t0) / 1_000_000)
            } else {
                AudioState.Failed(audio.loadError ?: "bilinmeyen hata")
            }
        }
    }
}
