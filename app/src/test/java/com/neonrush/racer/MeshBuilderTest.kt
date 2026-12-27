package com.neonrush.racer

import com.neonrush.racer.engine.MeshBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Filament culls back faces and reads normals from the tangent quaternion, so a wrong
 * winding or frame shows up as a missing or black surface. These tests pin both down.
 */
class MeshBuilderTest {

    private fun triNormal(b: MeshBuilder, t: Int): FloatArray {
        val p0 = b.position(b.index(t * 3)); val p1 = b.position(b.index(t * 3 + 1)); val p2 = b.position(b.index(t * 3 + 2))
        val ax = p1[0] - p0[0]; val ay = p1[1] - p0[1]; val az = p1[2] - p0[2]
        val bx = p2[0] - p0[0]; val by = p2[1] - p0[1]; val bz = p2[2] - p0[2]
        val n = floatArrayOf(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx)
        val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
        return floatArrayOf(n[0] / l, n[1] / l, n[2] / l)
    }

    private fun centroid(b: MeshBuilder, t: Int): FloatArray {
        val c = FloatArray(3)
        for (k in 0 until 3) {
            val p = b.position(b.index(t * 3 + k))
            c[0] += p[0] / 3f; c[1] += p[1] / 3f; c[2] += p[2] / 3f
        }
        return c
    }

    /** Normal encoded in the quaternion: q rotates +Z onto the surface normal. */
    private fun quatNormal(q: FloatArray): FloatArray {
        val x = q[0]; val y = q[1]; val z = q[2]; val w = q[3]
        return floatArrayOf(2f * (x * z + w * y), 2f * (y * z - w * x), 1f - 2f * (x * x + y * y))
    }

    private fun assertOutward(b: MeshBuilder, cx: Float, cy: Float, cz: Float) {
        assertTrue(b.indexCount > 0)
        for (t in 0 until b.indexCount / 3) {
            val n = triNormal(b, t)
            val c = centroid(b, t)
            val d = n[0] * (c[0] - cx) + n[1] * (c[1] - cy) + n[2] * (c[2] - cz)
            assertTrue("triangle $t faces inward (dot=$d)", d > 0f)
        }
    }

    private fun assertFramesMatchGeometry(b: MeshBuilder, tolerance: Float = 1e-3f) {
        for (t in 0 until b.indexCount / 3) {
            val n = triNormal(b, t)
            for (k in 0 until 3) {
                val q = b.tangentQuat(b.index(t * 3 + k))
                assertTrue("w must be positive", q[3] > 0f)
                val qn = quatNormal(q)
                for (a in 0 until 3) assertEquals("triangle $t axis $a", n[a], qn[a], tolerance)
            }
        }
    }

    @Test
    fun boxFacesPointOutwardWithMatchingTangentFrames() {
        val b = MeshBuilder()
        b.box(1f, 2f, -3f, 0.5f, 1f, 2f)
        assertEquals(24, b.vertexCount)
        assertEquals(36, b.indexCount)
        assertOutward(b, 1f, 2f, -3f)
        assertFramesMatchGeometry(b)
    }

    @Test
    fun taperedSegmentFacesPointOutward() {
        val b = MeshBuilder()
        // the bonnet of the player car
        b.seg(-1.70f, -0.60f, 0.20f, 0.20f, 0.58f, 0.72f, 0.93f, 0.95f, 0.90f, 0.93f)
        assertOutward(b, 0f, 0.42f, -1.15f)
        assertFramesMatchGeometry(b, 6e-2f)   // tapered sides are slightly non-planar: one flat normal per quad
    }

    @Test
    fun wedgeWithCollapsedEdgeStillProducesValidFaces() {
        val b = MeshBuilder()
        // windscreen: the front top edge almost meets the front bottom edge
        b.seg(-0.58f, 0.12f, 0.72f, 0.74f, 0.72f, 1.13f, 0.84f, 0.84f, 0.84f, 0.66f)
        for (i in 0 until b.vertexCount) {
            val q = b.tangentQuat(i)
            assertTrue(q.all { !it.isNaN() })
            assertEquals(1f, sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]), 1e-3f)
        }
    }

    @Test
    fun cylinderFacesPointOutward() {
        val b = MeshBuilder()
        b.cylinderX(0.5f, 0.34f, 1f, 0.34f, 0.14f, 20)
        assertOutward(b, 0.5f, 0.34f, 1f)
    }

    @Test
    fun roadQuadFacesUpWithTangentAlongU() {
        val b = MeshBuilder()
        b.quad(-8f, 0f, 0f, 8f, 0f, 0f, 8f, 0f, -60f, -8f, 0f, -60f, 0f, 0f, 1f, 5f)
        val n = triNormal(b, 0)
        assertEquals(1f, n[1], 1e-5f)
        // identity-like frame: tangent = +X, so the asphalt normal map is not mirrored
        val q = b.tangentQuat(0)
        val tangentX = 1f - 2f * (q[1] * q[1] + q[2] * q[2])
        assertEquals(1f, tangentX, 1e-4f)
        assertEquals(0f, b.uv(0)[0], 0f); assertEquals(1f, b.uv(1)[0], 0f); assertEquals(5f, b.uv(2)[1], 0f)
    }

    @Test
    fun fixedUvOverridesEveryVertex() {
        val b = MeshBuilder().fixedUv(0.25f, 0.75f)
        b.box(0f, 0f, 0f, 1f, 1f, 1f)
        for (i in 0 until b.vertexCount) {
            assertTrue(abs(b.uv(i)[0] - 0.25f) < 1e-6f && abs(b.uv(i)[1] - 0.75f) < 1e-6f)
        }
    }
}
