package com.neonrush.racer.game

import com.neonrush.racer.world.Track
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Pure driving model for one run: speed, nitro, lane position, distance and score.
 * It knows nothing about rendering, so it is advanced in fixed time steps and could
 * be unit-tested on the JVM.
 */
class RaceSession {
    // --- inputs (written by the UI thread, read by the simulation on the same thread)
    var steerInput = 0          // -1 left, 0 none, +1 right
    var brakeInput = false
    var nitroInput = false

    // --- state
    var distance = 0.0
        private set
    var speed = START_SPEED     // m/s
    var x = Track.laneCenter(1)
        private set
    var lateralVelocity = 0f
        private set
    var nitro = 1f
        private set
    var nitroActive = false
        private set
    var braking = false
        private set
    private var nitroLocked = false
    var coins = 0
    var elapsed = 0f
        private set

    val speedKmh: Float get() = speed * 3.6f

    /** 0..1 ramp that raises the cruise speed and the traffic density over time. */
    val difficulty: Float get() = (elapsed / RAMP_SECONDS).coerceIn(0f, 1f)

    /** Distance in metres plus a bonus for every coin. */
    val score: Int get() = (distance * POINTS_PER_METRE).toInt() + coins * COIN_BONUS

    fun reset() {
        steerInput = 0; brakeInput = false; nitroInput = false
        distance = 0.0
        speed = START_SPEED
        x = Track.laneCenter(1)
        lateralVelocity = 0f
        nitro = 1f
        nitroActive = false
        nitroLocked = false
        braking = false
        coins = 0
        elapsed = 0f
    }

    fun clearInputs() {
        steerInput = 0; brakeInput = false; nitroInput = false
    }

    /** Advances the run by one fixed step. */
    fun step(dt: Float) {
        elapsed += dt

        // --- nitro meter: drains while boosting, recharges otherwise.
        // A small reserve is required to ignite.
        // Running the meter dry locks the boost out until the button is released, so
        // holding NITRO on an empty meter does not stutter on and off.
        if (!nitroInput) nitroLocked = false
        val canBoost = nitro > (if (nitroActive) 0f else NITRO_MIN_TO_START)
        nitroActive = nitroInput && !brakeInput && !nitroLocked && canBoost
        if (nitroInput && nitro <= 0f) nitroLocked = true
        nitro = if (nitroActive) max(0f, nitro - dt / NITRO_DRAIN_SECONDS)
        else min(1f, nitro + dt / NITRO_RECHARGE_SECONDS)

        // --- longitudinal: automatic throttle toward a cruise speed that climbs to 220 km/h
        braking = brakeInput
        val cruise = CRUISE_START + (CRUISE_MAX - CRUISE_START) * difficulty
        val target = when {
            braking -> BRAKE_MIN_SPEED
            nitroActive -> cruise + NITRO_BONUS
            else -> cruise
        }
        speed = if (speed < target) {
            min(target, speed + (if (nitroActive) NITRO_ACCEL else ACCEL) * dt)
        } else {
            max(target, speed - (if (braking) BRAKE_DECEL else COAST_DECEL) * dt)
        }

        // --- lateral: hold to steer; on release the car settles into the nearest lane
        val maxLateral = 7.5f + speed * 0.06f
        val desired = if (steerInput != 0) {
            steerInput * maxLateral
        } else {
            ((Track.laneCenter(Track.nearestLane(x)) - x) * 5f).coerceIn(-maxLateral, maxLateral)
        }
        lateralVelocity += (desired - lateralVelocity) * (1f - exp(-dt * 9f))
        x += lateralVelocity * dt
        if (abs(x) > Track.MAX_PLAYER_X) {
            x = x.coerceIn(-Track.MAX_PLAYER_X, Track.MAX_PLAYER_X)
            lateralVelocity = 0f
        }

        distance += speed * dt
    }

    /** Menu attract mode: gentle cruise with a slow weave, no inputs. */
    fun attractStep(dt: Float, time: Float) {
        speed += (ATTRACT_SPEED - speed) * (1f - exp(-dt * 2f))
        val targetX = kotlin.math.sin(time * 0.35f) * 1.75f
        lateralVelocity = (targetX - x) * 1.5f
        x += lateralVelocity * dt
        nitroActive = false
        braking = false
        distance += speed * dt
    }

    /** After a crash the wreck skids to a halt. */
    fun crashStep(dt: Float) {
        speed *= exp(-dt * 2.8f)
        lateralVelocity *= exp(-dt * 6f)
        nitroActive = false
        braking = true
        distance += speed * dt
    }

    companion object {
        private const val KMH = 1f / 3.6f
        const val START_SPEED = 60f * KMH
        const val ATTRACT_SPEED = 95f * KMH
        const val CRUISE_START = 110f * KMH
        const val CRUISE_MAX = 220f * KMH
        const val NITRO_BONUS = 45f * KMH
        const val BRAKE_MIN_SPEED = 40f * KMH
        const val ACCEL = 5.5f
        const val NITRO_ACCEL = 15f
        const val BRAKE_DECEL = 28f
        const val COAST_DECEL = 6f
        const val RAMP_SECONDS = 90f
        const val NITRO_DRAIN_SECONDS = 3.2f
        const val NITRO_RECHARGE_SECONDS = 11f
        const val NITRO_MIN_TO_START = 0.12f
        const val POINTS_PER_METRE = 1.0
        const val COIN_BONUS = 50
    }
}
