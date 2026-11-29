package com.ghostmusic.app.session

import com.ghostmusic.audio.PianoAudioEngine
import com.ghostmusic.piano.NoteSink

/** Parmak olaylarını ses motoruna iletir; isteğe bağlı olarak bir dinleyiciye de kopyalar (ölçüm ekranı). */
class AudioNoteSink(private val engine: PianoAudioEngine) : NoteSink {
    interface Listener {
        fun onNoteOn(finger: Int, midi: Int, velocity: Int, captureNs: Long, frameId: Long)
        fun onNoteOff(finger: Int, captureNs: Long, frameId: Long)
    }

    @Volatile var listener: Listener? = null

    override fun noteOn(finger: Int, midi: Int, velocity: Int, captureNs: Long, frameId: Long) {
        engine.noteOn(finger, midi, velocity, captureNs, frameId)
        listener?.onNoteOn(finger, midi, velocity, captureNs, frameId)
    }

    override fun noteOff(finger: Int, captureNs: Long, frameId: Long) {
        engine.noteOff(finger, captureNs, frameId)
        listener?.onNoteOff(finger, captureNs, frameId)
    }

    override fun allOff() = engine.allNotesOff()
}
