package com.ghostmusic.handtracking

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.ghostmusic.camera.PooledBitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * MediaPipe Hand Landmarker sarmalayıcısı (LIVE_STREAM modu, en fazla 2 el).
 * Aynı anda yalnızca bir kare işlenir; yeni kare, önceki sonuç gelene kadar gönderilmez
 * (kuyruk birikip gecikme büyümesin diye).
 */
class HandTracker(
    private val context: Context,
    private val onFrame: (HandFrame) -> Unit,
    private val onError: (String) -> Unit,
) : Closeable {

    private class Pending(
        val frameId: Long,
        val captureNs: Long,
        val arrivalNs: Long,
        val width: Int,
        val height: Int,
        val reliable: Boolean,
        val bitmap: PooledBitmap,
    )

    @Volatile private var landmarker: HandLandmarker? = null
    @Volatile var delegateName: String = "-"
        private set
    private val inFlight = AtomicBoolean(false)
    private val pending = ConcurrentHashMap<Long, Pending>()
    private val lastTs = AtomicLong(0)
    @Volatile private var closed = false
    @Volatile var minDetectionConfidence = 0.5f
    // Parmaklar avuca kapanırken el görüntüsü değişir; takibin kopmaması için varlık/takip eşikleri düşük tutulur.
    @Volatile var minPresenceConfidence = 0.3f
    @Volatile var minTrackingConfidence = 0.3f

    val droppedFrames = AtomicLong(0)
    val processedFrames = AtomicLong(0)
    @Volatile var lastInferenceMs = 0f
        private set

    init {
        if (!create(Delegate.GPU)) {
            if (!create(Delegate.CPU)) onError("El takip modeli başlatılamadı")
        }
    }

    private fun create(delegate: Delegate): Boolean = try {
        val base = BaseOptions.builder()
            .setModelAssetPath(MODEL_ASSET)
            .setDelegate(delegate)
            .build()
        val opts = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(2)
            .setMinHandDetectionConfidence(minDetectionConfidence)
            .setMinHandPresenceConfidence(minPresenceConfidence)
            .setMinTrackingConfidence(minTrackingConfidence)
            .setResultListener { result: HandLandmarkerResult, input: MPImage -> handleResult(result, input) }
            .setErrorListener { e: RuntimeException -> handleError(e, delegate) }
            .build()
        landmarker?.close()
        landmarker = HandLandmarker.createFromOptions(context, opts)
        delegateName = if (delegate == Delegate.GPU) "GPU" else "CPU"
        true
    } catch (t: Throwable) {
        Log.w(TAG, "HandLandmarker ${delegate.name} başlatılamadı", t)
        false
    }

    private fun handleError(e: RuntimeException, delegate: Delegate) {
        Log.w(TAG, "MediaPipe hatası (${delegate.name})", e)
        inFlight.set(false)
        pending.values.forEach { it.bitmap.release() }
        pending.clear()
        if (delegate == Delegate.GPU && !closed) {
            // GPU çalışmıyorsa işlemciye geç
            if (!create(Delegate.CPU)) onError("El takibi durdu: ${e.message}")
        } else {
            onError("El takibi hatası: ${e.message}")
        }
    }

    /**
     * Kareyi gönderir. Bitmap'in bir referansı alınır ve sonuç gelince bırakılır.
     * Önceki kare hâlâ işleniyorsa false döner (kare atlanır).
     */
    fun submit(frame: PooledBitmap, frameId: Long, captureNs: Long, arrivalNs: Long, reliable: Boolean): Boolean {
        val lm = landmarker ?: return false
        if (closed || !inFlight.compareAndSet(false, true)) {
            droppedFrames.incrementAndGet()
            return false
        }
        if (!frame.tryRetain()) {
            inFlight.set(false)
            return false
        }
        // MediaPipe zaman damgası (ms) kesin artan olmalı.
        var ts = SystemClock.uptimeMillis()
        val prev = lastTs.get()
        if (ts <= prev) ts = prev + 1
        lastTs.set(ts)
        pending[ts] = Pending(frameId, captureNs, arrivalNs, frame.bitmap.width, frame.bitmap.height, reliable, frame)
        return try {
            lm.detectAsync(BitmapImageBuilder(frame.bitmap).build(), ts)
            true
        } catch (t: Throwable) {
            pending.remove(ts)?.bitmap?.release()
            inFlight.set(false)
            Log.w(TAG, "detectAsync başarısız", t)
            false
        }
    }

    private fun handleResult(result: HandLandmarkerResult, @Suppress("UNUSED_PARAMETER") input: MPImage) {
        val now = System.nanoTime()
        val p = pending.remove(result.timestampMs())
        inFlight.set(false)
        if (p == null) return
        p.bitmap.release()
        processedFrames.incrementAndGet()
        lastInferenceMs = (now - p.arrivalNs) / 1e6f
        val lms = result.landmarks()
        val worlds = result.worldLandmarks()
        val hands = ArrayList<TrackedHand>(lms.size)
        for (i in lms.indices) {
            val img = FloatArray(42)
            val lm = lms[i]
            for (k in 0 until minOf(21, lm.size)) {
                img[k * 2] = lm[k].x()
                img[k * 2 + 1] = lm[k].y()
            }
            val wd = FloatArray(63)
            if (i < worlds.size) {
                val w = worlds[i]
                for (k in 0 until minOf(21, w.size)) {
                    wd[k * 3] = w[k].x()
                    wd[k * 3 + 1] = w[k].y()
                    wd[k * 3 + 2] = w[k].z()
                }
            }
            var side = HandSide.RIGHT
            var score = 0f
            val hd = result.handednesses()
            if (i < hd.size && hd[i].isNotEmpty()) {
                val c = hd[i][0]
                // Girdi aynalanmış (selfie) görüntü olduğundan MediaPipe etiketi kullanıcının gerçek elini verir.
                side = if (c.categoryName().equals("Left", ignoreCase = true)) HandSide.LEFT else HandSide.RIGHT
                score = c.score()
            }
            hands.add(TrackedHand(side, score, img, wd))
        }
        onFrame(HandFrame(p.frameId, p.captureNs, p.arrivalNs, now, hands, p.width, p.height, p.reliable))
    }

    override fun close() {
        closed = true
        landmarker?.close()
        landmarker = null
        pending.values.forEach { it.bitmap.release() }
        pending.clear()
    }

    companion object {
        const val MODEL_ASSET = "hand_landmarker.task"
        private const val TAG = "HandTracker"
    }
}
