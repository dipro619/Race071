package com.neonrush.racer.world

import com.google.android.filament.MaterialInstance
import com.neonrush.racer.engine.Layers
import com.neonrush.racer.engine.Prim
import com.neonrush.racer.engine.SceneKit
import com.neonrush.racer.vehicle.CarMeshFactory
import kotlin.math.abs
import kotlin.random.Random

/** One pooled traffic vehicle. */
class TrafficCar(val entity: Int, val paint: MaterialInstance) {
    var active = false
    var lane = 0
    var x = 0f
    /** Track position in metres. */
    var s = 0.0
    var speed = 0f
    var baseSpeed = 0f
    /** Seconds this car keeps easing off to open a gap (see breakWalls). */
    var easeOff = 0f
}

/**
 * Fixed pool of traffic cars. Three body styles share their vertex buffers; each
 * car only owns a paint material instance so it can be re-coloured on respawn.
 * Cars that fall behind (or drive out of range) are recycled ahead of the player.
 */
class TrafficPool(private val kit: SceneKit) {
    val cars: Array<TrafficCar>
    private val rnd = Random(77)
    private var spawnCooldown = 0f

    private val palette = arrayOf(
        floatArrayOf(0.85f, 0.86f, 0.88f), floatArrayOf(0.55f, 0.02f, 0.03f), floatArrayOf(0.04f, 0.12f, 0.45f),
        floatArrayOf(0.02f, 0.02f, 0.025f), floatArrayOf(0.35f, 0.37f, 0.40f), floatArrayOf(0.03f, 0.30f, 0.20f),
        floatArrayOf(0.70f, 0.22f, 0.02f), floatArrayOf(0.30f, 0.05f, 0.40f)
    )

    init {
        val styles = Array(CarMeshFactory.TRAFFIC_STYLES) { CarMeshFactory.traffic(kit.engine, it) }
        val trim = kit.litColor(roughness = 1f, metallic = 0f)
        val lights = kit.emissive(1f, 1f, 1f, 3.2f)
        cars = Array(POOL_SIZE) { i ->
            val style = styles[i % styles.size]
            val paint = kit.carPaint(kit.textures.white, 1f, 1f, 1f)
            val e = kit.renderable(
                listOf(Prim(style.paint, paint), Prim(style.trim, trim), Prim(style.lights, lights)),
                layer = Layers.REFLECTED, castShadows = true
            )
            TrafficCar(e, paint)
        }
        reset()
    }

    fun reset() {
        for (c in cars) {
            c.active = false
            kit.setPosition(c.entity, 0f, HIDDEN_Y, 0f)
        }
        spawnCooldown = 0f
    }

    /**
     * @param difficulty 0..1, controls how many cars are on the road
     * @param spawning false in the menu's attract mode (existing cars keep driving)
     */
    fun update(dt: Float, distance: Double, difficulty: Float, spawning: Boolean) {
        val target = MIN_ACTIVE + ((POOL_SIZE - 1 - MIN_ACTIVE) * difficulty).toInt()
        var active = 0

        for (c in cars) {
            if (!c.active) continue
            // follow the car ahead in the same lane instead of driving through it
            var limit = c.baseSpeed
            if (c.easeOff > 0f) {
                c.easeOff -= dt
                limit *= 0.6f
            }
            for (o in cars) {
                if (o === c || !o.active || o.lane != c.lane) continue
                val gap = o.s - c.s
                if (gap > 0.0 && gap < FOLLOW_GAP && o.speed < limit) limit = o.speed
            }
            c.speed = limit
            c.s += c.speed * dt

            val rel = c.s - distance
            if (rel < -18.0 || rel > 340.0) {
                c.active = false
                kit.setPosition(c.entity, 0f, HIDDEN_Y, 0f)
            } else {
                active++
            }
        }

        breakWalls(distance)

        spawnCooldown -= dt
        if (spawning && active < target && spawnCooldown <= 0f) {
            if (spawn(distance)) spawnCooldown = 0.25f + rnd.nextFloat() * 0.5f * (1.2f - difficulty)
        }

        for (c in cars) {
            if (c.active) kit.setPosition(c.entity, c.x, 0f, Track.relativeZ(c.s, distance))
        }
    }

    /**
     * Guarantees the road is never fully blocked: if all four lanes are occupied
     * within a short stretch, the rearmost car of that group eases off until a gap opens.
     */
    private fun breakWalls(distance: Double) {
        for (c in cars) {
            if (!c.active || c.s - distance < 20.0) continue
            var mask = 1 shl c.lane
            var rear = c
            for (o in cars) {
                if (o === c || !o.active) continue
                if (abs(o.s - c.s) < WALL_WINDOW) {
                    mask = mask or (1 shl o.lane)
                    if (o.s < rear.s) rear = o
                }
            }
            if (mask == (1 shl Track.LANES) - 1) rear.easeOff = 1.5f
        }
    }

    private fun spawn(distance: Double): Boolean {
        val car = cars.firstOrNull { !it.active } ?: return false
        repeat(5) { attempt ->
            val s = distance + 210.0 + rnd.nextDouble() * 70.0 + attempt * 22.0
            val lane = rnd.nextInt(Track.LANES)
            var lanesNearby = 1 shl lane
            var clear = true
            for (o in cars) {
                if (!o.active) continue
                val d = abs(o.s - s)
                if (o.lane == lane && d < 26.0) clear = false
                if (d < SPAWN_WINDOW) lanesNearby = lanesNearby or (1 shl o.lane)
            }
            // keep at least two lanes open in any one stretch at spawn time
            if (clear && Integer.bitCount(lanesNearby) <= 2) {
                car.active = true
                car.lane = lane
                car.x = Track.laneCenter(lane)
                car.s = s
                // slower traffic keeps left, faster on the right; never as fast as the player
                car.baseSpeed = 19f + lane * 2f + rnd.nextFloat() * 2f
                car.speed = car.baseSpeed
                car.easeOff = 0f
                val c = palette[rnd.nextInt(palette.size)]
                car.paint.setParameter("baseColorFactor", c[0], c[1], c[2], 1f)
                return true
            }
        }
        return false
    }

    /** Axis-aligned overlap test against the player's footprint. */
    fun collides(playerX: Float, distance: Double): Boolean {
        for (c in cars) {
            if (!c.active) continue
            val dz = abs(c.s - distance)
            if (dz < HIT_LENGTH && abs(c.x - playerX) < HIT_WIDTH) return true
        }
        return false
    }

    /** Smallest longitudinal gap to a car in an adjacent lane (for near-miss feedback). */
    fun nearestGap(playerX: Float, distance: Double): Float {
        var best = Float.MAX_VALUE
        for (c in cars) {
            if (!c.active) continue
            val dx = abs(c.x - playerX)
            if (dx < Track.LANE_WIDTH * 1.2f) best = minOf(best, abs(c.s - distance).toFloat())
        }
        return best
    }

    companion object {
        const val POOL_SIZE = 12
        const val MIN_ACTIVE = 4
        const val HIDDEN_Y = -500f
        const val FOLLOW_GAP = 11.0
        const val WALL_WINDOW = 16.0
        const val SPAWN_WINDOW = 30.0
        const val HIT_LENGTH = 4.05
        const val HIT_WIDTH = 1.72f
    }
}
