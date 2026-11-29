package com.ghostmusic.app.ui

import com.ghostmusic.piano.CalibrationProfile
import com.ghostmusic.piano.PlayerConfig
import com.ghostmusic.settings.AppSettings

fun AppSettings.profile(): CalibrationProfile =
    if (calibration.isEmpty()) CalibrationProfile.empty() else CalibrationProfile.parse(calibration)

fun AppSettings.playerConfig(): PlayerConfig = PlayerConfig(handMode, profile().thresholds(sensitivity))
