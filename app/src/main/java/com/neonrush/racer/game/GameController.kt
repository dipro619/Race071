package com.neonrush.racer.game

import android.content.Context
import com.neonrush.racer.audio.AudioEngine
import com.neonrush.racer.engine.FrameListener
import com.neonrush.racer.engine.QualityPreset
import com.neonrush.racer.engine.RenderEngine
import com.neonrush.racer.engine.SceneKit
import com.neonrush.racer.storage.GameStorage
import com.neonrush.racer.ui.GameActions
import com.neonrush.racer.ui.GameUiState
import com.neonrush.racer.ui.Screen
import com.neonrush.racer.vehicle.PlayerCar
import com.neonrush.racer.world.CoinPool
import com.neonrush.racer.world.RainSystem
import com.neonrush.racer.world.RoadSystem
import com.neonrush.racer.world.TrafficPool
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Glue between the simulation ([RaceSession]), the world systems, the renderer,
 * audio, storage and the Compose UI state. Everything here runs on the main
 * thread inside the Choreographer frame callback.
 */
class GameController(context: Context) : FrameListener, GameActions {
    val ui = GameUiState()
    val render = RenderEngine(context)

    private val storage = GameStorage(context)
    private val kit = SceneKit(render.engine, render.scene, context.assets)
    private val road = RoadSystem(kit)
    private val traffic = TrafficPool(kit)
    private val coins = CoinPool(kit)
    private val rain = RainSystem(kit)
    private val car = PlayerCar(kit, context.assets)
    private val audio = AudioEngine()
    private val session = RaceSession()

    private var time = 0f
    private var cameraX = 0f
    private var boost = 0f
    private var shake = 0f
    private var fov = 72f
    private var crashed = false

    private val fixedStep: (Float) -> Unit = { h -> simulate(h) }

    init {
        ui.bestScore = storage.bestScore
        ui.totalCoins = storage.totalCoins
        ui.soundOn = storage.soundOn
        ui.quality = storage.quality
        ui.usingGlbCar = car.usingGlb
        audio.enabled = ui.soundOn

        render.reflection.onTextureChanged = { road.setReflectionTexture(it) }
        applyQuality(ui.quality)
        render.frameListener = this
    }

    // ------------------------------------------------------------------ lifecycle

    fun onResume() {
        render.resume()
        audio.start()
    }

    fun onPause() {
        if (ui.screen == Screen.PLAYING) pause()
        render.pause()
        audio.stop()
    }

    fun onDestroy() {
        audio.stop()
        car.destroy()
        render.destroy()
    }

    // ------------------------------------------------------------------ frame

    override fun onFrame(dt: Float) {
        time += dt
        var worldDt = dt
        when (ui.screen) {
            Screen.PLAYING -> render.clock.runFixedSteps(dt, fixedStep)
            Screen.MENU -> {
                session.attractStep(dt, time)
                traffic.update(dt, session.distance, 0f, spawning = false)
                coins.update(dt, session.distance, 1000f, spawning = false)
            }
            Screen.GAME_OVER -> {
                session.crashStep(dt)
                traffic.update(dt, session.distance, session.difficulty, spawning = false)
                coins.update(dt, session.distance, 1000f, spawning = false)
            }
            Screen.PAUSED -> worldDt = 0f
        }

        val speed = session.speed
        boost += ((if (session.nitroActive) 1f else 0f) - boost) * (1f - exp(-dt * 6f))
        shake *= exp(-dt * 5f)

        road.update(session.distance)
        car.update(worldDt, session.x, speed, session.lateralVelocity, session.braking, boost, time)
        updateCamera(dt, speed)
        rain.update(worldDt, speed, cameraX)

        val playing = ui.screen == Screen.PLAYING
        audio.engineLevel = speed / 61f
        audio.engineGain = when (ui.screen) {
            Screen.PLAYING -> 1f
            Screen.MENU -> 0.25f
            else -> 0f
        }
        audio.nitro = if (playing) boost else 0f
        audio.ambience = if (ui.screen == Screen.PAUSED) 0.4f else 1f

        if (playing) {
            ui.speedKmh = session.speedKmh.roundToInt()
            ui.score = session.score
            ui.coins = session.coins
            ui.nitro = (session.nitro * 100f).roundToInt() / 100f
            ui.nitroActive = session.nitroActive
        }
        ui.fps = render.clock.fps.roundToInt()
    }

    /** One fixed 1/120 s simulation step. */
    private fun simulate(h: Float) {
        if (crashed) return
        session.step(h)
        traffic.update(h, session.distance, session.difficulty, spawning = true)
        val picked = coins.update(h, session.distance, session.x, spawning = true)
        if (picked > 0) {
            session.coins += picked
            audio.playCoin()
        }
        if (traffic.collides(session.x, session.distance)) crash()
    }

    private fun updateCamera(dt: Float, speed: Float) {
        val sp = (speed / 61f).coerceIn(0f, 1.3f)
        if (ui.screen == Screen.MENU) {
            // slow showroom orbit around the rear three-quarters of the car
            val a = sin(time * 0.28f) * 1.15f
            cameraX += (session.x - cameraX) * (1f - exp(-dt * 4f))
            fov += (58f - fov) * (1f - exp(-dt * 3f))
            render.setCamera(
                cameraX + sin(a) * 6.2f, 1.7f + 0.4f * cos(time * 0.2f), cos(a) * 6.8f,
                session.x, 0.75f, -1.2f, fov
            )
            return
        }
        cameraX += (session.x * 0.84f - cameraX) * (1f - exp(-dt * 8f))
        val targetFov = 70f + 6f * sp + 10f * boost
        fov += (targetFov - fov) * (1f - exp(-dt * 5f))
        val jitter = shake + boost * 0.035f
        val sx = sin(time * 71f) * jitter
        val sy = cos(time * 53f) * jitter * 0.7f
        render.setCamera(
            cameraX + sx, 3.15f - 0.25f * boost + sy, 7.7f + 0.5f * sp,
            cameraX * 0.9f + session.x * 0.1f, 1.0f, -9f, fov
        )
    }

    private fun crash() {
        crashed = true
        shake = 0.55f
        session.clearInputs()
        audio.playCrash()

        val finalScore = session.score
        ui.score = finalScore
        ui.coins = session.coins
        ui.newBest = finalScore > storage.bestScore
        if (ui.newBest) storage.bestScore = finalScore
        storage.totalCoins = storage.totalCoins + session.coins
        ui.bestScore = storage.bestScore
        ui.totalCoins = storage.totalCoins
        ui.screen = Screen.GAME_OVER
    }

    private fun applyQuality(q: QualityPreset) {
        road.applyQuality(q)          // sets the reflection strength first...
        render.applyQuality(q)        // ...then (re)creates the target and binds it
        rain.applyQuality(q)
        car.applyQuality(q)
    }

    // ------------------------------------------------------------------ GameActions

    override fun play() {
        audio.playClick()
        session.reset()
        traffic.reset()
        coins.reset()
        crashed = false
        boost = 0f
        shake = 0f
        ui.newBest = false
        ui.score = 0
        ui.coins = 0
        ui.nitro = 1f
        ui.screen = Screen.PLAYING
    }

    override fun pause() {
        if (ui.screen != Screen.PLAYING) return
        session.clearInputs()
        ui.screen = Screen.PAUSED
    }

    override fun resume() {
        if (ui.screen != Screen.PAUSED) return
        audio.playClick()
        session.clearInputs()
        ui.screen = Screen.PLAYING
    }

    override fun restart() = play()

    override fun toMenu() {
        audio.playClick()
        session.reset()
        session.speed = RaceSession.ATTRACT_SPEED
        traffic.reset()
        coins.reset()
        crashed = false
        ui.screen = Screen.MENU
    }

    override fun setQuality(quality: QualityPreset) {
        if (quality == ui.quality) return
        audio.playClick()
        ui.quality = quality
        storage.quality = quality
        applyQuality(quality)
    }

    override fun setSound(on: Boolean) {
        ui.soundOn = on
        storage.soundOn = on
        audio.enabled = on
        if (on) audio.playClick()
    }

    override fun steerLeft(pressed: Boolean) {
        leftHeld = pressed
        session.steerInput = (if (rightHeld) 1 else 0) - (if (leftHeld) 1 else 0)
    }

    override fun steerRight(pressed: Boolean) {
        rightHeld = pressed
        session.steerInput = (if (rightHeld) 1 else 0) - (if (leftHeld) 1 else 0)
    }

    override fun brake(pressed: Boolean) {
        session.brakeInput = pressed
    }

    override fun nitro(pressed: Boolean) {
        session.nitroInput = pressed
    }

    private var leftHeld = false
    private var rightHeld = false
}
