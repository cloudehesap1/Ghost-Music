package com.ghostmusic.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference

/**
 * Kamera karesini (RGBA_8888) döndürüp yatay aynalayarak yeniden kullanılan bir bitmap havuzuna yazar.
 * Çıkan görüntü kullanıcının aynada gördüğü gibidir: hem ekranda gösterilir hem el takibine verilir.
 * Her karede yeni bitmap AYIRMAZ.
 */
class FrameConverter(poolSize: Int = 4) {
    private var src: Bitmap? = null
    private var packed: ByteBuffer? = null
    private val pool = ArrayList<PooledBitmap>(poolSize)
    private val poolSize = poolSize
    private val matrix = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private var frameCounter = 0L

    /** Ekranda gösterilecek en son kare (bir referans tutulur). */
    val latest = AtomicReference<PooledBitmap?>(null)

    class Converted(
        val bitmap: PooledBitmap,
        val frameId: Long,
        val captureNs: Long,
        val arrivalNs: Long,
        val clockReliable: Boolean,
    )

    fun convert(image: ImageProxy): Converted? {
        val arrival = System.nanoTime()
        val w = image.width
        val h = image.height
        val rot = image.imageInfo.rotationDegrees
        val s = src?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { src = it }
        val plane = image.planes[0]
        val buf = plane.buffer
        buf.rewind()
        if (plane.rowStride == w * 4 && plane.pixelStride == 4) {
            s.copyPixelsFromBuffer(buf)
        } else {
            val need = w * h * 4
            val p = packed?.takeIf { it.capacity() >= need } ?: ByteBuffer.allocateDirect(need).also { packed = it }
            p.clear()
            val row = ByteArray(w * 4)
            for (y in 0 until h) {
                buf.position(y * plane.rowStride)
                buf.get(row, 0, w * 4)
                p.put(row)
            }
            p.flip()
            s.copyPixelsFromBuffer(p)
        }
        val outW = if (rot == 90 || rot == 270) h else w
        val outH = if (rot == 90 || rot == 270) w else h
        val target = acquire(outW, outH) ?: return null
        matrix.reset()
        matrix.postRotate(rot.toFloat())
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        matrix.mapRect(rect)
        matrix.postTranslate(-rect.left, -rect.top)
        // yatay ayna
        matrix.postScale(-1f, 1f)
        matrix.postTranslate(outW.toFloat(), 0f)
        Canvas(target.bitmap).drawBitmap(s, matrix, paint)
        target.unlockAfterWrite()
        // ekran için yayınla
        target.tryRetain()
        latest.getAndSet(target)?.release()
        val (captureNs, reliable) = toMonotonic(image.imageInfo.timestamp, arrival)
        return Converted(target, ++frameCounter, captureNs, arrival, reliable)
    }

    private fun acquire(w: Int, h: Int): PooledBitmap? {
        for (pb in pool) {
            if (pb.bitmap.width == w && pb.bitmap.height == h && pb.tryLockForWrite()) return pb
        }
        if (pool.size < poolSize) {
            val pb = PooledBitmap(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888))
            pb.tryLockForWrite()
            pool.add(pb)
            return pb
        }
        // boyut değişmişse kullanılmayan eskisini değiştir
        for (i in pool.indices) {
            val pb = pool[i]
            if (pb.tryLockForWrite()) {
                val n = PooledBitmap(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888))
                n.tryLockForWrite()
                pool[i] = n
                return n
            }
        }
        return null
    }

    /**
     * Kamera zaman damgası bazı cihazlarda CLOCK_BOOTTIME (elapsedRealtimeNanos), bazılarında CLOCK_MONOTONIC.
     * Hangisi olduğunu kare geliş anına olan farka bakarak seçer ve System.nanoTime tabanına çevirir.
     */
    private fun toMonotonic(ts: Long, arrivalMono: Long): Pair<Long, Boolean> {
        val boot = SystemClock.elapsedRealtimeNanos()
        val mono = System.nanoTime()
        val dMono = mono - ts
        val dBoot = boot - ts
        val limit = 500_000_000L
        return when {
            dMono in 0..limit -> ts to true
            dBoot in 0..limit -> (ts - (boot - mono)) to true
            else -> arrivalMono to false  // güvenilmez: geliş anı kullanılır (gecikme olduğundan az ölçülür)
        }
    }

    fun clear() {
        latest.getAndSet(null)?.release()
    }
}
