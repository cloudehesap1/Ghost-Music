package com.ghostmusic.app.session

import com.ghostmusic.airstring.StringSink
import com.ghostmusic.audio.PianoAudioEngine

/** Hava gitarı tel olaylarını ses motoruna iletir. */
class AudioStringSink(private val engine: PianoAudioEngine) : StringSink {
    override fun pluck(stringId: Int, hz: Float, amp: Int, pan: Float, captureNs: Long, frameId: Long) {
        engine.pluck(stringId, hz, amp, pan)
    }

    override fun damp(stringId: Int) = engine.damp(stringId)
}
