package com.neonrush.racer.vehicle

import com.google.android.filament.Engine
import com.neonrush.racer.engine.LiveryUv
import com.neonrush.racer.engine.Mesh
import com.neonrush.racer.engine.MeshBuilder
import com.neonrush.racer.engine.SignAtlas
import com.neonrush.racer.engine.SpriteUv
import com.neonrush.racer.engine.rgba

/** Meshes of the procedural player car, split by material. */
class PlayerMeshes(
    val paint: Mesh?,
    val carbon: Mesh?,
    val trim: Mesh?,
    val headlights: Mesh?,
    val taillights: Mesh?
)

/** Meshes of one traffic body style. */
class TrafficMeshes(val paint: Mesh?, val trim: Mesh?, val lights: Mesh?)

/**
 * Builds every vehicle mesh in code. The player car doubles as the "clean procedural
 * fallback" used whenever assets/models/car.glb is absent.
 *
 * Vehicle space: origin on the ground under the centre of the car, nose toward -Z.
 * Vertex alpha on trim meshes is the roughness (see lit_color.mat).
 */
object CarMeshFactory {
    const val TRAFFIC_STYLES = 3
    const val WHEEL_RADIUS = 0.34f
    const val WHEEL_X = 0.83f
    const val FRONT_AXLE_Z = -1.36f
    const val REAR_AXLE_Z = 1.30f
    const val CAR_LENGTH = 4.4f

    private val GLASS = rgba(0.05f, 0.07f, 0.10f, 0.06f)
    private val DARK = rgba(0.03f, 0.03f, 0.035f, 0.55f)
    private val TYRE = rgba(0.022f, 0.022f, 0.024f, 0.92f)
    private val CHROME = rgba(0.92f, 0.92f, 0.95f, 0.12f)
    private val HEADLIGHT = rgba(1f, 0.95f, 0.82f)
    private val TAILLIGHT = rgba(1f, 0.07f, 0.04f)

    // ------------------------------------------------------------------ player

    fun player(engine: Engine): PlayerMeshes {
        val paint = MeshBuilder(512)
        val carbon = MeshBuilder(256)
        val trim = MeshBuilder(256)
        val head = MeshBuilder(64)
        val tail = MeshBuilder(64)
        val noBottom = MeshBuilder.F_ALL and MeshBuilder.F_BOTTOM.inv()

        // --- painted shell: a chain of tapered segments from nose to tail
        paint.fixedUv(LiveryUv.PLAIN_U, LiveryUv.PLAIN_V)
        paint.seg(-2.20f, -1.70f, 0.22f, 0.20f, 0.42f, 0.58f, 0.80f, 0.93f, 0.74f, 0.90f)   // nose
        paint.seg(-1.70f, -0.60f, 0.20f, 0.20f, 0.58f, 0.72f, 0.93f, 0.95f, 0.90f, 0.93f)   // bonnet
        paint.seg(-0.60f, 1.20f, 0.20f, 0.20f, 0.72f, 0.78f, 0.95f, 0.96f, 0.93f, 0.94f)    // doors
        paint.seg(1.20f, 2.20f, 0.20f, 0.26f, 0.78f, 0.70f, 0.96f, 0.88f, 0.94f, 0.84f)     // haunches
        paint.seg(0.10f, 0.95f, 1.12f, 1.09f, 1.17f, 1.14f, 0.66f, 0.64f, 0.62f, 0.60f)     // roof panel
        // front wings over the wheels
        for (s in intArrayOf(-1, 1)) {
            paint.seg(-1.85f, -0.85f, 0.56f, 0.66f, 0.66f, 0.76f, 0.16f, 0.16f, 0.13f, 0.13f, noBottom, s * 0.80f)
            paint.seg(0.80f, 1.85f, 0.70f, 0.72f, 0.84f, 0.80f, 0.17f, 0.17f, 0.14f, 0.14f, noBottom, s * 0.80f)
        }

        // --- livery decals, floated 12 mm above the panels
        paint.freeUv()
        val n = LiveryUv.NUMBER
        val st = LiveryUv.STRIPES
        // "07" on the roof, readable from the chase camera
        paint.quad(-0.42f, 1.165f, 0.94f, 0.42f, 1.165f, 0.94f, 0.42f, 1.185f, 0.12f, -0.42f, 1.185f, 0.12f, n[0], n[3], n[2], n[1])
        // twin stripes over nose, bonnet and tail
        paint.quad(-0.5f, 0.592f, -1.70f, 0.5f, 0.592f, -1.70f, 0.5f, 0.432f, -2.19f, -0.5f, 0.432f, -2.19f, st[0], st[3], st[2], st[1])
        paint.quad(-0.5f, 0.732f, -0.60f, 0.5f, 0.732f, -0.60f, 0.5f, 0.592f, -1.70f, -0.5f, 0.592f, -1.70f, st[0], st[3], st[2], st[1])
        paint.quad(-0.5f, 0.712f, 2.19f, 0.5f, 0.712f, 2.19f, 0.5f, 0.765f, 1.64f, -0.5f, 0.765f, 1.64f, st[0], st[3], st[2], st[1])
        // "07" roundels on both doors
        paint.quad(0.968f, 0.27f, 0.62f, 0.968f, 0.27f, 0.16f, 0.968f, 0.71f, 0.16f, 0.968f, 0.71f, 0.62f, n[0], n[3], n[2], n[1])
        paint.quad(-0.968f, 0.27f, 0.16f, -0.968f, 0.27f, 0.62f, -0.968f, 0.71f, 0.62f, -0.968f, 0.71f, 0.16f, n[0], n[3], n[2], n[1])

        // --- carbon-fibre aero
        carbon.uvScale = 4f
        carbon.color = rgba(1f, 1f, 1f)
        carbon.box(0f, 0.17f, -2.08f, 0.99f, 0.035f, 0.22f)                      // splitter
        carbon.box(0f, 0.25f, 2.12f, 0.80f, 0.09f, 0.12f)                        // diffuser
        for (s in intArrayOf(-1, 1)) {
            carbon.box(s * 0.975f, 0.22f, 0.05f, 0.035f, 0.07f, 0.95f)           // side skirts
            carbon.box(s * 0.62f, 0.93f, 1.95f, 0.035f, 0.13f, 0.10f)            // wing posts
            carbon.box(s * 1.02f, 0.82f, -0.42f, 0.09f, 0.045f, 0.06f)           // mirrors
            carbon.box(s * 0.92f, 1.10f, 2.02f, 0.02f, 0.10f, 0.21f)             // wing end plates
        }
        carbon.seg(1.84f, 2.22f, 1.05f, 1.07f, 1.085f, 1.11f, 0.92f, 0.92f, 0.92f, 0.92f)  // wing blade

        // --- glasshouse and dark details
        trim.color = GLASS
        trim.seg(-0.58f, 0.12f, 0.72f, 0.74f, 0.735f, 1.13f, 0.84f, 0.84f, 0.82f, 0.66f)   // windscreen
        trim.seg(0.12f, 0.93f, 0.74f, 0.76f, 1.13f, 1.10f, 0.84f, 0.84f, 0.66f, 0.64f)     // side glass
        trim.seg(0.93f, 1.62f, 0.76f, 0.77f, 1.10f, 0.80f, 0.84f, 0.84f, 0.64f, 0.78f)     // rear screen
        trim.color = DARK
        trim.box(0f, 0.36f, -2.19f, 0.52f, 0.09f, 0.03f)                          // grille
        trim.box(0f, 0.47f, 2.19f, 0.86f, 0.10f, 0.03f)                           // rear valance
        for (s in intArrayOf(-1, 1)) {
            trim.box(s * 0.36f, 0.30f, 2.20f, 0.075f, 0.055f, 0.06f)                // exhaust tips
        }

        // --- lights
        head.fixedUv(SignAtlas.WHITE_U, SignAtlas.WHITE_V)
        head.color = HEADLIGHT
        for (s in intArrayOf(-1, 1)) head.seg(-2.215f, -1.98f, 0.46f, 0.52f, 0.50f, 0.565f, 0.14f, 0.15f, 0.14f, 0.15f, MeshBuilder.F_ALL, s * 0.60f)

        tail.fixedUv(SignAtlas.WHITE_U, SignAtlas.WHITE_V)
        tail.color = TAILLIGHT
        tail.box(0f, 0.63f, 2.205f, 0.80f, 0.022f, 0.02f)                         // full-width light bar
        for (s in intArrayOf(-1, 1)) tail.box(s * 0.66f, 0.63f, 2.21f, 0.16f, 0.05f, 0.02f)

        return PlayerMeshes(paint.build(engine), carbon.build(engine), trim.build(engine), head.build(engine), tail.build(engine))
    }

    /** Wheel centred on the origin, axis along X. Returns (tyre, rim). */
    fun wheel(engine: Engine): Pair<Mesh?, Mesh?> {
        val tyre = MeshBuilder(128)
        tyre.color = TYRE
        tyre.cylinderX(0f, 0f, 0f, WHEEL_RADIUS, 0.14f, 20)
        val rim = MeshBuilder(128)
        rim.color = CHROME
        rim.cylinderX(0f, 0f, 0f, 0.235f, 0.146f, 14, side = false)
        // dark five-ish spoke cross so the spin is visible at speed
        rim.color = rgba(0.05f, 0.05f, 0.06f, 0.4f)
        rim.box(0f, 0f, 0f, 0.15f, 0.215f, 0.035f)
        rim.box(0f, 0f, 0f, 0.15f, 0.035f, 0.215f)
        return Pair(tyre.build(engine), rim.build(engine))
    }

    // ------------------------------------------------------------------ effects

    /** Soft contact shadow under the car. */
    fun shadow(engine: Engine): Mesh? {
        val b = MeshBuilder(8)
        val uv = SpriteUv.BLOB
        b.color = rgba(1f, 1f, 1f, 1f)
        b.quad(-1.45f, 0.03f, 2.75f, 1.45f, 0.03f, 2.75f, 1.45f, 0.03f, -2.75f, -1.45f, 0.03f, -2.75f, uv[0], uv[1], uv[2], uv[3])
        return b.build(engine)
    }

    /** Headlight pool on the road ahead of the car. */
    fun headlightPool(engine: Engine): Mesh? {
        val b = MeshBuilder(16)
        val uv = SpriteUv.GLOW
        b.color = rgba(1f, 1f, 1f, 1f)
        b.quad(-4.6f, 0.05f, -1.5f, 4.6f, 0.05f, -1.5f, 4.6f, 0.05f, -27f, -4.6f, 0.05f, -27f, uv[0], uv[1], uv[2], uv[3])
        // short bright patch right in front of the bumper
        b.color = rgba(1f, 1f, 1f, 0.8f)
        b.quad(-2.2f, 0.055f, -1.6f, 2.2f, 0.055f, -1.6f, 2.2f, 0.055f, -9f, -2.2f, 0.055f, -9f, uv[0], uv[1], uv[2], uv[3])
        return b.build(engine)
    }

    /** Red glow behind the tail lights (camera-facing). */
    fun tailGlow(engine: Engine): Mesh? {
        val b = MeshBuilder(8)
        val uv = SpriteUv.GLOW
        b.color = rgba(1f, 0.10f, 0.05f, 1f)
        b.quad(-1.7f, 0.13f, 2.26f, 1.7f, 0.13f, 2.26f, 1.7f, 1.13f, 2.26f, -1.7f, 1.13f, 2.26f, uv[0], uv[1], uv[2], uv[3])
        return b.build(engine)
    }

    /**
     * Nitro flames for both exhausts. Origin is the exhaust plane and the flames
     * extend 1 m toward +Z, so scaling the entity along Z sets their length.
     */
    fun flames(engine: Engine): Mesh? {
        val b = MeshBuilder(64)
        val uv = SpriteUv.FLAME
        for (s in intArrayOf(-1, 1)) {
            val x = s * 0.36f
            // outer orange plume: horizontal + vertical crossed quads
            b.color = rgba(1f, 0.42f, 0.08f, 0.8f)
            b.quad(x - 0.20f, 0f, 0f, x + 0.20f, 0f, 0f, x + 0.20f, 0f, 1f, x - 0.20f, 0f, 1f, uv[0], uv[1], uv[2], uv[3])
            b.quad(x, -0.20f, 0f, x, 0.20f, 0f, x, 0.20f, 1f, x, -0.20f, 1f, uv[0], uv[1], uv[2], uv[3])
            // hot blue-white core
            b.color = rgba(0.45f, 0.75f, 1f, 1f)
            b.quad(x - 0.10f, 0.002f, 0f, x + 0.10f, 0.002f, 0f, x + 0.10f, 0.002f, 0.7f, x - 0.10f, 0.002f, 0.7f, uv[0], uv[1], uv[2], uv[3])
            b.quad(x + 0.002f, -0.10f, 0f, x + 0.002f, 0.10f, 0f, x + 0.002f, 0.10f, 0.7f, x + 0.002f, -0.10f, 0.7f, uv[0], uv[1], uv[2], uv[3])
        }
        return b.build(engine)
    }

    /** Water thrown up by the rear tyres: two puffs per wheel, camera-facing. */
    fun spray(engine: Engine): Mesh? {
        val b = MeshBuilder(32)
        val uv = SpriteUv.GLOW
        for (s in intArrayOf(-1, 1)) {
            val x = s * WHEEL_X
            b.color = rgba(1f, 1f, 1f, 1f)
            b.quad(x - 0.45f, 0f, 2.35f, x + 0.45f, 0f, 2.35f, x + 0.45f, 0.8f, 2.35f, x - 0.45f, 0.8f, 2.35f, uv[0], uv[1], uv[2], uv[3])
            b.color = rgba(1f, 1f, 1f, 0.6f)
            b.quad(x - 0.75f, 0f, 3.3f, x + 0.75f, 0f, 3.3f, x + 0.75f, 1.15f, 3.3f, x - 0.75f, 1.15f, 3.3f, uv[0], uv[1], uv[2], uv[3])
            b.color = rgba(1f, 1f, 1f, 0.3f)
            b.quad(x - 1.0f, 0f, 4.6f, x + 1.0f, 0f, 4.6f, x + 1.0f, 1.4f, 4.6f, x - 1.0f, 1.4f, 4.6f, uv[0], uv[1], uv[2], uv[3])
        }
        return b.build(engine)
    }

    // ------------------------------------------------------------------ traffic

    /** @param style 0 = saloon, 1 = van, 2 = coupe */
    fun traffic(engine: Engine, style: Int): TrafficMeshes {
        val paint = MeshBuilder(256)
        val trim = MeshBuilder(512)
        val lights = MeshBuilder(64)
        paint.fixedUv(LiveryUv.PLAIN_U, LiveryUv.PLAIN_V)
        lights.fixedUv(SignAtlas.WHITE_U, SignAtlas.WHITE_V)
        when (style) {
            0 -> body(paint, trim, lights, 4.5f, 1.86f, 0.82f, 1.42f, -0.9f, 1.7f, 0.7f, 0.8f)
            1 -> body(paint, trim, lights, 4.9f, 2.0f, 1.02f, 1.95f, -1.75f, 2.4f, 0.5f, 0.15f)
            else -> body(paint, trim, lights, 4.3f, 1.9f, 0.70f, 1.22f, -0.5f, 1.6f, 0.75f, 0.9f)
        }
        return TrafficMeshes(paint.build(engine), trim.build(engine), lights.build(engine))
    }

    private fun body(
        paint: MeshBuilder, trim: MeshBuilder, lights: MeshBuilder,
        length: Float, width: Float, belt: Float, roof: Float,
        cabFront: Float, cabRear: Float, slopeF: Float, slopeR: Float
    ) {
        val hl = length * 0.5f
        val hw = width * 0.5f
        // shell
        paint.seg(-hl, cabFront, 0.30f, 0.28f, belt - 0.14f, belt, hw - 0.08f, hw, hw - 0.12f, hw - 0.02f)
        paint.seg(cabFront, cabRear, 0.28f, 0.28f, belt, belt + 0.03f, hw, hw, hw - 0.02f, hw - 0.02f)
        if (cabRear < hl - 0.05f) {
            paint.seg(cabRear, hl, 0.28f, 0.30f, belt + 0.03f, belt - 0.04f, hw, hw - 0.06f, hw - 0.02f, hw - 0.10f)
        }
        paint.seg(
            cabFront + slopeF - 0.02f, cabRear - slopeR + 0.02f, roof - 0.01f, roof - 0.01f, roof + 0.04f, roof + 0.04f,
            hw - 0.20f, hw - 0.20f, hw - 0.24f, hw - 0.24f
        )
        // glasshouse
        trim.color = GLASS
        trim.seg(cabFront, cabFront + slopeF, belt, belt + 0.01f, belt + 0.02f, roof, hw - 0.06f, hw - 0.06f, hw - 0.08f, hw - 0.22f)
        trim.seg(cabFront + slopeF, cabRear - slopeR, belt + 0.01f, belt + 0.02f, roof, roof, hw - 0.06f, hw - 0.06f, hw - 0.22f, hw - 0.22f)
        trim.seg(cabRear - slopeR, cabRear, belt + 0.02f, belt + 0.03f, roof, belt + 0.05f, hw - 0.06f, hw - 0.06f, hw - 0.22f, hw - 0.10f)
        // bumpers
        trim.color = DARK
        trim.box(0f, 0.36f, -hl - 0.02f, hw - 0.1f, 0.10f, 0.05f)
        trim.box(0f, 0.38f, hl + 0.02f, hw - 0.1f, 0.10f, 0.05f)
        // wheels (static: traffic wheels are never seen closely enough to need spin)
        trim.color = TYRE
        for (sx in intArrayOf(-1, 1)) for (sz in intArrayOf(-1, 1)) {
            trim.cylinderX(sx * (hw - 0.10f), 0.33f, sz * (hl - 0.95f), 0.33f, 0.12f, 12)
        }
        // lights
        for (s in intArrayOf(-1, 1)) {
            lights.color = HEADLIGHT
            lights.box(s * (hw - 0.32f), belt - 0.22f, -hl - 0.01f, 0.20f, 0.055f, 0.03f)
            lights.color = TAILLIGHT
            lights.box(s * (hw - 0.30f), belt - 0.12f, hl + 0.01f, 0.22f, 0.06f, 0.03f)
        }
    }
}
