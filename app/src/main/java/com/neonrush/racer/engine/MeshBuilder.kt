package com.neonrush.racer.engine

import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.VertexBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** GPU mesh: one interleaved vertex buffer + index buffer and its local bounds. */
class Mesh(
    val vertexBuffer: VertexBuffer,
    val indexBuffer: IndexBuffer,
    val indexCount: Int,
    val bounds: Box
)

/** Packs linear RGBA floats into the UBYTE4 vertex colour (R in the lowest byte). */
fun rgba(r: Float, g: Float, b: Float, a: Float = 1f): Int {
    val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    val ai = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    return (ai shl 24) or (bi shl 16) or (gi shl 8) or ri
}

/**
 * Procedural mesh assembler. Every mesh in the game shares one vertex layout
 * (position, tangent-frame quaternion, uv0, colour = 40 bytes) so any material can
 * be bound to any mesh, and whole city blocks can be batched into single draw calls.
 */
class MeshBuilder(initialVertices: Int = 256) {
    private var v = FloatArray(initialVertices * FLOATS)
    private var c = IntArray(initialVertices)
    private var idx = IntArray(initialVertices * 2)
    private val q = FloatArray(4)

    var vertexCount = 0
        private set
    var indexCount = 0
        private set

    /** Colour applied to subsequently emitted vertices. */
    var color: Int = WHITE

    /** Metres-to-UV factor for shapes that derive UVs from their size. */
    var uvScale = 1f

    /** When set (not NaN) every emitted vertex uses this exact UV, e.g. an atlas cell centre. */
    var fixedU = Float.NaN
    var fixedV = 0f

    private var minX = Float.MAX_VALUE
    private var minY = Float.MAX_VALUE
    private var minZ = Float.MAX_VALUE
    private var maxX = -Float.MAX_VALUE
    private var maxY = -Float.MAX_VALUE
    private var maxZ = -Float.MAX_VALUE

    fun fixedUv(u: Float, v: Float): MeshBuilder {
        fixedU = u; fixedV = v
        return this
    }

    fun freeUv(): MeshBuilder {
        fixedU = Float.NaN
        return this
    }

    fun vertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        tx: Float, ty: Float, tz: Float,
        u: Float, vv: Float
    ): Int {
        if (vertexCount == c.size) {
            v = v.copyOf(v.size * 2)
            c = c.copyOf(c.size * 2)
        }
        tangentFrame(nx, ny, nz, tx, ty, tz, q)
        val o = vertexCount * FLOATS
        v[o] = x; v[o + 1] = y; v[o + 2] = z
        v[o + 3] = q[0]; v[o + 4] = q[1]; v[o + 5] = q[2]; v[o + 6] = q[3]
        if (fixedU.isNaN()) {
            v[o + 7] = u; v[o + 8] = vv
        } else {
            v[o + 7] = fixedU; v[o + 8] = fixedV
        }
        c[vertexCount] = color
        minX = min(minX, x); minY = min(minY, y); minZ = min(minZ, z)
        maxX = max(maxX, x); maxY = max(maxY, y); maxZ = max(maxZ, z)
        return vertexCount++
    }

    fun tri(a: Int, b: Int, cc: Int) {
        if (indexCount + 3 > idx.size) idx = idx.copyOf(idx.size * 2)
        idx[indexCount++] = a
        idx[indexCount++] = b
        idx[indexCount++] = cc
    }

    /**
     * Quad with explicit per-corner UVs. Corners are counter-clockwise seen from the
     * front: a = bottom-left, b = bottom-right, c = top-right, d = top-left.
     */
    fun quadUV(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        ua: Float, va: Float, ub: Float, vb: Float,
        uc: Float, vc: Float, ud: Float, vd: Float
    ) {
        val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
        var e2x = dx - ax; var e2y = dy - ay; var e2z = dz - az
        var nx = e1y * e2z - e1z * e2y
        var ny = e1z * e2x - e1x * e2z
        var nz = e1x * e2y - e1y * e2x
        var nl = sqrt(nx * nx + ny * ny + nz * nz)
        if (nl < 1e-9f) {
            // a and d coincide (wedge tip): take the normal from the b-c edge instead
            e2x = cx - bx; e2y = cy - by; e2z = cz - bz
            nx = e1y * e2z - e1z * e2y
            ny = e1z * e2x - e1x * e2z
            nz = e1x * e2y - e1y * e2x
            nl = sqrt(nx * nx + ny * ny + nz * nz)
            if (nl < 1e-9f) return
        }
        nx /= nl; ny /= nl; nz /= nl
        val tl = sqrt(e1x * e1x + e1y * e1y + e1z * e1z)
        if (tl < 1e-9f) return
        val tx = e1x / tl; val ty = e1y / tl; val tz = e1z / tl
        val i0 = vertex(ax, ay, az, nx, ny, nz, tx, ty, tz, ua, va)
        val i1 = vertex(bx, by, bz, nx, ny, nz, tx, ty, tz, ub, vb)
        val i2 = vertex(cx, cy, cz, nx, ny, nz, tx, ty, tz, uc, vc)
        val i3 = vertex(dx, dy, dz, nx, ny, nz, tx, ty, tz, ud, vd)
        tri(i0, i1, i2)
        tri(i0, i2, i3)
    }

    /** Quad mapped to the UV rectangle (u0,v0) at the bottom edge to (u1,v1) at the top edge. */
    fun quad(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 1f
    ) = quadUV(ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, u0, v0, u1, v0, u1, v1, u0, v1)

    private fun faceOf(p: FloatArray, a: Int, b: Int, cc: Int, d: Int) {
        val ax = p[a * 3]; val ay = p[a * 3 + 1]; val az = p[a * 3 + 2]
        val bx = p[b * 3]; val by = p[b * 3 + 1]; val bz = p[b * 3 + 2]
        val cx = p[cc * 3]; val cy = p[cc * 3 + 1]; val cz = p[cc * 3 + 2]
        val dx = p[d * 3]; val dy = p[d * 3 + 1]; val dz = p[d * 3 + 2]
        val w = sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az)) * uvScale
        val h = sqrt((dx - ax) * (dx - ax) + (dy - ay) * (dy - ay) + (dz - az) * (dz - az)) * uvScale
        quad(ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, 0f, 0f, w, h)
    }

    /**
     * Six-sided solid from 8 corners (24 floats). Corner order: bottom ring
     * 0 left-front, 1 right-front, 2 right-back, 3 left-back, then the same for the
     * top ring (4..7). Front is -Z, left is -X. [faces] is a bit mask of [F_*] flags.
     */
    fun hexa(p: FloatArray, faces: Int = F_ALL) {
        if (faces and F_FRONT != 0) faceOf(p, 1, 0, 4, 5)
        if (faces and F_BACK != 0) faceOf(p, 3, 2, 6, 7)
        if (faces and F_RIGHT != 0) faceOf(p, 2, 1, 5, 6)
        if (faces and F_LEFT != 0) faceOf(p, 0, 3, 7, 4)
        if (faces and F_TOP != 0) faceOf(p, 7, 6, 5, 4)
        if (faces and F_BOTTOM != 0) faceOf(p, 0, 1, 2, 3)
    }

    private val tmp = FloatArray(24)

    /** Axis-aligned box from centre and half extents. */
    fun box(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float, faces: Int = F_ALL) {
        val p = tmp
        put(p, 0, cx - hx, cy - hy, cz - hz); put(p, 1, cx + hx, cy - hy, cz - hz)
        put(p, 2, cx + hx, cy - hy, cz + hz); put(p, 3, cx - hx, cy - hy, cz + hz)
        put(p, 4, cx - hx, cy + hy, cz - hz); put(p, 5, cx + hx, cy + hy, cz - hz)
        put(p, 6, cx + hx, cy + hy, cz + hz); put(p, 7, cx - hx, cy + hy, cz + hz)
        hexa(p, faces)
    }

    /**
     * Symmetric body segment between a front station (z0) and a back station (z1).
     * Each station has a bottom height/half-width and a top height/half-width, which is
     * enough to sculpt wedge-shaped car bodies and tapered cabins.
     */
    fun seg(
        z0: Float, z1: Float,
        yb0: Float, yb1: Float, yt0: Float, yt1: Float,
        wb0: Float, wb1: Float, wt0: Float, wt1: Float,
        faces: Int = F_ALL, xOffset: Float = 0f
    ) {
        val p = tmp
        put(p, 0, xOffset - wb0, yb0, z0); put(p, 1, xOffset + wb0, yb0, z0)
        put(p, 2, xOffset + wb1, yb1, z1); put(p, 3, xOffset - wb1, yb1, z1)
        put(p, 4, xOffset - wt0, yt0, z0); put(p, 5, xOffset + wt0, yt0, z0)
        put(p, 6, xOffset + wt1, yt1, z1); put(p, 7, xOffset - wt1, yt1, z1)
        hexa(p, faces)
    }

    private fun put(p: FloatArray, i: Int, x: Float, y: Float, z: Float) {
        p[i * 3] = x; p[i * 3 + 1] = y; p[i * 3 + 2] = z
    }

    /** Cylinder whose axis runs along X (wheels, coins after a rotation). */
    fun cylinderX(
        cx: Float, cy: Float, cz: Float, radius: Float, halfWidth: Float, segments: Int,
        side: Boolean = true, caps: Boolean = true
    ) {
        if (side) {
            val base = vertexCount
            for (i in 0..segments) {
                val a = (i.toFloat() / segments) * TWO_PI
                val ny = cos(a); val nz = sin(a)
                val t = i.toFloat() / segments
                vertex(cx - halfWidth, cy + ny * radius, cz + nz * radius, 0f, ny, nz, 1f, 0f, 0f, 0f, t)
                vertex(cx + halfWidth, cy + ny * radius, cz + nz * radius, 0f, ny, nz, 1f, 0f, 0f, 1f, t)
            }
            for (i in 0 until segments) {
                val l0 = base + i * 2; val r0 = l0 + 1
                val l1 = l0 + 2; val r1 = l0 + 3
                tri(l0, r1, r0)
                tri(l0, l1, r1)
            }
        }
        if (caps) {
            for (sgn in intArrayOf(1, -1)) {
                val x = cx + halfWidth * sgn
                val center = vertex(x, cy, cz, sgn.toFloat(), 0f, 0f, 0f, 0f, 1f, 0.5f, 0.5f)
                val ring = vertexCount
                for (i in 0..segments) {
                    val a = (i.toFloat() / segments) * TWO_PI
                    val y = cos(a); val z = sin(a)
                    vertex(x, cy + y * radius, cz + z * radius, sgn.toFloat(), 0f, 0f, 0f, 0f, 1f, 0.5f + 0.5f * z, 0.5f + 0.5f * y)
                }
                for (i in 0 until segments) {
                    if (sgn > 0) tri(center, ring + i, ring + i + 1) else tri(center, ring + i + 1, ring + i)
                }
            }
        }
    }

    // ---- read-back used by the unit tests -----------------------------------------

    /** x, y, z of vertex [i]. */
    fun position(i: Int): FloatArray = floatArrayOf(v[i * FLOATS], v[i * FLOATS + 1], v[i * FLOATS + 2])

    /** Tangent-frame quaternion (x, y, z, w) of vertex [i]. */
    fun tangentQuat(i: Int): FloatArray =
        floatArrayOf(v[i * FLOATS + 3], v[i * FLOATS + 4], v[i * FLOATS + 5], v[i * FLOATS + 6])

    /** u, v of vertex [i]. */
    fun uv(i: Int): FloatArray = floatArrayOf(v[i * FLOATS + 7], v[i * FLOATS + 8])

    fun index(i: Int): Int = idx[i]

    /** Uploads to the GPU. Returns null for an empty builder so callers can skip it. */
    fun build(engine: Engine): Mesh? {
        if (indexCount == 0 || vertexCount == 0) return null
        val vb = ByteBuffer.allocateDirect(vertexCount * STRIDE).order(ByteOrder.nativeOrder())
        for (i in 0 until vertexCount) {
            val o = i * FLOATS
            for (k in 0 until FLOATS) vb.putFloat(v[o + k])
            vb.putInt(c[i])
        }
        vb.flip()

        val vertexBuffer = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertexCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, STRIDE)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, STRIDE)
            .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 28, STRIDE)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.UBYTE4, 36, STRIDE)
            .normalized(VertexBuffer.VertexAttribute.COLOR)
            .build(engine)
        vertexBuffer.setBufferAt(engine, 0, vb)

        val small = vertexCount <= 65535
        val ib = ByteBuffer.allocateDirect(indexCount * (if (small) 2 else 4)).order(ByteOrder.nativeOrder())
        if (small) for (i in 0 until indexCount) ib.putShort(idx[i].toShort())
        else for (i in 0 until indexCount) ib.putInt(idx[i])
        ib.flip()
        val indexBuffer = IndexBuffer.Builder()
            .indexCount(indexCount)
            .bufferType(if (small) IndexBuffer.Builder.IndexType.USHORT else IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        indexBuffer.setBuffer(engine, ib)

        val bounds = Box(
            (minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f,
            max((maxX - minX) * 0.5f, 0.01f), max((maxY - minY) * 0.5f, 0.01f), max((maxZ - minZ) * 0.5f, 0.01f)
        )
        return Mesh(vertexBuffer, indexBuffer, indexCount, bounds)
    }

    companion object {
        const val FLOATS = 9
        const val STRIDE = 40
        const val TWO_PI = 6.2831855f
        val WHITE = rgba(1f, 1f, 1f, 1f)

        const val F_FRONT = 1
        const val F_BACK = 2
        const val F_LEFT = 4
        const val F_RIGHT = 8
        const val F_TOP = 16
        const val F_BOTTOM = 32
        const val F_ALL = 63

        /**
         * Encodes the tangent frame (t, n x t, n) as the quaternion Filament expects in
         * the TANGENTS attribute. w is kept positive (no mirrored bitangent).
         */
        fun tangentFrame(
            nx: Float, ny: Float, nz: Float,
            tx0: Float, ty0: Float, tz0: Float,
            out: FloatArray
        ) {
            // bitangent = n x t, then re-derive t so the frame is orthonormal
            var bx = ny * tz0 - nz * ty0
            var by = nz * tx0 - nx * tz0
            var bz = nx * ty0 - ny * tx0
            var bl = sqrt(bx * bx + by * by + bz * bz)
            if (bl < 1e-6f) {
                // tangent parallel to normal: pick any perpendicular axis
                val ux = if (kotlin.math.abs(ny) < 0.9f) 0f else 1f
                val uy = if (kotlin.math.abs(ny) < 0.9f) 1f else 0f
                bx = ny * 0f - nz * uy
                by = nz * ux - nx * 0f
                bz = nx * uy - ny * ux
                bl = sqrt(bx * bx + by * by + bz * bz)
            }
            bx /= bl; by /= bl; bz /= bl
            val tx = by * nz - bz * ny
            val ty = bz * nx - bx * nz
            val tz = bx * ny - by * nx

            val m00 = tx; val m01 = bx; val m02 = nx
            val m10 = ty; val m11 = by; val m12 = ny
            val m20 = tz; val m21 = bz; val m22 = nz
            val trace = m00 + m11 + m22
            var x: Float; var y: Float; var z: Float; var w: Float
            if (trace > 0f) {
                val s = sqrt(trace + 1f) * 2f
                w = 0.25f * s; x = (m21 - m12) / s; y = (m02 - m20) / s; z = (m10 - m01) / s
            } else if (m00 > m11 && m00 > m22) {
                val s = sqrt(1f + m00 - m11 - m22) * 2f
                w = (m21 - m12) / s; x = 0.25f * s; y = (m01 + m10) / s; z = (m02 + m20) / s
            } else if (m11 > m22) {
                val s = sqrt(1f + m11 - m00 - m22) * 2f
                w = (m02 - m20) / s; x = (m01 + m10) / s; y = 0.25f * s; z = (m12 + m21) / s
            } else {
                val s = sqrt(1f + m22 - m00 - m11) * 2f
                w = (m10 - m01) / s; x = (m02 + m20) / s; y = (m12 + m21) / s; z = 0.25f * s
            }
            if (w < 0f) { x = -x; y = -y; z = -z; w = -w }
            if (w < 1e-4f) w = 1e-4f
            val l = sqrt(x * x + y * y + z * z + w * w)
            out[0] = x / l; out[1] = y / l; out[2] = z / l; out[3] = w / l
        }
    }
}
