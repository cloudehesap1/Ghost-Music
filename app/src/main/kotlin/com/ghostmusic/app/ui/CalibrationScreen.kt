package com.ghostmusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ghostmusic.app.GhostApplication
import com.ghostmusic.app.session.TrackingSession
import com.ghostmusic.app.stage.StageView
import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.piano.CalibrationProfile
import com.ghostmusic.piano.CalibrationResult
import com.ghostmusic.piano.CalibrationSession
import com.ghostmusic.piano.HandGeometry
import com.ghostmusic.piano.HandSideAssigner
import com.ghostmusic.piano.PianoLayout
import com.ghostmusic.piano.ThresholdSolver
import com.ghostmusic.settings.HandMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val FINGER_NAMES = arrayOf("Baş", "İşaret", "Orta", "Yüzük", "Serçe")
fun fingerLabel(globalId: Int): String = (if (globalId < 5) "Sol " else "Sağ ") + FINGER_NAMES[globalId % 5]

@Composable
fun CalibrationScreen(app: GhostApplication, onBack: () -> Unit) {
    WithCameraPermission(onBack) { CalibrationContent(app, onBack) }
}

private class CalHolder(val mode: HandMode) {
    @Volatile var session: CalibrationSession? = if (mode == HandMode.TWO_HANDS) {
        CalibrationSession(mode, listOf(HandSide.LEFT, HandSide.RIGHT))
    } else null
    val assigner = HandSideAssigner()
    @Volatile var assigned: Array<com.ghostmusic.handtracking.TrackedHand?> = arrayOfNulls(2)
    @Volatile var aspect: Float = 4f / 3f
    fun restart() {
        session = if (mode == HandMode.TWO_HANDS) CalibrationSession(mode, listOf(HandSide.LEFT, HandSide.RIGHT)) else null
        assigner.reset()
    }
}

@Composable
private fun CalibrationContent(app: GhostApplication, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val settings by app.settings.settings.collectAsStateWithLifecycle(null)
    val s = settings ?: return
    val scope = rememberCoroutineScope()
    val tracking = remember { TrackingSession(ctx) }
    val holder = remember(s.handMode) { CalHolder(s.handMode) }
    var tab by remember { mutableIntStateOf(if (s.calibration.isEmpty()) 0 else 1) }
    var tick by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<CalibrationResult?>(null) }
    var stageView by remember { mutableStateOf<StageView?>(null) }

    DisposableEffect(owner, holder) {
        tracking.consumer = { f ->
            val a = holder.assigner.assign(f.hands, holder.mode)
            holder.assigned = a
            holder.aspect = f.imageWidth.toFloat() / f.imageHeight.coerceAtLeast(1)
            if (holder.session == null && holder.mode == HandMode.ONE_HAND) {
                val side = if (a[1] != null) HandSide.RIGHT else if (a[0] != null) HandSide.LEFT else null
                if (side != null) holder.session = CalibrationSession(holder.mode, listOf(side))
            }
            holder.session?.process(f, a)
        }
        tracking.start(owner)
        onDispose { tracking.close() }
    }
    LaunchedEffect(holder) {
        while (true) {
            tick++
            val cs = holder.session
            stageView?.highlightFinger = cs?.currentStep?.let { st ->
                if (st.side == null) -1 else PianoLayout.fingerId(st.side!!, st.finger)
            } ?: -1
            if (cs != null && cs.phase == CalibrationSession.Phase.DONE && result == null) {
                result = withContext(Dispatchers.Default) { cs.finish(s.sensitivity) }
            }
            delay(100)
        }
    }

    Row(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxHeight().weight(1.2f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    StageView(c).also { v ->
                        v.session = tracking
                        v.mode = StageView.Mode.SKELETON
                        tracking.onUpdate = { v.postInvalidateOnAnimation() }
                        stageView = v
                    }
                },
                update = { v -> v.showCamera = s.showCamera },
            )
        }
        Column(
            Modifier.fillMaxHeight().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack) { Text("‹ Geri") }
                FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Kalibrasyon") })
                FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("İnce ayar") })
            }
            if (tick < 0) Text("")  // 10 Hz yenileme (canlı ölçer ve adım bilgisi)
            if (tab == 0) {
                CalibrationPanel(holder, result,
                    onSave = { r ->
                        scope.launch {
                            val merged = s.profile().mergedWith(r.profile)
                            app.settings.setCalibration(merged.serialize())
                            result = null
                            tab = 1
                        }
                    },
                    onRestart = {
                        result = null
                        holder.restart()
                    })
            } else {
                FineTunePanel(app, holder, s.profile(), s.sensitivity)
            }
        }
    }
}

@Composable
private fun CalibrationPanel(
    holder: CalHolder,
    result: CalibrationResult?,
    onSave: (CalibrationResult) -> Unit,
    onRestart: () -> Unit,
) {
    val cs = holder.session
    Text("Kalibrasyon", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = GhostCyan)
    if (result != null) {
        Text("Sonuçlar (kaydedilen veri gerçek algılayıcıdan tekrar geçirildi):", fontSize = 14.sp)
        for (r in result.reports) {
            val txt = if (r.failed) "${fingerLabel(r.finger)}: yeterli vuruş algılanmadı (${r.strikes}) — başlangıç eşiği kullanılacak"
            else "${fingerLabel(r.finger)}: isabet %${(r.hitRate * 100).toInt()}, yanlış nota ${r.falseNotes}" +
                if (r.weak) " · ayrışma zayıf, el duruşunu değiştirip tekrar deneyin" else ""
            Text(txt, fontSize = 13.sp, color = if (r.failed || r.weak || r.hitRate < 0.95f) GhostMagenta else Color.White)
        }
        Text("Not: Bu oranlar kalibrasyon verisinin kendisi üzerinde ölçülür; gerçek çalma sırasında daha düşük olabilir.",
            fontSize = 12.sp, color = Color.Gray)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(result) }) { Text("Kaydet") }
            OutlinedButton(onClick = onRestart) { Text("Tekrarla") }
        }
        return
    }
    if (cs == null) {
        Text("Tek el modu: kalibre edilecek eli kameraya gösterin.")
        return
    }
    val st = cs.currentStep
    when (cs.phase) {
        CalibrationSession.Phase.WAITING_FOR_HANDS ->
            Text(if (cs.sides.size == 2) "İki elinizi de kameraya gösterin." else "Elinizi kameraya gösterin.", fontSize = 18.sp)
        CalibrationSession.Phase.REST -> {
            Text("Ellerinizi açın, parmaklarınızı düz ve hareketsiz tutun.", fontSize = 18.sp)
            LinearProgressIndicator(progress = { cs.restProgress }, modifier = Modifier.fillMaxWidth())
        }
        CalibrationSession.Phase.FINGER -> if (st?.side != null) {
            val id = PianoLayout.fingerId(st.side!!, st.finger)
            Text("${fingerLabel(id)} parmağınızı 8 kez kapatıp açın.", fontSize = 18.sp)
            Text("Diğer parmaklarınızı doğal bırakın; zorla sabit tutmayın.", fontSize = 13.sp, color = Color.Gray)
            Text("Vuruş: ${cs.strikesInStep} / 8", fontSize = 16.sp)
            LinearProgressIndicator(progress = { cs.strikesInStep / 8f }, modifier = Modifier.fillMaxWidth())
        }
        CalibrationSession.Phase.DONE -> Text("Hesaplanıyor…")
    }
    Text("Adım ${(cs.stepIndex + 1).coerceAtMost(cs.steps.size)} / ${cs.steps.size}", fontSize = 13.sp, color = Color.Gray)
    OutlinedButton(onClick = onRestart) { Text("Baştan başla") }
}

@Composable
private fun FineTunePanel(app: GhostApplication, holder: CalHolder, profile: CalibrationProfile, sensitivity: Float) {
    val scope = rememberCoroutineScope()
    Text("Parmak başına ince ayar", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = GhostCyan)
    if (profile.isEmpty()) {
        Text("Önce kalibrasyon yapın.")
        return
    }
    Text("Çubuk: parmağın anlık kapanması (0 = düz, 180 = tam kapalı). Cyan çizgi: çalma eşiği, gri çizgi: bırakma eşiği. " +
        "Kaydırıcı + : daha fazla bükmek gerekir (yanlış notayı azaltır), − : daha hassas.", fontSize = 12.sp, color = Color.Gray)
    val live = FloatArray(10) { Float.NaN }
    val buf = FloatArray(5)
    val aspect = holder.aspect
    for (side in 0..1) {
        val h = holder.assigned[side] ?: continue
        HandGeometry.fingerFlex(h.world, h.image, aspect, buf)
        for (k in 0 until 5) live[side * 5 + k] = buf[k]
    }
    for (f in 0 until 10) {
        val st = profile.fingers[f] ?: continue
        val th = ThresholdSolver.solve(st, sensitivity)
        Column {
            Text("${fingerLabel(f)} · eşik ${th.onAngle.toInt()}° / bırakma ${th.offAngle.toInt()}° · ayar ${st.offsetDeg.toInt()}°" +
                if (th.weakSeparation) " · ayrışma zayıf" else "", fontSize = 13.sp)
            FlexMeter(live[f], th.onAngle, th.offAngle)
            Slider(
                value = st.offsetDeg,
                valueRange = -15f..15f,
                steps = 29,
                onValueChange = { v ->
                    scope.launch { app.settings.setCalibration(profile.withOffset(f, v).serialize()) }
                },
            )
        }
    }
}

@Composable
private fun FlexMeter(value: Float, on: Float, off: Float) {
    val max = 200f
    Box(Modifier.fillMaxWidth().height(14.dp).background(Color(0xFF1A2033), RoundedCornerShape(4.dp))) {
        if (!value.isNaN()) {
            Box(Modifier.fillMaxWidth((value / max).coerceIn(0f, 1f)).height(14.dp)
                .background(if (value >= on) GhostMagenta else Color(0xFF3A4A6A), RoundedCornerShape(4.dp)))
        }
        Box(Modifier.fillMaxWidth((on / max).coerceIn(0f, 1f)).height(14.dp)) {
            Box(Modifier.width(2.dp).height(14.dp).background(GhostCyan).align(androidx.compose.ui.Alignment.CenterEnd))
        }
        Box(Modifier.fillMaxWidth((off / max).coerceIn(0f, 1f)).height(14.dp)) {
            Box(Modifier.width(2.dp).height(14.dp).background(Color.Gray).align(androidx.compose.ui.Alignment.CenterEnd))
        }
    }
}
