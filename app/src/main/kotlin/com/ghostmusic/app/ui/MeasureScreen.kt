package com.ghostmusic.app.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ghostmusic.app.BuildConfig
import com.ghostmusic.app.GhostApplication
import com.ghostmusic.app.measure.TestRunner
import com.ghostmusic.app.session.AudioNoteSink
import com.ghostmusic.app.session.TrackingSession
import com.ghostmusic.app.stage.StageView
import com.ghostmusic.piano.PianoPlayer
import kotlinx.coroutines.delay
import java.io.File

/** Yalnızca debug/measure sürümlerinde görünür: canlı ölçümler ve cihaz testleri. */
@Composable
fun MeasureScreen(app: GhostApplication, onBack: () -> Unit) {
    if (!BuildConfig.MEASUREMENT_TOOLS) return
    WithCameraPermission(onBack) { MeasureContent(app, onBack) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeasureContent(app: GhostApplication, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val settings by app.settings.settings.collectAsStateWithLifecycle(null)
    val s = settings ?: return
    val session = remember { TrackingSession(ctx) }
    val sink = remember { AudioNoteSink(app.audio) }
    val player = remember { PianoPlayer(sink, s.playerConfig()) }
    val runner = remember { TestRunner(app.audio) }
    var live by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var results by remember { mutableStateOf("") }

    DisposableEffect(owner) {
        sink.listener = runner
        session.consumer = { f -> player.process(f) }
        session.start(owner)
        app.audio.start()
        onDispose {
            player.stopAll(System.nanoTime())
            app.audio.stop()
            session.close()
        }
    }
    LaunchedEffect(s) {
        player.setConfig(s.playerConfig())
        app.audio.setVolume(s.volume)
    }
    LaunchedEffect(Unit) {
        while (true) {
            runner.tick()
            val st = app.audio.stats()
            live = buildString {
                appendLine("Cihaz: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
                appendLine("Kamera ${"%.1f".format(session.cameraFps)} fps (aralık ${session.cameraFpsRange}) · takip ${"%.1f".format(session.trackFps)} fps (${session.delegateName}) · çıkarım+bekleme ${"%.1f".format(session.inferenceMs)} ms · atlanan kare ${session.droppedFrames}")
                if (session.unreliableClock) appendLine("UYARI: kamera zaman damgası güvenilmez; gecikme olduğundan az ölçülebilir")
                appendLine("Ses: ${st.sampleRate} Hz · burst ${st.burstFrames} · tampon ${st.bufferFrames} kare · Oboe çıkış gecikmesi ${"%.1f".format(st.outputLatencyMs)} ms")
                appendLine("Ses sayısı ${st.activeVoices} (en çok ${st.peakVoices}, sınır ${st.effectiveMaxVoices}) · basılı ${st.heldVoices} · ses iş parçacığı yükü %${(st.loadEma * 100).toInt()} (en çok %${(st.loadMax * 100).toInt()})")
                appendLine("xrun ${st.xruns} · tampon açlığı ${st.starvations} · aşırı yük bloğu ${st.overloadBlocks} · çalınan basılı ses ${st.heldVoicesStolen} · düşen olay ${st.droppedEvents} · akış yeniden açılma ${st.reopenCount}")
                appendLine("T7a motor (aynı kare, şimdiye kadarki en büyük): ${"%.2f".format(st.maxSameFrameSpreadMs)} ms · RAM'deki örnekler ${st.residentBytes / 1048576} MB")
                append(runner.latencySummary())
            }
            status = runner.status
            results = runner.results.joinToString("\n")
            delay(100)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    StageView(c).also { v ->
                        v.session = session
                        v.player = player
                        session.onUpdate = { v.postInvalidateOnAnimation() }
                    }
                },
                update = { v -> v.showCamera = s.showCamera; v.effects = s.effects },
            )
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack) { Text("‹ Geri") }
                Text("Ölçüm ve testler", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = GhostCyan)
            }
            Text(live, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { runner.startFalseTrigger("T1 hareketsiz açık el") }) { Text("T1 · 3 dk") }
                OutlinedButton(onClick = { runner.startFalseTrigger("T2 yatay/dikey hareket") }) { Text("T2 hareket") }
                OutlinedButton(onClick = { runner.startFalseTrigger("T2 kadraja girip çıkma") }) { Text("T2 kadraj") }
                OutlinedButton(onClick = { runner.startFalseTrigger("T2 konuşurken el hareketi") }) { Text("T2 konuşma") }
                OutlinedButton(onClick = { runner.startLeakage(50) }) { Text("T4 · 10×50") }
                OutlinedButton(onClick = { runner.startLeakage(10) }) { Text("T4 hızlı · 10×10") }
                OutlinedButton(onClick = { runner.startTenFinger(100) }) { Text("T6/T7 · 100") }
                OutlinedButton(onClick = { runner.cancel() }) { Text("İptal") }
                OutlinedButton(onClick = {
                    val f = runner.exportCsv(File(ctx.cacheDir, "measure"), "Ghost-Music ${BuildConfig.VERSION_NAME} ${Build.MODEL}")
                    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                    val i = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.startActivity(Intent.createChooser(i, "Ölçüm CSV"))
                }) { Text("CSV paylaş") }
            }
            if (status.isNotEmpty()) Text(status, fontSize = 15.sp, color = GhostMagenta)
            if (results.isNotEmpty()) Text(results, fontSize = 12.sp, color = Color.White)
            Text(
                "T3, T5, T9, T10, T11 ve T13 bu sürümde otomatik değildir; ekran ve yukarıdaki canlı değerlerle elle izlenir.",
                fontSize = 11.sp, color = Color.Gray,
            )
        }
    }
}
