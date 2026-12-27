package com.neonrush.racer.engine

import android.content.res.AssetManager
import android.opengl.Matrix
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/** The eight precompiled materials (sources: the materials directory). */
class MaterialLibrary(private val engine: Engine, private val assets: AssetManager) {
    val road: Material = load("road")
    val facade: Material = load("facade")
    val litTextured: Material = load("lit_textured")
    val litColor: Material = load("lit_color")
    val carPaint: Material = load("car_paint")
    val emissive: Material = load("emissive")
    val spriteAdd: Material = load("sprite_add")
    val spriteAlpha: Material = load("sprite_alpha")

    private fun load(name: String): Material {
        val data = assets.open("materials/$name.filamat").use { it.readBytes() }
        val buffer = ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder())
        buffer.put(data)
        buffer.flip()
        return Material.Builder().payload(buffer, buffer.remaining()).build(engine)
    }
}

/** One draw call: a mesh (may be null = skipped) with the material instance to draw it with. */
class Prim(val mesh: Mesh?, val material: MaterialInstance)

/**
 * Small façade over Filament's entity/transform/renderable managers plus the shared
 * material and texture libraries. World and vehicle code only talks to this class.
 */
class SceneKit(val engine: Engine, val scene: Scene, assets: AssetManager) {
    val materials = MaterialLibrary(engine, assets)
    val textures = ProceduralTextures(engine)
    private val em: EntityManager = EntityManager.get()
    private val tm = engine.transformManager
    private val rm = engine.renderableManager
    private val scratch = FloatArray(16)

    // ---- frequently used material instances -------------------------------------

    fun litColor(
        r: Float = 1f, g: Float = 1f, b: Float = 1f,
        roughness: Float = 1f, metallic: Float = 0f, reflectance: Float = 0.5f
    ): MaterialInstance = materials.litColor.createInstance().apply {
        setParameter("baseColorFactor", r, g, b, 1f)
        setParameter("roughnessFactor", roughness)
        setParameter("metallic", metallic)
        setParameter("reflectance", reflectance)
        setParameter("emissive", 0f, 0f, 0f, 0f)
    }

    fun litTextured(
        texture: com.google.android.filament.Texture,
        uvScale: Float = 1f, roughness: Float = 1f, metallic: Float = 0f,
        r: Float = 1f, g: Float = 1f, b: Float = 1f
    ): MaterialInstance = materials.litTextured.createInstance().apply {
        setParameter("albedo", texture, textures.repeat)
        setParameter("baseColorFactor", r, g, b, 1f)
        setParameter("roughnessFactor", roughness)
        setParameter("metallic", metallic)
        setParameter("uvScale", uvScale, uvScale)
    }

    /** Clear-coated metallic paint. [livery] is the base texture (white for plain cars). */
    fun carPaint(livery: com.google.android.filament.Texture, r: Float, g: Float, b: Float): MaterialInstance =
        materials.carPaint.createInstance().apply {
            setParameter("livery", livery, textures.repeat)
            setParameter("droplets", textures.droplets, textures.repeat)
            setParameter("baseColorFactor", r, g, b, 1f)
            setParameter("metallic", 0.6f)
            setParameter("roughness", 0.38f)
            setParameter("clearCoat", 1f)
            setParameter("clearCoatRoughness", 0.06f)
            setParameter("dropletStrength", 0.55f)
            setParameter("dropletScale", 1.6f)
        }

    fun emissive(r: Float, g: Float, b: Float, gain: Float): MaterialInstance =
        materials.emissive.createInstance().apply {
            setParameter("atlas", textures.signs, textures.repeat)
            setParameter("tint", r, g, b, gain)
        }

    fun spriteAdd(r: Float, g: Float, b: Float, gain: Float): MaterialInstance =
        materials.spriteAdd.createInstance().apply {
            setParameter("sprite", textures.sprites, textures.clamp)
            setParameter("tint", r, g, b, gain)
        }

    fun spriteAlpha(r: Float, g: Float, b: Float, alpha: Float): MaterialInstance =
        materials.spriteAlpha.createInstance().apply {
            setParameter("sprite", textures.sprites, textures.clamp)
            setParameter("tint", r, g, b, alpha)
        }

    // ---- entities ---------------------------------------------------------------

    /** Transform-only entity, optionally parented. */
    fun node(parent: Int = 0): Int {
        val e = em.create()
        if (parent != 0) tm.create(e, tm.getInstance(parent), null as FloatArray?) else tm.create(e)
        return e
    }

    /**
     * Creates a renderable entity with one primitive per non-null [Prim] and adds it
     * to the scene. Returns 0 if every mesh was empty.
     */
    fun renderable(
        prims: List<Prim>,
        parent: Int = 0,
        layer: Int = Layers.MAIN,
        culling: Boolean = true,
        castShadows: Boolean = false,
        receiveShadows: Boolean = false,
        priority: Int = 4
    ): Int {
        val list = prims.filter { it.mesh != null }
        if (list.isEmpty()) return 0
        val e = node(parent)

        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        val builder = RenderableManager.Builder(list.size)
        list.forEachIndexed { i, p ->
            val m = p.mesh!!
            val c = m.bounds.center; val h = m.bounds.halfExtent
            minX = min(minX, c[0] - h[0]); maxX = max(maxX, c[0] + h[0])
            minY = min(minY, c[1] - h[1]); maxY = max(maxY, c[1] + h[1])
            minZ = min(minZ, c[2] - h[2]); maxZ = max(maxZ, c[2] + h[2])
            builder.geometry(i, RenderableManager.PrimitiveType.TRIANGLES, m.vertexBuffer, m.indexBuffer, 0, m.indexCount)
            builder.material(i, p.material)
        }
        builder
            .boundingBox(
                Box(
                    (minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f,
                    (maxX - minX) * 0.5f, (maxY - minY) * 0.5f, (maxZ - minZ) * 0.5f
                )
            )
            .culling(culling)
            .castShadows(castShadows)
            .receiveShadows(receiveShadows)
            .layerMask(0xFF, layer)
            .priority(priority)
            .build(engine, e)
        scene.addEntity(e)
        return e
    }

    fun setTransform(entity: Int, matrix: FloatArray) {
        if (entity == 0) return
        tm.setTransform(tm.getInstance(entity), matrix)
    }

    /** Translation only. */
    fun setPosition(entity: Int, x: Float, y: Float, z: Float) {
        Matrix.setIdentityM(scratch, 0)
        scratch[12] = x; scratch[13] = y; scratch[14] = z
        setTransform(entity, scratch)
    }

    /** Translate, then yaw (Y), pitch (X), roll (Z) in degrees, then uniform-ish scale. */
    fun setPose(
        entity: Int,
        x: Float, y: Float, z: Float,
        yawDeg: Float = 0f, pitchDeg: Float = 0f, rollDeg: Float = 0f,
        sx: Float = 1f, sy: Float = 1f, sz: Float = 1f
    ) {
        val m = scratch
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, x, y, z)
        if (yawDeg != 0f) Matrix.rotateM(m, 0, yawDeg, 0f, 1f, 0f)
        if (pitchDeg != 0f) Matrix.rotateM(m, 0, pitchDeg, 1f, 0f, 0f)
        if (rollDeg != 0f) Matrix.rotateM(m, 0, rollDeg, 0f, 0f, 1f)
        if (sx != 1f || sy != 1f || sz != 1f) Matrix.scaleM(m, 0, sx, sy, sz)
        setTransform(entity, m)
    }

    fun setCastShadows(entity: Int, enabled: Boolean) {
        if (entity == 0) return
        val i = rm.getInstance(entity)
        if (i != 0) rm.setCastShadows(i, enabled)
    }

    /** Changes how many indices of primitive 0 are drawn (used to thin out the rain). */
    fun setDrawRange(entity: Int, mesh: Mesh, count: Int) {
        if (entity == 0) return
        val i = rm.getInstance(entity)
        if (i != 0) rm.setGeometryAt(
            i, 0, RenderableManager.PrimitiveType.TRIANGLES,
            mesh.vertexBuffer, mesh.indexBuffer, 0, count.coerceIn(0, mesh.indexCount)
        )
    }
}
