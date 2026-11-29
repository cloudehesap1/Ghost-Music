package com.ghostmusic.app.session

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import com.ghostmusic.camera.CameraController
import com.ghostmusic.camera.FrameConverter
import com.ghostmusic.handtracking.HandFrame
import com.ghostmusic.handtracking.HandTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Kamera + kare dönüştürme + el takibi. Sonuçlar [consumer]'a el takibi sonuç iş parçacığında verilir.
 * Enstrüman değişse bile bu oturum yeniden başlatılmaz; yalnızca consumer değişir.
 */
class TrackingSession(context: Context) {
    @Volatile var consumer: ((HandFrame) -> Unit)? = null
    @Volatile var onUpdate: (() -> Unit)? = null

    val converter = FrameConverter()
    val lastFrame = AtomicReference<HandFrame?>(null)
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    val cameraFrames = AtomicLong(0)
    val trackedFrames = AtomicLong(0)
    @Volatile var cameraFps = 0f
        private set
    @Volatile var trackFps = 0f
        private set
    @Volatile var unreliableClock = false
        private set
    private var fpsWindowStart = System.nanoTime()
    private var fpsCam = 0L
    private var fpsTrack = 0L

    private val tracker = HandTracker(
        context.applicationContext,
        onFrame = { f ->
            trackedFrames.incrementAndGet()
            lastFrame.set(f)
            consumer?.invoke(f)
            onUpdate?.invoke()
        },
        onError = { _error.value = it },
    )

    private val camera = CameraController(
        context.applicationContext,
        onFrame = { image ->
            val c = converter.convert(image)
            if (c != null) {
                cameraFrames.incrementAndGet()
                if (!c.clockReliable) unreliableClock = true
                tracker.submit(c.bitmap, c.frameId, c.captureNs, c.arrivalNs, c.clockReliable)
                updateFps()
                onUpdate?.invoke()
            }
        },
        onError = { _error.value = it },
    )

    val delegateName: String get() = tracker.delegateName
    val cameraFpsRange: String get() = camera.selectedFps
    val inferenceMs: Float get() = tracker.lastInferenceMs
    val droppedFrames: Long get() = tracker.droppedFrames.get()

    private fun updateFps() {
        val now = System.nanoTime()
        val dt = now - fpsWindowStart
        if (dt >= 1_000_000_000L) {
            val cam = cameraFrames.get()
            val tr = trackedFrames.get()
            cameraFps = (cam - fpsCam) * 1e9f / dt
            trackFps = (tr - fpsTrack) * 1e9f / dt
            fpsCam = cam
            fpsTrack = tr
            fpsWindowStart = now
        }
    }

    fun start(owner: LifecycleOwner) = camera.start(owner)

    fun close() {
        consumer = null
        onUpdate = null
        camera.shutdown()
        tracker.close()
        converter.clear()
    }
}
