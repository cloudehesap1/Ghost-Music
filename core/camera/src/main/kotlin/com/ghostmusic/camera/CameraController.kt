package com.ghostmusic.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Ön kamerayı açar ve her kareyi [onFrame]'e verir (analiz iş parçacığında).
 * Önizleme ayrıca açılmaz: ekranda gösterilen görüntü, el takibine verilen bitmap'in kendisidir;
 * böylece iskelet ve görüntü birebir hizalı kalır.
 */
class CameraController(
    private val context: Context,
    private val onFrame: (ImageProxy) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ghost-camera").apply { priority = Thread.MAX_PRIORITY }
    }
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null

    @SuppressLint("UnsafeOptInUsageError")
    fun start(owner: LifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val selector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    )
                    .build()
                val builder = ImageAnalysis.Builder()
                    .setResolutionSelector(selector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                // Kameranın desteklediği aralıklardan üst sınırı 30 olan en yüksek alt sınırlıyı seç (tercihen 30–30):
                // karanlıkta 15 fps'e düşüp gecikmenin artmasını önler. Desteklenmeyen aralık zorlanmaz.
                val fps = chooseFpsRange(p)
                if (fps != null) {
                    Camera2Interop.Extender(builder).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
                }
                selectedFps = fps?.toString() ?: "varsayılan"
                val a = builder.build()
                a.setAnalyzer(executor) { image ->
                    try {
                        onFrame(image)
                    } catch (t: Throwable) {
                        Log.e(TAG, "kare işleme hatası", t)
                    } finally {
                        image.close()
                    }
                }
                analysis = a
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, a)
            } catch (t: Throwable) {
                Log.e(TAG, "kamera açılamadı", t)
                onError("Ön kamera açılamadı: ${t.message}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Seçilen kamera kare hızı aralığı (ölçüm ekranı için). */
    @Volatile var selectedFps: String = "-"
        private set

    @SuppressLint("UnsafeOptInUsageError")
    private fun chooseFpsRange(p: ProcessCameraProvider): Range<Int>? = try {
        val info = CameraSelector.DEFAULT_FRONT_CAMERA.filter(p.availableCameraInfos).firstOrNull()
        val ranges = info?.let {
            Camera2CameraInfo.from(it).getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        }
        ranges?.filter { it.upper == 30 }?.maxByOrNull { it.lower }
    } catch (t: Throwable) {
        Log.w(TAG, "fps aralıkları okunamadı", t)
        null
    }

    fun stop() {
        try {
            provider?.unbindAll()
        } catch (_: Throwable) {
        }
        analysis?.clearAnalyzer()
        analysis = null
    }

    fun shutdown() {
        stop()
        executor.shutdown()
    }

    companion object {
        private const val TAG = "CameraController"
    }
}
