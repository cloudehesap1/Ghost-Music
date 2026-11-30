package com.ghostmusic.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ghostmusic.app.AudioState
import com.ghostmusic.app.GhostApplication
import com.ghostmusic.app.R
import com.ghostmusic.settings.AppSettings

@Composable
fun HomeScreen(app: GhostApplication, onStart: () -> Unit, onSettings: () -> Unit) {
    val settings by app.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val audio by app.audioState.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(R.drawable.ic_logo), contentDescription = "Ghost-Music logosu", modifier = Modifier.size(160.dp))
        Spacer(Modifier.height(28.dp))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Ghost-Music", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = GhostCyan)
            Text("Seçili enstrüman: ${settings.instrument.displayName}", fontSize = 18.sp)
            when (val a = audio) {
                is AudioState.Loading -> Text("Piyano sesleri yükleniyor…", color = Color.Gray)
                is AudioState.Failed -> Text("Ses yüklenemedi: ${a.message}", color = GhostMagenta)
                is AudioState.Ready -> Text(
                    if (settings.calibration.isEmpty()) "Hazır · İlk kullanımda kalibrasyon önerilir" else "Hazır",
                    color = Color.Gray,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onStart, enabled = audio is AudioState.Ready, modifier = Modifier.width(160.dp)) {
                    Text("Başla", fontSize = 18.sp)
                }
                OutlinedButton(onClick = onSettings, modifier = Modifier.width(160.dp)) { Text("Ayarlar", fontSize = 18.sp) }
            }
        }
    }
}
