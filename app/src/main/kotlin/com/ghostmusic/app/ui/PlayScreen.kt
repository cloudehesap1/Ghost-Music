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
import com.ghostmusic.airdraw.AirDrawController
import com.ghostmusic.airstring.AirStringPlayer
import com.ghostmusic.app.session.AudioNoteSink
import com.ghostmusic.app.session.AudioStringSink
import com.ghostmusic.app.session.TrackingSession
import com.ghostmusic.app.stage.StageView
import com.ghostmusic.piano.PianoPlayer
import com.ghostmusic.settings.AppSettings
import com.ghostmusic.settings.HandMode
import com.ghostmusic.settings.Instrument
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
    val air = remember { AirStringPlayer(AudioStringSink(app.audio)) }
    val draw = remember { AirDrawController() }
    val mode = remember { java.util.concurrent.atomic.AtomicReference(s.instrument) }
    val err by session.error.collectAsStateWithLifecycle()

    DisposableEffect(owner) {
        // Enstrüman değişince kamera/takip yeniden başlatılmaz; yalnızca kareyi işleyen taraf değişir.
        session.consumer = { f ->
            when (mode.get()) {
                Instrument.AIR_GUITAR -> air.process(f)
                Instrument.AIR_DRAW -> draw.process(f)
                else -> player.process(f)
            }
        }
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
        val old = mode.getAndSet(s.instrument)
        if (old == Instrument.PIANO && s.instrument != Instrument.PIANO) player.stopAll(System.nanoTime())
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                StageView(c).also { v ->
                    v.session = session
                    v.player = player
                    v.airPlayer = air
                    v.drawController = draw
                    session.onUpdate = { v.postInvalidateOnAnimation() }
                }
            },
            update = { v ->
                v.showCamera = s.showCamera
                v.effects = s.effects
                v.mode = when (s.instrument) {
                    Instrument.AIR_GUITAR -> StageView.Mode.AIR_GUITAR
                    Instrument.AIR_DRAW -> StageView.Mode.AIR_DRAW
                    else -> StageView.Mode.PLAY
                }
            },
        )
        TopBar(app, session, s, err, onBack, onCalibrate, air)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TopBar(
    app: GhostApplication,
    session: TrackingSession,
    s: AppSettings,
    err: String?,
    onBack: () -> Unit,
    onCalibrate: () -> Unit,
    air: AirStringPlayer,
) {
    var info by remember { mutableStateOf("") }
    var strings by remember { mutableStateOf(0) }
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            val hands = session.lastFrame.get()?.hands?.size ?: 0
            strings = air.stringCount()
            waiting = air.visual.get()?.waitingForTouch == true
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
        androidx.compose.foundation.layout.FlowRow(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(onClick = onBack) { Text("‹ Geri") }
            if (s.instrument == Instrument.AIR_DRAW) {
                Chip("Havada çizim")
            } else if (s.instrument == Instrument.AIR_GUITAR) {
                Chip("Hava gitarı · Tel $strings/${AirStringPlayer.MAX_STRINGS}")
                OutlinedButton(onClick = { air.clear() }) { Text("Telleri sil") }
            } else {
                Chip(if (s.handMode == HandMode.TWO_HANDS) "Çift el · 10 parmak · 10 nota" else "Tek el · 5 parmak · 5 nota")
                if (s.calibration.isEmpty()) {
                    OutlinedButton(onClick = onCalibrate) { Text("Kalibrasyon önerilir") }
                }
            }
        }
        if (s.instrument == Instrument.AIR_GUITAR && waiting) {
            Chip("Tel için iki elinin parmak uçlarını birbirine değdir, sonra ellerini ayır.", Color(0xAA7A5A00))
        } else if (s.instrument == Instrument.AIR_GUITAR && strings == 0) {
            Chip("İki elde baş ve işaret parmağını birleştir, iki elin parmaklarını birbirine değdir, " +
                "ellerini ayırarak teli ger, sonra parmaklarını aç. Çalmak için parmak ucunu telin üzerinden geçir; " +
                "ne kadar hızlı geçersen o kadar güçlü çalar. Uzun tel = kalın ses.")
        }
        // Çizim modunda üst bölge araç çubuğuna ayrılır; bilgi satırı yalnızca ölçüm sürümünde ekranın altında değil, gizli.
        if (s.instrument != Instrument.AIR_DRAW) Chip(info)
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
