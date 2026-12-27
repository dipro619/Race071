package com.neonrush.racer.engine

import com.google.android.filament.Engine
import com.google.android.filament.IndirectLight
import com.google.android.filament.Skybox
import com.google.android.filament.Texture
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Builds the image-based lighting entirely in code: a night-city sky cubemap with a
 * teal/orange horizon glow and a handful of bright "neon" lobes that show up as
 * streaks in the car paint and puddles. Lower mips are successively blurred copies,
 * which Filament samples for rougher surfaces.
 */
class ProceduralIbl(engine: Engine, size: Int = 64) {
    val cubemap: Texture
    val indirectLight: IndirectLight
    val skybox: Skybox

    private class Lobe(x: Float, y: Float, z: Float, val r: Float, val g: Float, val b: Float, val tight: Float) {
        val dx: Float; val dy: Float; val dz: Float
        init {
            val l = sqrt(x * x + y * y + z * z)
            dx = x / l; dy = y / l; dz = z / l
        }
    }

    private val lobes = arrayOf(
        Lobe(-1f, 0.22f, -0.6f, 5.0f, 0.5f, 2.2f, 60f),   // magenta sign, left ahead
        Lobe(1f, 0.30f, -0.9f, 0.3f, 3.6f, 4.6f, 70f),    // cyan sign, right ahead
        Lobe(-1f, 0.35f, 0.7f, 4.5f, 2.4f, 0.4f, 50f),    // amber, left behind
        Lobe(1f, 0.18f, 0.4f, 1.6f, 0.5f, 5.0f, 80f),     // violet, right
        Lobe(0.1f, 0.55f, -1f, 2.2f, 2.0f, 1.6f, 120f),   // street lamp ahead
        Lobe(-0.2f, 0.75f, 0.6f, 2.4f, 2.1f, 1.5f, 140f)  // street lamp behind
    )

    /** Radiance of the fake environment in direction (x, y, z). */
    private fun sample(x: Float, y: Float, z: Float, out: FloatArray) {
        var r: Float; var g: Float; var b: Float
        if (y >= 0f) {
            val t = y.pow(0.45f)
            r = 0.085f + (0.008f - 0.085f) * t
            g = 0.085f + (0.012f - 0.085f) * t
            b = 0.150f + (0.030f - 0.150f) * t
        } else {
            // wet ground: dark, slightly tinted by the horizon
            val t = min(1f, -y * 4f)
            r = 0.085f + (0.012f - 0.085f) * t
            g = 0.085f + (0.014f - 0.085f) * t
            b = 0.150f + (0.020f - 0.150f) * t
        }
        // light-pollution band hugging the horizon: teal ahead (-z), orange behind (+z)
        val band = exp(-kotlin.math.abs(y) * 7f)
        val ahead = 0.5f - 0.5f * z
        r += band * (0.55f + (0.06f - 0.55f) * ahead) * 0.55f
        g += band * (0.26f + (0.42f - 0.26f) * ahead) * 0.55f
        b += band * (0.10f + (0.52f - 0.10f) * ahead) * 0.55f
        for (l in lobes) {
            val d = x * l.dx + y * l.dy + z * l.dz
            if (d > 0.6f) {
                val k = exp((d - 1f) * l.tight)
                r += l.r * k; g += l.g * k; b += l.b * k
            }
        }
        out[0] = r; out[1] = g; out[2] = b
    }

    init {
        var levels = 1
        while ((size shr levels) >= 1) levels++

        cubemap = Texture.Builder()
            .width(size).height(size).levels(levels)
            .sampler(Texture.Sampler.SAMPLER_CUBEMAP)
            .format(Texture.InternalFormat.RGBA16F)
            .build(engine)

        // level 0: evaluate the sky for each texel of each face (+x, -x, +y, -y, +z, -z)
        var faces = Array(6) { FloatArray(size * size * 3) }
        val rgb = FloatArray(3)
        for (f in 0 until 6) {
            val dst = faces[f]
            for (row in 0 until size) {
                val t = 2f * (row + 0.5f) / size - 1f
                for (col in 0 until size) {
                    val s = 2f * (col + 0.5f) / size - 1f
                    var x: Float; var y: Float; var z: Float
                    when (f) {
                        0 -> { x = 1f; y = -t; z = -s }
                        1 -> { x = -1f; y = -t; z = s }
                        2 -> { x = s; y = 1f; z = t }
                        3 -> { x = s; y = -1f; z = -t }
                        4 -> { x = s; y = -t; z = 1f }
                        else -> { x = -s; y = -t; z = -1f }
                    }
                    val l = sqrt(x * x + y * y + z * z)
                    sample(x / l, y / l, z / l, rgb)
                    val o = (row * size + col) * 3
                    dst[o] = rgb[0]; dst[o + 1] = rgb[1]; dst[o + 2] = rgb[2]
                }
            }
        }

        var dim = size
        for (level in 0 until levels) {
            val faceBytes = dim * dim * 4 * 4
            val buffer = ByteBuffer.allocateDirect(faceBytes * 6).order(ByteOrder.nativeOrder())
            for (f in 0 until 6) {
                val src = faces[f]
                for (i in 0 until dim * dim) {
                    buffer.putFloat(src[i * 3]); buffer.putFloat(src[i * 3 + 1]); buffer.putFloat(src[i * 3 + 2])
                    buffer.putFloat(1f)
                }
            }
            buffer.flip()
            // cubemap upload: the six faces are consecutive "layers" (z = 0..5)
            cubemap.setImage(
                engine, level, 0, 0, 0, dim, dim, 6,
                Texture.PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.FLOAT)
            )
            if (dim > 1) {
                // box-filter down to the next (rougher) level
                val nd = dim / 2
                val next = Array(6) { FloatArray(nd * nd * 3) }
                for (f in 0 until 6) {
                    val src = faces[f]; val dst = next[f]
                    for (y in 0 until nd) for (x in 0 until nd) for (ch in 0 until 3) {
                        val a = src[((y * 2) * dim + x * 2) * 3 + ch]
                        val b = src[((y * 2) * dim + x * 2 + 1) * 3 + ch]
                        val c2 = src[((y * 2 + 1) * dim + x * 2) * 3 + ch]
                        val d = src[((y * 2 + 1) * dim + x * 2 + 1) * 3 + ch]
                        // clamp the hot lobes a little more at every level so rough
                        // surfaces receive a soft glow instead of fireflies
                        dst[(y * nd + x) * 3 + ch] = min((a + b + c2 + d) * 0.25f, max(1.5f, 6f - level))
                    }
                }
                faces = next
                dim = nd
            }
        }

        // 2-band spherical harmonics, already in Filament's pre-scaled form:
        // irradiance(n) = sh0 + sh1 * n.y + sh2 * n.z + sh3 * n.x
        val sh = floatArrayOf(
            0.220f, 0.260f, 0.380f,   // ambient
            0.070f, 0.085f, 0.140f,   // brighter from above
            0.030f, -0.010f, -0.035f, // warm behind, cool ahead
            0.000f, 0.000f, 0.000f
        )
        indirectLight = IndirectLight.Builder()
            .reflections(cubemap)
            .irradiance(2, sh)
            .intensity(1f)
            .build(engine)

        skybox = Skybox.Builder()
            .environment(cubemap)
            .intensity(1f)
            .build(engine)
    }
}
