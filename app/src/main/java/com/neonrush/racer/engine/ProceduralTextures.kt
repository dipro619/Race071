package com.neonrush.racer.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.google.android.filament.Engine
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** UV rectangles (u0, v0, u1, v1) of the 2x2 sprite atlas. */
object SpriteUv {
    val GLOW = floatArrayOf(0.004f, 0.004f, 0.496f, 0.496f)
    val STREAK = floatArrayOf(0.504f, 0.004f, 0.996f, 0.496f)
    val FLAME = floatArrayOf(0.004f, 0.504f, 0.496f, 0.996f)
    val BLOB = floatArrayOf(0.504f, 0.504f, 0.996f, 0.996f)
}

/** Layout of the neon sign atlas: 2 columns x 8 rows, the last cell is solid white. */
object SignAtlas {
    const val COLS = 2
    const val ROWS = 8
    const val SIGN_COUNT = 15
    const val WHITE_U = 0.75f
    const val WHITE_V = 0.9375f
}

/** Layout of the player livery texture (four quadrants). */
object LiveryUv {
    const val PLAIN_U = 0.25f
    const val PLAIN_V = 0.25f
    /** "07" roundel: (u0, vTop, u1, vBottom). */
    val NUMBER = floatArrayOf(0.52f, 0.02f, 0.98f, 0.48f)
    /** Twin racing stripes running along v. */
    val STRIPES = floatArrayOf(0.02f, 0.52f, 0.48f, 0.98f)
}

/**
 * Every texture in the game is synthesised here at start-up - nothing is downloaded
 * and no image files ship in the APK. PBR sets are written straight into byte
 * buffers (alpha carries roughness, so Bitmap's premultiplication must be avoided);
 * text-based textures (signs, livery) are drawn with android.graphics on a Bitmap.
 */
class ProceduralTextures(private val engine: Engine) {

    val repeat = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT
    ).apply { anisotropy = 4f }

    val clamp = TextureSampler(
        TextureSampler.MinFilter.LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE
    )

    val asphalt: Texture = makeAsphalt(1024)
    val asphaltNormal: Texture = makeAsphaltNormal(512)
    val puddles: Texture = makePuddles(512)
    val brick: Texture = makeBrick(512)
    val rust: Texture = makeRustyMetal(256)
    val carbon: Texture = makeCarbonWeave(256)
    val droplets: Texture = makeDroplets(512)
    val paving: Texture = makePaving(256)
    val windows: Texture = makeWindows()
    val signs: Texture = makeSigns()
    val livery: Texture = makeLivery()
    val sprites: Texture = makeSprites()
    val white: Texture = solid(255, 255, 255, 255, srgb = true)
    val black: Texture = solid(0, 0, 0, 255, srgb = false)

    // ------------------------------------------------------------------ helpers

    private fun bytes(w: Int, h: Int): ByteBuffer =
        ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())

    private fun ByteBuffer.px(r: Float, g: Float, b: Float, a: Float) {
        put((r.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
        put((g.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
        put((b.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
        put((a.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
    }

    private fun upload(w: Int, h: Int, data: ByteBuffer, srgb: Boolean, mips: Boolean): Texture {
        data.rewind()
        val tex = Texture.Builder()
            .width(w).height(h)
            .levels(if (mips) 0xff else 1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(if (srgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8)
            .build(engine)
        tex.setImage(engine, 0, Texture.PixelBufferDescriptor(data, Texture.Format.RGBA, Texture.Type.UBYTE))
        if (mips) tex.generateMipmaps(engine)
        return tex
    }

    private fun solid(r: Int, g: Int, b: Int, a: Int, srgb: Boolean): Texture {
        val buf = bytes(2, 2)
        repeat(4) { buf.put(r.toByte()); buf.put(g.toByte()); buf.put(b.toByte()); buf.put(a.toByte()) }
        return upload(2, 2, buf, srgb, mips = false)
    }

    private fun fromBitmap(bmp: Bitmap): Texture {
        val buf = bytes(bmp.width, bmp.height)
        bmp.copyPixelsToBuffer(buf)
        val tex = upload(bmp.width, bmp.height, buf, srgb = true, mips = true)
        bmp.recycle()
        return tex
    }

    private fun hash(x: Int, y: Int, seed: Int): Float {
        var h = x * 374761393 + y * 668265263 + seed * 1274126177
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    /** Value noise that tiles every [period] lattice cells. */
    private fun vnoise(x: Float, y: Float, period: Int, seed: Int): Float {
        val xf = floor(x); val yf = floor(y)
        val xi = xf.toInt(); val yi = yf.toInt()
        val fx = x - xf; val fy = y - yf
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)
        val x0 = Math.floorMod(xi, period); val x1 = Math.floorMod(xi + 1, period)
        val y0 = Math.floorMod(yi, period); val y1 = Math.floorMod(yi + 1, period)
        val a = hash(x0, y0, seed); val b = hash(x1, y0, seed)
        val c = hash(x0, y1, seed); val d = hash(x1, y1, seed)
        val top = a + (b - a) * sx
        val bot = c + (d - c) * sx
        return top + (bot - top) * sy
    }

    /** Tiling fractal noise over u, v in [0, 1). */
    private fun fbm(u: Float, v: Float, basePeriod: Int, octaves: Int, seed: Int): Float {
        var amp = 0.5f; var p = basePeriod; var sum = 0f; var norm = 0f
        for (o in 0 until octaves) {
            sum += amp * vnoise(u * p, v * p, p, seed + o * 17)
            norm += amp
            amp *= 0.5f
            p *= 2
        }
        return sum / norm
    }

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** Tangent-space normal map from a tiling height field. */
    private fun normalFromHeight(h: FloatArray, size: Int, strength: Float, alpha: FloatArray? = null): ByteBuffer {
        val buf = bytes(size, size)
        for (y in 0 until size) for (x in 0 until size) {
            val l = h[y * size + Math.floorMod(x - 1, size)]
            val r = h[y * size + Math.floorMod(x + 1, size)]
            val d = h[Math.floorMod(y - 1, size) * size + x]
            val u = h[Math.floorMod(y + 1, size) * size + x]
            var nx = (l - r) * strength
            var ny = (d - u) * strength
            val len = sqrt(nx * nx + ny * ny + 1f)
            nx /= len; ny /= len
            buf.px(nx * 0.5f + 0.5f, ny * 0.5f + 0.5f, 1f / len * 0.5f + 0.5f, alpha?.get(y * size + x) ?: 1f)
        }
        return buf
    }

    // ------------------------------------------------------------------ road

    /**
     * Road albedo covering the full 16 m carriageway width (u) by 12 m (v):
     * aggregate grain, patchy wear, tyre tracks, edge lines and dashed lane dividers.
     * Alpha = base roughness. Values are authored directly in sRGB.
     */
    private fun makeAsphalt(size: Int): Texture {
        val buf = bytes(size, size)
        for (y in 0 until size) {
            val v = y / size.toFloat()
            val dashOn = (v * 2f - floor(v * 2f)) < 0.5f
            for (x in 0 until size) {
                val u = x / size.toFloat()
                val xm = u * 16f - 8f
                val ax = abs(xm)
                val patch = fbm(u, v, 6, 4, 11)
                val grain = hash(x, y, 3)
                var g = 0.20f + 0.10f * patch + 0.08f * (grain - 0.5f)
                var rough = 0.95f

                if (ax < 7f) {
                    // two polished wheel tracks per lane
                    val lane = (xm + 7f) / 3.5f
                    val f = lane - floor(lane)
                    val track = max(1f - abs(f - 0.27f) / 0.11f, 1f - abs(f - 0.73f) / 0.11f).coerceIn(0f, 1f)
                    g -= 0.035f * track
                    rough -= 0.12f * track
                } else if (ax > 7.2f) {
                    g *= 0.78f
                }

                var r = g * 0.96f; var gg = g; var b = g * 1.07f

                var paint = 0f
                if (abs(ax - 7f) < 0.085f) paint = 1f
                else if (dashOn && (ax < 0.075f || abs(ax - 3.5f) < 0.075f)) paint = 1f
                if (paint > 0f) {
                    val wear = 0.5f + 0.5f * smooth(0.30f, 0.65f, fbm(u, v, 24, 3, 5))
                    paint *= wear * (0.8f + 0.2f * grain)
                    r = mix(r, 0.86f, paint); gg = mix(gg, 0.86f, paint); b = mix(b, 0.80f, paint)
                    rough = mix(rough, 0.6f, paint)
                }
                buf.px(r, gg, b, rough)
            }
        }
        return upload(size, size, buf, srgb = true, mips = true)
    }

    private fun makeAsphaltNormal(size: Int): Texture {
        val h = FloatArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            val u = x / size.toFloat(); val v = y / size.toFloat()
            h[y * size + x] = 0.55f * vnoise(u * 128f, v * 128f, 128, 21) +
                0.30f * vnoise(u * 64f, v * 64f, 64, 22) + 0.15f * hash(x, y, 23)
        }
        return upload(size, size, normalFromHeight(h, size, 2.2f), srgb = false, mips = true)
    }

    /** R = standing-water mask (thresholded in the shader), G = damp/dry roughness variation. */
    private fun makePuddles(size: Int): Texture {
        val buf = bytes(size, size)
        for (y in 0 until size) for (x in 0 until size) {
            val u = x / size.toFloat(); val v = y / size.toFloat()
            val p = fbm(u, v, 4, 5, 31)
            val d = fbm(u, v, 12, 3, 37)
            buf.px(smooth(0.2f, 0.8f, p), d, 0f, 1f)
        }
        return upload(size, size, buf, srgb = false, mips = true)
    }

    // ------------------------------------------------------------------ city surfaces

    private fun makeBrick(size: Int): Texture {
        val buf = bytes(size, size)
        val rows = 16; val perRow = 8
        val bh = size / rows; val bw = size / perRow
        for (y in 0 until size) {
            val row = y / bh
            val offset = if (row % 2 == 0) 0 else bw / 2
            for (x in 0 until size) {
                val xx = Math.floorMod(x + offset, size)
                val col = xx / bw
                val inX = xx % bw; val inY = y % bh
                val mortar = inX < 3 || inY < 3
                val n = hash(x, y, 41)
                if (mortar) {
                    val m = 0.26f + 0.06f * n
                    buf.px(m, m, m * 0.98f, 0.96f)
                } else {
                    val tone = 0.75f + 0.5f * hash(col, row, 43)
                    val stain = 0.85f + 0.3f * fbm(x / size.toFloat(), y / size.toFloat(), 4, 3, 47)
                    val k = tone * stain * (0.94f + 0.12f * n)
                    buf.px(0.46f * k, 0.40f * k, 0.37f * k, 0.78f + 0.12f * n)
                }
            }
        }
        return upload(size, size, buf, srgb = true, mips = true)
    }

    private fun makeRustyMetal(size: Int): Texture {
        val buf = bytes(size, size)
        for (y in 0 until size) for (x in 0 until size) {
            val u = x / size.toFloat(); val v = y / size.toFloat()
            val n = fbm(u, v, 4, 5, 51)
            val streak = vnoise(u * 48f, v * 3f, 48, 53)
            val rust = smooth(0.42f, 0.66f, n * 0.75f + streak * 0.25f)
            val g = hash(x, y, 55)
            val mr = 0.36f + 0.05f * g; val mg = 0.38f + 0.05f * g; val mb = 0.42f + 0.05f * g
            val rr = 0.46f + 0.12f * g; val rg = 0.21f + 0.08f * g; val rb = 0.09f + 0.04f * g
            buf.px(mix(mr, rr, rust), mix(mg, rg, rust), mix(mb, rb, rust), mix(0.38f, 0.92f, rust))
        }
        return upload(size, size, buf, srgb = true, mips = true)
    }

    /** 2x2 twill carbon-fibre weave; the sine profile fakes the anisotropic tow highlight. */
    private fun makeCarbonWeave(size: Int): Texture {
        val buf = bytes(size, size)
        val cell = size / 16
        for (y in 0 until size) for (x in 0 until size) {
            val cx = x / cell; val cy = y / cell
            val warp = Math.floorMod(cx + cy, 4) < 2
            val along = (if (warp) y % cell else x % cell) / cell.toFloat()
            val across = (if (warp) x % cell else y % cell) / cell.toFloat()
            val tow = sin(along * 3.14159f)
            val fibre = 0.5f + 0.5f * sin(across * 6.28318f * 3f)
            val edge = if (across < 0.08f || across > 0.92f) 0.6f else 1f
            val l = (0.07f + 0.16f * tow * (0.75f + 0.25f * fibre)) * edge
            buf.px(l, l, l * 1.06f, 0.42f - 0.2f * tow)
        }
        return upload(size, size, buf, srgb = true, mips = true)
    }

    private fun makePaving(size: Int): Texture {
        val buf = bytes(size, size)
        val tile = size / 4
        for (y in 0 until size) for (x in 0 until size) {
            val u = x / size.toFloat(); val v = y / size.toFloat()
            val joint = x % tile < 2 || y % tile < 2
            val n = fbm(u, v, 8, 4, 61)
            val g = hash(x, y, 63)
            var l = 0.30f + 0.10f * n + 0.05f * (g - 0.5f) + 0.04f * hash(x / tile, y / tile, 65)
            if (joint) l *= 0.6f
            buf.px(l, l, l * 1.03f, if (joint) 0.95f else 0.55f + 0.3f * n)
        }
        return upload(size, size, buf, srgb = true, mips = true)
    }

    /**
     * Rain on paint: dome-shaped droplets stamped into a tiling normal map.
     * RGB = tangent-space normal, A = droplet coverage (drives roughness).
     */
    private fun makeDroplets(size: Int): Texture {
        val nx = FloatArray(size * size)
        val ny = FloatArray(size * size)
        val nz = FloatArray(size * size) { 1f }
        val mask = FloatArray(size * size)
        var seed = 12345
        fun rnd(): Float {
            seed = seed * 1103515245 + 12345
            return ((seed ushr 8) and 0xFFFF) / 65535f
        }
        repeat(260) {
            val cx = rnd() * size; val cy = rnd() * size
            val r = 2.5f + rnd() * rnd() * 11f
            val stretch = 1f + rnd() * 0.8f
            val ir = (r * stretch).toInt() + 1
            for (dy in -ir..ir) for (dx in -ir..ir) {
                val ex = dx / r; val ey = dy / (r * stretch)
                val d2 = ex * ex + ey * ey
                if (d2 < 1f) {
                    val px = Math.floorMod((cx + dx).toInt(), size)
                    val py = Math.floorMod((cy + dy).toInt(), size)
                    val hgt = sqrt(1f - d2)
                    val l = sqrt(ex * ex + ey * ey + hgt * hgt)
                    val i = py * size + px
                    nx[i] = ex / l; ny[i] = ey / l; nz[i] = hgt / l
                    mask[i] = smooth(1f, 0.7f, d2)
                }
            }
        }
        val buf = bytes(size, size)
        for (i in 0 until size * size) buf.px(nx[i] * 0.5f + 0.5f, ny[i] * 0.5f + 0.5f, nz[i] * 0.5f + 0.5f, mask[i])
        return upload(size, size, buf, srgb = false, mips = true)
    }

    /**
     * 16x16 window cells. RGB = light coming out of the window (black when the room is
     * dark), A = 1 on glass, 0 on wall. Buildings pick a random cell offset so one
     * texture lights the whole city.
     */
    private fun makeWindows(): Texture {
        val cells = 16; val cell = 32; val size = cells * cell
        val buf = bytes(size, size)
        for (y in 0 until size) for (x in 0 until size) {
            val cx = x / cell; val cy = y / cell
            val px = x % cell; val py = y % cell
            val inside = px in 5..26 && py in 6..25
            if (!inside) {
                buf.px(0f, 0f, 0f, 0f)
                continue
            }
            val lit = hash(cx, cy, 71) < 0.36f
            if (!lit) {
                buf.px(0f, 0f, 0f, 1f)
                continue
            }
            val pick = hash(cx, cy, 72)
            val bright = 0.35f + 0.65f * hash(cx, cy, 73)
            val blinds = 0.7f + 0.3f * hash(px / 7 + cx * 5, py / 4 + cy * 3, 74)
            val k = bright * blinds
            when {
                pick < 0.50f -> buf.px(1.00f * k, 0.76f * k, 0.42f * k, 1f)  // tungsten
                pick < 0.78f -> buf.px(0.62f * k, 0.86f * k, 1.00f * k, 1f)  // cool office
                pick < 0.90f -> buf.px(1.00f * k, 0.35f * k, 0.75f * k, 1f)  // magenta
                else -> buf.px(0.25f * k, 1.00f * k, 0.88f * k, 1f)          // teal
            }
        }
        return upload(size, size, buf, srgb = true, mips = true)
    }

    // ------------------------------------------------------------------ text textures

    private fun makeSigns(): Texture {
        val w = 1024; val h = 1024
        val cw = w / SignAtlas.COLS; val ch = h / SignAtlas.ROWS
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(4, 4, 8))
        val words = arrayOf(
            "HOTEL", "RAMEN", "BAR 07", "24H", "NEON", "ARCADE", "SUSHI", "TURBO",
            "CYBER", "KARAOKE", "NOODLES", "CLUB", "GARAGE", "PIXEL", "OPEN"
        )
        val colors = intArrayOf(
            Color.rgb(255, 46, 136), Color.rgb(25, 227, 255), Color.rgb(255, 210, 31),
            Color.rgb(255, 122, 26), Color.rgb(92, 255, 122), Color.rgb(165, 107, 255)
        )
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD_ITALIC)
            textAlign = Paint.Align.CENTER
        }
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f
        }
        for (i in words.indices) {
            val col = i % SignAtlas.COLS; val row = i / SignAtlas.COLS
            val x0 = col * cw.toFloat(); val y0 = row * ch.toFloat()
            val color = colors[i % colors.size]
            frame.color = color
            frame.setShadowLayer(10f, 0f, 0f, color)
            canvas.drawRoundRect(RectF(x0 + 14f, y0 + 14f, x0 + cw - 14f, y0 + ch - 14f), 18f, 18f, frame)
            text.color = Color.WHITE
            text.setShadowLayer(14f, 0f, 0f, color)
            text.textSize = 84f
            val maxWidth = cw - 70f
            val measured = text.measureText(words[i])
            if (measured > maxWidth) text.textSize = 84f * maxWidth / measured
            val baseline = y0 + ch / 2f - (text.descent() + text.ascent()) / 2f
            canvas.drawText(words[i], x0 + cw / 2f, baseline, text)
            // second pass in the tube colour so the letters read as coloured neon
            text.color = Color.argb(150, Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawText(words[i], x0 + cw / 2f, baseline, text)
        }
        // last cell: solid white, used by lamp heads and vehicle lights
        val white = Paint().apply { color = Color.WHITE }
        canvas.drawRect(
            (SignAtlas.COLS - 1) * cw.toFloat(), (SignAtlas.ROWS - 1) * ch.toFloat(),
            w.toFloat(), h.toFloat(), white
        )
        return fromBitmap(bmp)
    }

    /** Yellow/black "07" livery: plain paint, number roundel, twin stripes, black panel. */
    private fun makeLivery(): Texture {
        val s = 512
        val half = s / 2f
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val yellow = Color.rgb(255, 196, 0)
        val black = Color.rgb(14, 14, 16)
        canvas.drawColor(yellow)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // top-right: roundel with the race number
        p.color = black
        canvas.drawCircle(half * 1.5f, half * 0.5f, half * 0.44f, p)
        p.color = Color.rgb(245, 245, 240)
        canvas.drawCircle(half * 1.5f, half * 0.5f, half * 0.37f, p)
        p.color = black
        p.typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD_ITALIC)
        p.textAlign = Paint.Align.CENTER
        p.textSize = half * 0.46f
        canvas.drawText("07", half * 1.5f - 4f, half * 0.5f - (p.descent() + p.ascent()) / 2f, p)

        // bottom-left: twin racing stripes
        p.color = black
        canvas.drawRect(half * 0.30f, half, half * 0.46f, s.toFloat(), p)
        canvas.drawRect(half * 0.54f, half, half * 0.70f, s.toFloat(), p)

        // bottom-right: black accent panel
        canvas.drawRect(half, half, s.toFloat(), s.toFloat(), p)
        return fromBitmap(bmp)
    }

    // ------------------------------------------------------------------ sprites

    /** 2x2 atlas of soft shapes; RGB = A = intensity so it works for add and alpha blending. */
    private fun makeSprites(): Texture {
        val cell = 128; val size = cell * 2
        val buf = bytes(size, size)
        for (y in 0 until size) for (x in 0 until size) {
            val cx = x / cell; val cy = y / cell
            val fx = (x % cell + 0.5f) / cell * 2f - 1f   // -1..1
            val fy = (y % cell + 0.5f) / cell * 2f - 1f
            val i: Float = when {
                cx == 0 && cy == 0 -> {               // radial glow
                    val d = sqrt(fx * fx + fy * fy)
                    val t = (1f - d).coerceIn(0f, 1f)
                    t * t * t * 0.6f + (if (d < 0.18f) (1f - d / 0.18f) * 0.4f else 0f)
                }
                cx == 1 && cy == 0 -> {               // rain streak
                    val w = (1f - abs(fx) * 5f).coerceIn(0f, 1f)
                    val l = 1f - fy * fy
                    w * w * l
                }
                cx == 0 && cy == 1 -> {               // flame / light beam: bright base at v = 0
                    val t = (fy + 1f) * 0.5f          // 0 at base, 1 at tip
                    val halfWidth = 0.75f * (1f - t * 0.85f)
                    val w = (1f - abs(fx) / halfWidth).coerceIn(0f, 1f)
                    val fade = smooth(0f, 0.08f, t) * (1f - t)
                    w * w * (3f - 2f * w) * fade * 1.6f
                }
                else -> {                             // soft rounded-rectangle shadow
                    val d = max(abs(fx), abs(fy) * 0.92f)
                    val e = sqrt(fx * fx * fx * fx + fy * fy * fy * fy)
                    smooth(1f, 0.45f, max(d, sqrt(e)))
                }
            }
            val c = min(i, 1f)
            buf.px(c, c, c, c)
        }
        return upload(size, size, buf, srgb = false, mips = false)
    }
}
