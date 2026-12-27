package com.neonrush.racer.world

import com.neonrush.racer.engine.Layers
import com.neonrush.racer.engine.Mesh
import com.neonrush.racer.engine.MeshBuilder
import com.neonrush.racer.engine.Prim
import com.neonrush.racer.engine.QualityPreset
import com.neonrush.racer.engine.SceneKit
import com.neonrush.racer.engine.SpriteUv
import com.neonrush.racer.engine.rgba
import kotlin.random.Random

/**
 * Rain as a static particle mesh: all streaks live in one vertex buffer that is
 * never touched after creation. Two copies of the volume are stacked vertically
 * and scrolled downward; when one leaves the bottom it reappears on top. A shear in
 * the transform leans the streaks toward the camera as speed rises, so the
 * faster you go, the more the rain appears to fly at you - at zero per-frame cost.
 */
class RainSystem(private val kit: SceneKit) {
    private val mesh: Mesh?
    private val layers = IntArray(2)
    private val matrix = FloatArray(16)
    private var scroll = 0f

    init {
        val b = MeshBuilder(MAX_STREAKS * 4)
        val rnd = Random(2024)
        val uv = SpriteUv.STREAK
        repeat(MAX_STREAKS) {
            val x = (rnd.nextFloat() * 2f - 1f) * HALF_WIDTH
            val y = rnd.nextFloat() * HEIGHT
            val z = NEAR_Z - rnd.nextFloat() * DEPTH
            val len = 0.45f + rnd.nextFloat() * 0.7f
            val w = 0.012f + rnd.nextFloat() * 0.012f
            b.color = rgba(1f, 1f, 1f, 0.25f + rnd.nextFloat() * 0.75f)
            b.quad(x - w, y, z, x + w, y, z, x + w, y + len, z, x - w, y + len, z, uv[0], uv[1], uv[2], uv[3])
        }
        mesh = b.build(kit.engine)
        val material = kit.spriteAdd(0.62f, 0.74f, 0.95f, 0.5f)
        for (i in 0 until 2) {
            layers[i] = kit.renderable(listOf(Prim(mesh, material)), layer = Layers.MAIN, culling = false, priority = 6)
        }
    }

    fun applyQuality(q: QualityPreset) {
        val m = mesh ?: return
        // streaks were generated in random order, so drawing a prefix thins them evenly
        val indices = q.rainStreaks.coerceAtMost(MAX_STREAKS) * 6
        for (e in layers) kit.setDrawRange(e, m, indices)
    }

    /** @param speed player speed in m/s, @param cameraX keeps the volume centred on the view */
    fun update(dt: Float, speed: Float, cameraX: Float) {
        scroll = (scroll + (FALL_SPEED + speed * 0.12f) * dt) % HEIGHT
        val lean = (speed / FALL_SPEED * 0.55f).coerceAtMost(1.4f)
        for (i in 0 until 2) {
            val yOff = -scroll + i * HEIGHT
            val m = matrix
            // p' = (x + cameraX, y + yOff, z - lean * (y + yOff)): drops drift toward the camera as they fall
            m[0] = 1f; m[1] = 0f; m[2] = 0f; m[3] = 0f
            m[4] = 0f; m[5] = 1f; m[6] = -lean; m[7] = 0f
            m[8] = 0f; m[9] = 0f; m[10] = 1f; m[11] = 0f
            m[12] = cameraX; m[13] = yOff; m[14] = -lean * yOff + lean * 4f; m[15] = 1f
            kit.setTransform(layers[i], m)
        }
    }

    companion object {
        const val MAX_STREAKS = 900
        const val HALF_WIDTH = 13f
        const val HEIGHT = 14f
        const val DEPTH = 46f
        const val NEAR_Z = 5f
        const val FALL_SPEED = 17f
    }
}
