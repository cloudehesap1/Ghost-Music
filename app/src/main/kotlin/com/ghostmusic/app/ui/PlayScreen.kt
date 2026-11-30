package com.ghostmusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ghostmusic.app.BuildConfig
import com.ghostmusic.app.GhostApplication
import com.ghostmusic.app.session.AudioNoteSink
import com.ghostmusic.app.session.TrackingSession
import com.ghostmusic.app.stage.StageView
import com.ghostmusic.piano.PianoPlayer
import com.ghostmusic.settings.AppSettings
import com.ghostmusic.settings.HandMode
import kotlinx.coroutines.delay

@Composable
fun PlayScreen(app: GhostApplication, onBack: () -> Unit, onCalibrate: () -> Unit) {
    WithCameraPermission(onBack) { PlayContent(app, onBack, onCalibrate) }
}

@Composable
private fun PlayContent(app: GhostApplication, onBack: () -> Unit, onCalibrate: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val settings by app.settings.settings.collectAsStateWithLifecycle(null)
    val s = settings ?: return
    val session = remember { TrackingSession(ctx) }
    val sink = remember { AudioNoteSink(app.audio) }
    val player = remember { PianoPlayer(sink, s.playerConfig()) }
    val err by session.error.collectAsStateWithLifecycle()

    DisposableEffect(owner) {
        session.consumer = { f -> player.process(f) }
        session.start(owner)
        app.audio.start()
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> app.audio.start()
                Lifecycle.Event.ON_STOP -> {
                    player.stopAll(System.nanoTime())
                    app.audio.stop()
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            player.stopAll(System.nanoTime())
            app.audio.stop()
            session.close()
        }
    }
    LaunchedEffect(s) {
        player.setConfig(s.playerConfig())
        app.audio.setVolume(s.volume)
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                StageView(c).also { v ->
                    v.session = session
                    v.player = player
                    session.onUpdate = { v.postInvalidateOnAnimation() }
                }
            },
            update = { v ->
                v.showCamera = s.showCamera
                v.effects = s.effects
                v.mode = StageView.Mode.PLAY
            },
        )
        TopBar(app, session, s, err, onBack, onCalibrate)
    }
}

@Composable
private fun TopBar(
    app: GhostApplication,
    session: TrackingSession,
    s: AppSettings,
    err: String?,
    onBack: () -> Unit,
    onCalibrate: () -> Unit,
) {
    var info by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val hands = session.lastFrame.get()?.hands?.size ?: 0
            val st = app.audio.stats()
            info = buildString {
                append("El: $hands · Kamera ${session.cameraFps.toInt()} fps · Takip ${session.trackFps.toInt()} fps (${session.delegateName})")
                if (BuildConfig.MEASUREMENT_TOOLS) {
                    append(" · Ses ${st.activeVoices}/${st.effectiveMaxVoices} · Tampon ${st.bufferFrames} kare")
                    append(" · Yük %${(st.loadEma * 100).toInt()} · Açlık ${st.starvations} · xrun ${st.xruns}")
                }
            }
            delay(500)
        }
    }
    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onBack) { Text("‹ Geri") }
            Chip(if (s.handMode == HandMode.TWO_HANDS) "Çift el · 10 parmak · 10 nota" else "Tek el · 5 parmak · 5 nota")
            if (s.calibration.isEmpty()) {
                OutlinedButton(onClick = onCalibrate) { Text("Kalibrasyon önerilir") }
            }
        }
        Chip(info)
        if (err != null) Chip("Hata: $err", Color(0xAAFF4FD8))
    }
}

@Composable
fun Chip(text: String, bg: Color = Color(0x99000000)) {
    Text(
        text,
        fontSize = 12.sp,
        modifier = Modifier.background(bg, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}
