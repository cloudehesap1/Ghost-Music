package com.ghostmusic.camera

import android.graphics.Bitmap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Referans sayımlı bitmap. Kamera dönüştürücüsü, ekran ve MediaPipe aynı bitmap'i paylaşır;
 * sayaç sıfıra düşmeden bitmap'in üzerine yeni kare yazılmaz.
 */
class PooledBitmap(val bitmap: Bitmap) {
    private val refs = AtomicInteger(0)
    fun tryRetain(): Boolean {
        while (true) {
            val r = refs.get()
            if (r < 0) return false
            if (refs.compareAndSet(r, r + 1)) return true
        }
    }
    fun release() {
        refs.decrementAndGet()
    }
    /** Yalnızca kimse kullanmıyorsa yazma için kilitler. */
    fun tryLockForWrite(): Boolean = refs.compareAndSet(0, -1)
    fun unlockAfterWrite() {
        refs.set(0)
    }
}
