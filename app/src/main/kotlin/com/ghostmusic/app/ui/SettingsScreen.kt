package com.ghostmusic.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ghostmusic.app.GhostApplication
import com.ghostmusic.settings.HandMode
import com.ghostmusic.settings.Instrument
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    app: GhostApplication,
    onBack: () -> Unit,
    onCalibrate: () -> Unit,
    onLicenses: () -> Unit,
    onMeasure: (() -> Unit)?,
) {
    val settings by app.settings.settings.collectAsStateWithLifecycle(null)
    val s = settings ?: return
    val scope = rememberCoroutineScope()
    val repo = app.settings
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("‹ Geri") }
            Spacer(Modifier.width(16.dp))
            Text("Ayarlar", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Section("Mod")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // Yalnızca çalışan enstrümanlar listelenir.
            for (ins in Instrument.entries) {
                FilterChip(
                    selected = s.instrument == ins,
                    onClick = { scope.launch { repo.setInstrument(ins) } },
                    label = { Text(ins.displayName) },
                )
            }
        }
        Section("Ses seviyesi: %${(s.volume * 100).toInt()}")
        Slider(value = s.volume, onValueChange = { v -> scope.launch { repo.setVolume(v) } })
        Section("El takip hassasiyeti: %${(s.sensitivity * 100).toInt()}")
        Text(
            "Düşük: parmağı daha çok kapatmak gerekir (yanlış notaya dayanıklı). Yüksek: az kapatınca çalar.",
            fontSize = 13.sp, color = Color.Gray,
        )
        Slider(value = s.sensitivity, onValueChange = { v -> scope.launch { repo.setSensitivity(v) } })
        if (s.instrument == Instrument.AIR_DRAW) {
            Text("Havada çizim: baş ve işaret parmağını birleştirerek çiz. Alttaki renklerin ve üstteki kalem türlerinin " +
                "üzerinde serçe parmağını kısa süre tut: seçilir. 3D açıkken el kameraya yaklaştıkça çizgi öne gelir.",
                fontSize = 13.sp, color = Color.Gray)
        }
        if (s.instrument == Instrument.AIR_GUITAR) {
            Text("Hava gitarı: iki elle tel ger, parmak ucuyla çal. Ses, telli çalgı sentezidir (kayıt değil). " +
                "El modu ve kalibrasyon yalnızca Parmak notaları için geçerlidir.", fontSize = 13.sp, color = Color.Gray)
        }
        Section("El modu")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(
                selected = s.handMode == HandMode.ONE_HAND,
                onClick = { scope.launch { repo.setHandMode(HandMode.ONE_HAND) } },
                label = { Text("Tek el (5 nota: C4–G4)") },
            )
            FilterChip(
                selected = s.handMode == HandMode.TWO_HANDS,
                onClick = { scope.launch { repo.setHandMode(HandMode.TWO_HANDS) } },
                label = { Text("Çift el (10 nota: sol C4–G4, sağ A4–E5)") },
            )
        }
        SwitchRow("Kamera görüntüsü", s.showCamera) { v -> scope.launch { repo.setShowCamera(v) } }
        SwitchRow("Görsel efektler", s.effects) { v -> scope.launch { repo.setEffects(v) } }
        Section("Kalibrasyon")
        Text(
            if (s.calibration.isEmpty()) "Henüz kalibre edilmedi (başlangıç eşikleri kullanılıyor)."
            else "Kalibre edildi. Yeniden kalibre edebilir veya parmak başına ince ayar yapabilirsiniz.",
            fontSize = 13.sp, color = Color.Gray,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCalibrate) { Text("Kalibrasyon ve ince ayar") }
            if (s.calibration.isNotEmpty()) {
                OutlinedButton(onClick = { scope.launch { repo.setCalibration("") } }) { Text("Varsayılana dön") }
            }
        }
        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onLicenses) { Text("Lisanslar ve atıflar") }
            if (onMeasure != null) OutlinedButton(onClick = onMeasure) { Text("Ölçüm ve testler") }
        }
        Spacer(Modifier.fillMaxWidth())
    }
}

@Composable
private fun Section(t: String) = Text(t, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = GhostCyan)

@Composable
private fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 17.sp, modifier = Modifier.width(240.dp))
        Switch(checked = value, onCheckedChange = onChange)
    }
}
