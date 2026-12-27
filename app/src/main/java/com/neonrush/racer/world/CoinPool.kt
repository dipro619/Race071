package com.neonrush.racer.world

import com.neonrush.racer.engine.Layers
import com.neonrush.racer.engine.MeshBuilder
import com.neonrush.racer.engine.Prim
import com.neonrush.racer.engine.SceneKit
import com.neonrush.racer.engine.rgba
import kotlin.math.abs
import kotlin.random.Random

/** Pooled spinning coins laid out in runs along (and across) the lanes. */
class CoinPool(private val kit: SceneKit) {
    private class Coin(val entity: Int) {
        var active = false
        var x = 0f
        var s = 0.0
    }

    private val coins: Array<Coin>
    private val rnd = Random(4242)
    private var nextRunAt = 120.0
    private var spin = 0f

    init {
        val b = MeshBuilder(128)
        b.color = rgba(1f, 0.74f, 0.16f, 0.22f)
        b.cylinderX(0f, 0f, 0f, 0.42f, 0.05f, 20)
        b.color = rgba(1f, 0.9f, 0.45f, 0.15f)
        b.cylinderX(0f, 0f, 0f, 0.27f, 0.062f, 16, side = false)
        val mesh = b.build(kit.engine)
        val gold = kit.litColor(roughness = 1f, metallic = 1f).apply {
            setParameter("emissive", 0.55f, 0.34f, 0.04f, 0f)
        }
        coins = Array(POOL_SIZE) {
            Coin(kit.renderable(listOf(Prim(mesh, gold)), layer = Layers.REFLECTED))
        }
        reset()
    }

    fun reset() {
        for (c in coins) {
            c.active = false
            kit.setPosition(c.entity, 0f, HIDDEN_Y, 0f)
        }
        nextRunAt = 120.0
    }

    /** Moves/animates coins and returns how many the player collected this step. */
    fun update(dt: Float, distance: Double, playerX: Float, spawning: Boolean): Int {
        spin = (spin + dt * 220f) % 360f
        var collected = 0

        if (spawning && distance + SPAWN_AHEAD > nextRunAt) {
            layRun(nextRunAt)
            nextRunAt += 70.0 + rnd.nextDouble() * 80.0
        }

        for (c in coins) {
            if (!c.active) continue
            val rel = c.s - distance
            if (abs(rel) < PICK_LENGTH && abs(c.x - playerX) < PICK_WIDTH) {
                c.active = false
                collected++
            } else if (rel < -10.0) {
                c.active = false
            }
            if (c.active) {
                kit.setPose(c.entity, c.x, 0.95f, Track.relativeZ(c.s, distance), yawDeg = spin + (c.s * 9.0).toFloat())
            } else {
                kit.setPosition(c.entity, 0f, HIDDEN_Y, 0f)
            }
        }
        return collected
    }

    private fun layRun(start: Double) {
        var lane = rnd.nextInt(Track.LANES)
        val count = 5 + rnd.nextInt(4)
        val weave = rnd.nextFloat() < 0.4f
        val dir = if (lane < Track.LANES / 2) 1 else -1
        for (i in 0 until count) {
            val coin = coins.firstOrNull { !it.active } ?: return
            if (weave && i > 0 && i % 3 == 0) lane = (lane + dir).coerceIn(0, Track.LANES - 1)
            coin.active = true
            coin.x = Track.laneCenter(lane)
            coin.s = start + i * 5.5
        }
    }

    companion object {
        const val POOL_SIZE = 28
        const val HIDDEN_Y = -500f
        const val SPAWN_AHEAD = 230.0
        const val PICK_LENGTH = 2.4
        const val PICK_WIDTH = 1.35f
    }
}
