package com.ghostmusic.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.ghostmusic.app.BuildConfig
import com.ghostmusic.app.GhostApplication

enum class Screen { HOME, PLAY, SETTINGS, CALIBRATION, LICENSES, MEASURE }

@Composable
fun GhostRoot(app: GhostApplication) {
    GhostTheme {
        var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
        val back: () -> Unit = {
            screen = when (screen) {
                Screen.CALIBRATION, Screen.LICENSES, Screen.MEASURE -> Screen.SETTINGS
                else -> Screen.HOME
            }
        }
        BackHandler(enabled = screen != Screen.HOME, onBack = back)
        Box(Modifier.fillMaxSize().background(GhostBg)) {
            when (screen) {
                Screen.HOME -> HomeScreen(app, onStart = { screen = Screen.PLAY }, onSettings = { screen = Screen.SETTINGS })
                Screen.PLAY -> PlayScreen(app, onBack = back, onCalibrate = { screen = Screen.CALIBRATION })
                Screen.SETTINGS -> SettingsScreen(
                    app,
                    onBack = back,
                    onCalibrate = { screen = Screen.CALIBRATION },
                    onLicenses = { screen = Screen.LICENSES },
                    onMeasure = if (BuildConfig.MEASUREMENT_TOOLS) ({ screen = Screen.MEASURE }) else null,
                )
                Screen.CALIBRATION -> CalibrationScreen(app, onBack = back)
                Screen.LICENSES -> LicensesScreen(onBack = back)
                Screen.MEASURE -> MeasureScreen(app, onBack = back)
            }
        }
    }
}
