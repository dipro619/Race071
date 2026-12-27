package com.neonrush.racer.world

import com.google.android.filament.Engine
import com.neonrush.racer.engine.Mesh
import com.neonrush.racer.engine.MeshBuilder
import com.neonrush.racer.engine.SignAtlas
import com.neonrush.racer.engine.SpriteUv
import com.neonrush.racer.engine.rgba
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/** The batched meshes of one 60 m city block: each one is a single draw call. */
class ChunkMeshes(
    /** All building walls and roofs (facade material). */
    val facade: Mesh?,
    /** Lamp posts, sign frames, gantries, roof clutter (rusty metal). */
    val props: Mesh?,
    /** Neon signs, lamp heads, beacons (unlit emissive). */
    val emissive: Mesh?,
    /** Additive halos and light pools. */
    val glow: Mesh?
)

/**
 * Generates city blocks procedurally. Instead of one entity per building, every
 * building, window, lamp and sign of a block is merged by material into four vertex
 * buffers, so a whole block costs four draw calls regardless of how dense it is.
 */
object CityChunkFactory {
    private const val L = Track.CHUNK_LENGTH
    private const val GROUND_Y = 0.18f
    private const val CELL_W = 3f
    private const val CELL_H = 3.4f

    private val tints = arrayOf(
        floatArrayOf(0.62f, 0.56f, 0.54f),
        floatArrayOf(0.42f, 0.46f, 0.58f),
        floatArrayOf(0.70f, 0.46f, 0.38f),
        floatArrayOf(0.34f, 0.34f, 0.40f),
        floatArrayOf(0.52f, 0.58f, 0.56f)
    )
    private val signColors = arrayOf(
        floatArrayOf(1f, 0.18f, 0.53f), floatArrayOf(0.1f, 0.89f, 1f), floatArrayOf(1f, 0.82f, 0.12f),
        floatArrayOf(1f, 0.48f, 0.1f), floatArrayOf(0.36f, 1f, 0.48f), floatArrayOf(0.65f, 0.42f, 1f)
    )

    /** The wet carriageway; identical for every block, so it is built once and shared. */
    fun buildRoad(engine: Engine): Mesh? {
        val b = MeshBuilder(8)
        val w = Track.SURFACE_HALF_WIDTH
        // u spans the 16 m width, v repeats every 12 m so lane dashes line up across blocks
        b.quad(-w, 0f, 0f, w, 0f, 0f, w, 0f, -L, -w, 0f, -L, 0f, 0f, 1f, L / 12f)
        return b.build(engine)
    }

    /** Kerbs, pavements and the ground slab under the buildings; shared by all blocks. */
    fun buildSidewalks(engine: Engine): Mesh? {
        val b = MeshBuilder(64)
        b.uvScale = 0.5f
        val faces = MeshBuilder.F_TOP or MeshBuilder.F_LEFT or MeshBuilder.F_RIGHT
        for (s in intArrayOf(-1, 1)) {
            b.color = rgba(1f, 1f, 1f)
            b.box(s * 10.5f, GROUND_Y * 0.5f, -L * 0.5f, 2.5f, GROUND_Y * 0.5f, L * 0.5f, faces)
            b.color = rgba(0.45f, 0.46f, 0.52f)
            b.box(s * 53f, GROUND_Y * 0.5f - 0.005f, -L * 0.5f, 40f, GROUND_Y * 0.5f, L * 0.5f, MeshBuilder.F_TOP)
        }
        return b.build(engine)
    }

    fun build(engine: Engine, index: Int): ChunkMeshes {
        val rnd = Random(9176 + index * 7919)
        val facade = MeshBuilder(1024)
        val props = MeshBuilder(1024)
        val emissive = MeshBuilder(256)
        val glow = MeshBuilder(128)
        props.uvScale = 0.5f

        for (side in intArrayOf(-1, 1)) buildings(rnd, side, facade, props, emissive, glow)
        lamp(-1, -Track.LAMP_OFFSET, props, emissive, glow)
        lamp(1, -Track.LAMP_OFFSET - Track.LAMP_SPACING, props, emissive, glow)
        if (index % 4 == 2) gantry(rnd, -30f, props, emissive, glow)

        return ChunkMeshes(facade.build(engine), props.build(engine), emissive.build(engine), glow.build(engine))
    }

    private fun buildings(
        rnd: Random, side: Int,
        facade: MeshBuilder, props: MeshBuilder, emissive: MeshBuilder, glow: MeshBuilder
    ) {
        var z = 0f
        while (z > -L + 0.5f) {
            var w = 9f + rnd.nextFloat() * 8f
            if (z - w < -L + 7f) w = z + L
            val depth = 12f + rnd.nextFloat() * 10f
            val tall = rnd.nextFloat() < 0.16f
            val h = if (tall) 70f + rnd.nextFloat() * 45f else 16f + rnd.nextFloat() * 42f
            val front = 13.2f + rnd.nextFloat() * 2.5f
            val z0 = z
            val z1 = z - w
            val xNear = side * front
            val xFar = side * (front + depth)
            val xa = minOf(xNear, xFar)
            val xb = max(xNear, xFar)
            val tint = tints[rnd.nextInt(tints.size)]
            val shade = 0.8f + rnd.nextFloat() * 0.4f
            val wall = rgba(tint[0] * shade, tint[1] * shade, tint[2] * shade, 1f)
            val roof = rgba(0.16f, 0.16f, 0.18f, 0f)

            // window-cell UVs: whole cells per face, random start cell per face
            fun cells(len: Float, cell: Float) = max(1, (len / cell).roundToInt()) / 16f
            fun start() = rnd.nextInt(16) / 16f
            val nv = cells(h - GROUND_Y, CELL_H)

            facade.color = wall
            // front, facing the road
            var u = start(); var v = start()
            if (side > 0) {
                facade.quad(xNear, GROUND_Y, z1, xNear, GROUND_Y, z0, xNear, h, z0, xNear, h, z1, u, v, u + cells(w, CELL_W), v + nv)
            } else {
                facade.quad(xNear, GROUND_Y, z0, xNear, GROUND_Y, z1, xNear, h, z1, xNear, h, z0, u, v, u + cells(w, CELL_W), v + nv)
            }
            // side facing the camera (+z) and the far side (-z)
            u = start(); v = start()
            facade.quad(xa, GROUND_Y, z0, xb, GROUND_Y, z0, xb, h, z0, xa, h, z0, u, v, u + cells(depth, CELL_W), v + nv)
            u = start(); v = start()
            facade.quad(xb, GROUND_Y, z1, xa, GROUND_Y, z1, xa, h, z1, xb, h, z1, u, v, u + cells(depth, CELL_W), v + nv)
            // roof (vertex alpha 0 = no windows)
            facade.color = roof
            facade.quad(xa, h, z0, xb, h, z0, xb, h, z1, xa, h, z1, 0f, 0f, 0.1f, 0.1f)

            // roof clutter
            props.color = rgba(0.5f, 0.5f, 0.55f)
            if (rnd.nextFloat() < 0.6f) {
                val cx = xNear + side * (2f + rnd.nextFloat() * 4f)
                props.box(cx, h + 0.8f, z0 - w * 0.5f, 1.4f, 0.8f, 1.2f, MeshBuilder.F_ALL and MeshBuilder.F_BOTTOM.inv())
            }
            if (tall) {
                // aviation beacon on a mast
                val cx = xNear + side * depth * 0.5f
                val cz = z0 - w * 0.5f
                props.box(cx, h + 3f, cz, 0.08f, 3f, 0.08f, MeshBuilder.F_ALL and MeshBuilder.F_BOTTOM.inv())
                emissive.fixedUv(SignAtlas.WHITE_U, SignAtlas.WHITE_V)
                emissive.color = rgba(1f, 0.1f, 0.08f)
                emissive.box(cx, h + 6.1f, cz, 0.18f, 0.18f, 0.18f)
                emissive.freeUv()
                halo(glow, cx, h + 6.1f, cz + 0.3f, 2.2f, 2.2f, 1f, 0.12f, 0.08f, 0.6f)
            }

            // blade sign hanging off the facade toward the road, facing oncoming traffic
            if (rnd.nextFloat() < 0.75f && w > 6f) {
                val sign = rnd.nextInt(SignAtlas.SIGN_COUNT)
                val sz = z0 - 1f - rnd.nextFloat() * (w - 2f)
                val topLimit = minOf(h - 3f, 15f)
                val sy = 5f + rnd.nextFloat() * max(0.5f, topLimit - 5f)
                if (rnd.nextBoolean()) {
                    val x0 = if (side > 0) xNear - 3.4f else xNear + 0.2f
                    signQuad(emissive, props, glow, sign, x0, sy, x0 + 3.2f, sy + 0.8f, sz, vertical = false)
                } else {
                    val x0 = if (side > 0) xNear - 1.2f else xNear + 0.25f
                    signQuad(emissive, props, glow, sign, x0, sy, x0 + 0.95f, sy + 3.8f, sz, vertical = true)
                }
            }
            // rooftop billboard on low buildings
            if (!tall && h < 40f && rnd.nextFloat() < 0.35f && depth > 9f) {
                val sign = rnd.nextInt(SignAtlas.SIGN_COUNT)
                val x0 = if (side > 0) xNear + 0.5f else xNear - 8.5f
                props.color = rgba(0.45f, 0.45f, 0.5f)
                props.box(x0 + 1.2f, h + 0.5f, z0 - 0.7f, 0.07f, 0.5f, 0.07f)
                props.box(x0 + 6.8f, h + 0.5f, z0 - 0.7f, 0.07f, 0.5f, 0.07f)
                signQuad(emissive, props, glow, sign, x0, h + 1f, x0 + 8f, h + 3f, z0 - 0.6f, vertical = false)
            }

            z = z1 - rnd.nextFloat() * 1.5f
        }
    }

    /** One neon sign: emissive face, metal backing box and a faint coloured halo. */
    private fun signQuad(
        emissive: MeshBuilder, props: MeshBuilder, glow: MeshBuilder,
        sign: Int, x0: Float, y0: Float, x1: Float, y1: Float, z: Float, vertical: Boolean
    ) {
        val col = sign % SignAtlas.COLS
        val row = sign / SignAtlas.COLS
        val u0 = col / SignAtlas.COLS.toFloat() + 0.004f
        val u1 = (col + 1) / SignAtlas.COLS.toFloat() - 0.004f
        val vTop = row / SignAtlas.ROWS.toFloat() + 0.003f
        val vBottom = (row + 1) / SignAtlas.ROWS.toFloat() - 0.003f
        emissive.freeUv()
        emissive.color = MeshBuilder.WHITE
        if (vertical) {
            // text rotated 90 degrees: reads bottom-to-top
            emissive.quadUV(
                x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z,
                u0, vTop, u0, vBottom, u1, vBottom, u1, vTop
            )
        } else {
            emissive.quad(x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z, u0, vBottom, u1, vTop)
        }
        props.color = rgba(0.4f, 0.4f, 0.45f)
        props.box((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, z - 0.09f, (x1 - x0) * 0.5f + 0.06f, (y1 - y0) * 0.5f + 0.06f, 0.07f)
        val c = signColors[sign % signColors.size]
        halo(glow, (x0 + x1) * 0.5f, (y0 + y1) * 0.5f, z + 0.05f, (x1 - x0) * 0.9f + 0.8f, (y1 - y0) * 0.9f + 0.8f, c[0], c[1], c[2], 0.22f)
    }

    /** Camera-facing (+z) additive glow quad. */
    private fun halo(
        glow: MeshBuilder, cx: Float, cy: Float, cz: Float, hw: Float, hh: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val uv = SpriteUv.GLOW
        glow.color = rgba(r, g, b, a)
        glow.quad(cx - hw, cy - hh, cz, cx + hw, cy - hh, cz, cx + hw, cy + hh, cz, cx - hw, cy + hh, cz, uv[0], uv[1], uv[2], uv[3])
    }

    /** Street lamp: post, arm, glowing head, halo and a pool of light on the road. */
    private fun lamp(side: Int, z: Float, props: MeshBuilder, emissive: MeshBuilder, glow: MeshBuilder) {
        val postX = side * 8.6f
        val headX = side * Track.LAMP_X
        val noBottom = MeshBuilder.F_ALL and MeshBuilder.F_BOTTOM.inv()
        props.color = rgba(0.55f, 0.55f, 0.6f)
        props.box(postX, 4.2f, z, 0.09f, 4.05f, 0.09f, noBottom)
        props.box((postX + headX) * 0.5f, 8.2f, z, kotlin.math.abs(postX - headX) * 0.5f + 0.1f, 0.06f, 0.06f)
        props.box(headX, 8.08f, z, 0.5f, 0.07f, 0.2f)

        emissive.fixedUv(SignAtlas.WHITE_U, SignAtlas.WHITE_V)
        emissive.color = rgba(1f, 0.86f, 0.62f)
        emissive.box(headX, 7.98f, z, 0.42f, 0.03f, 0.16f)
        emissive.freeUv()

        halo(glow, headX, Track.LAMP_Y, z + 0.1f, 1.9f, 1.9f, 1f, 0.8f, 0.5f, 0.55f)
        // light pool lying on the asphalt
        val uv = SpriteUv.GLOW
        val px = side * 4.2f
        glow.color = rgba(1f, 0.78f, 0.5f, 0.16f)
        glow.quad(px - 8f, 0.04f, z + 10f, px + 8f, 0.04f, z + 10f, px + 8f, 0.04f, z - 10f, px - 8f, 0.04f, z - 10f, uv[0], uv[1], uv[2], uv[3])
    }

    /** Overhead sign gantry spanning the carriageway. */
    private fun gantry(rnd: Random, z: Float, props: MeshBuilder, emissive: MeshBuilder, glow: MeshBuilder) {
        val noBottom = MeshBuilder.F_ALL and MeshBuilder.F_BOTTOM.inv()
        props.color = rgba(0.5f, 0.5f, 0.56f)
        props.box(-8.7f, 4.4f, z, 0.16f, 4.25f, 0.16f, noBottom)
        props.box(8.7f, 4.4f, z, 0.16f, 4.25f, 0.16f, noBottom)
        props.box(0f, 8.5f, z, 8.9f, 0.14f, 0.14f)
        props.box(0f, 7.3f, z, 8.9f, 0.08f, 0.08f)
        for (i in 0 until 3) {
            val cx = -5.25f + i * 5.25f
            val sign = rnd.nextInt(SignAtlas.SIGN_COUNT)
            signQuad(emissive, props, glow, sign, cx - 2.1f, 7.35f, cx + 2.1f, 8.4f, z + 0.24f, vertical = false)
        }
    }
}
