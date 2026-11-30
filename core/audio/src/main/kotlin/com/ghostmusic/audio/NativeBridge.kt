package com.ghostmusic.audio

import android.content.res.AssetManager

/** C++ ses motoruna JNI köprüsü. Doğrudan kullanmayın; [PianoAudioEngine] kullanın. */
internal object NativeBridge {
    init {
        System.loadLibrary("ghostaudio")
    }

    @JvmStatic external fun nativeCreate(): Long
    @JvmStatic external fun nativeLoad(handle: Long, assets: AssetManager, dir: String): Boolean
    @JvmStatic external fun nativeError(handle: Long): String
    @JvmStatic external fun nativeStart(handle: Long): Boolean
    @JvmStatic external fun nativeStop(handle: Long)
    @JvmStatic external fun nativeNoteOn(handle: Long, finger: Int, midi: Int, vel: Int, captureNs: Long, frameId: Long): Boolean
    @JvmStatic external fun nativeNoteOff(handle: Long, finger: Int, captureNs: Long, frameId: Long): Boolean
    @JvmStatic external fun nativeAllOff(handle: Long)
    @JvmStatic external fun nativePluck(handle: Long, stringId: Int, hz: Float, amp: Int, pan: Int): Boolean
    @JvmStatic external fun nativeDamp(handle: Long, stringId: Int)
    @JvmStatic external fun nativeSetParam(handle: Long, id: Int, value: Float)
    @JvmStatic external fun nativeStats(handle: Long, out: LongArray)
    @JvmStatic external fun nativeOnsets(handle: Long, sinceSeq: Int, out: LongArray): Int
    @JvmStatic external fun nativeDestroy(handle: Long)
}
