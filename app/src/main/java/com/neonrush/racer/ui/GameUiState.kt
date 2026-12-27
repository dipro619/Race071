package com.neonrush.racer.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.neonrush.racer.engine.QualityPreset

enum class Screen { MENU, PLAYING, PAUSED, GAME_OVER }

/**
 * Observable state shared between the game loop (writer) and Compose (reader).
 * Snapshot state ignores writes of an equal value, so the loop can assign every
 * frame and the HUD only recomposes when a number actually changes.
 */
class GameUiState {
    var screen by mutableStateOf(Screen.MENU)

    var speedKmh by mutableIntStateOf(0)
    var score by mutableIntStateOf(0)
    var coins by mutableIntStateOf(0)
    var nitro by mutableFloatStateOf(1f)
    var nitroActive by mutableStateOf(false)

    var bestScore by mutableIntStateOf(0)
    var totalCoins by mutableIntStateOf(0)
    var newBest by mutableStateOf(false)

    var quality by mutableStateOf(QualityPreset.MEDIUM)
    var soundOn by mutableStateOf(true)
    var usingGlbCar by mutableStateOf(false)
    var fps by mutableIntStateOf(60)
}

/** Everything the UI can ask the game to do. */
interface GameActions {
    fun play()
    fun pause()
    fun resume()
    fun restart()
    fun toMenu()
    fun setQuality(quality: QualityPreset)
    fun setSound(on: Boolean)
    fun steerLeft(pressed: Boolean)
    fun steerRight(pressed: Boolean)
    fun brake(pressed: Boolean)
    fun nitro(pressed: Boolean)
}
