package com.ghostmusic.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val files = listOf(
        "NOTICES.txt" to "Atıflar",
        "CC-BY-3.0.txt" to "Creative Commons Attribution 3.0 Unported (Salamander Grand Piano V3)",
        "APACHE-2.0.txt" to "Apache License 2.0 (MediaPipe, el modeli, Oboe, AndroidX, Kotlin)",
        "DR_FLAC.txt" to "dr_flac lisansı",
    )
    val texts = remember {
        files.map { (f, title) ->
            title to runCatching { ctx.assets.open("licenses/$f").bufferedReader().readText() }.getOrDefault("(okunamadı)")
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(onClick = onBack) { Text("‹ Geri") }
        for ((title, body) in texts) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = GhostCyan)
            Text(body, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
    }
}
