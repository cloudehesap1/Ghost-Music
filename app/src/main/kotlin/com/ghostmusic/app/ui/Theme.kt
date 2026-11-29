package com.ghostmusic.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val GhostCyan = Color(0xFF38E8FF)
val GhostMagenta = Color(0xFFFF4FD8)
val GhostBg = Color(0xFF07090F)
val GhostSurface = Color(0xFF111522)

private val scheme = darkColorScheme(
    primary = GhostCyan,
    onPrimary = Color(0xFF00222A),
    secondary = GhostMagenta,
    background = GhostBg,
    surface = GhostSurface,
    onBackground = Color(0xFFE6ECFF),
    onSurface = Color(0xFFE6ECFF),
)

@Composable
fun GhostTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, content = content)
