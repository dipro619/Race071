package com.neonrush.racer.world

import com.google.android.filament.EntityManager
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.neonrush.racer.engine.Layers
import com.neonrush.racer.engine.Prim
import com.neonrush.racer.engine.QualityPreset
import com.neonrush.racer.engine.SceneKit
import kotlin.math.floor

/**
 * The endless road. [Track.CHUNK_COUNT] city blocks are created once and then
 * leap-frogged ahead of the player forever: block k of the infinite track is always
 * drawn by pooled slot (k mod CHUNK_COUNT), so nothing is allocated while driving.
 * A small pool of point lights rides along with the nearest street lamps.
 */
class RoadSystem(private val kit: SceneKit) {
    private val roadMaterial: MaterialInstance
    private val surfaces = IntArray(Track.CHUNK_COUNT)
    private val city = IntArray(Track.CHUNK_COUNT)

    private val lampLights = IntArray(MAX_LAMP_LIGHTS)
    private val lampInScene = BooleanArray(MAX_LAMP_LIGHTS)
    private var activeLamps = 0
    private var reflectionStrength = 0f

    init {
        val t = kit.textures
        roadMaterial = kit.materials.road.createInstance().apply {
            setParameter("albedo", t.asphalt, t.repeat)
            setParameter("normalMap", t.asphaltNormal, t.repeat)
            setParameter("puddles", t.puddles, t.repeat)
            setParameter("reflection", t.black, t.clamp)
            setParameter("reflectionStrength", 0f)
            setParameter("wetness", 1f)
        }
        val paving = kit.litTextured(t.paving, uvScale = 1f, roughness = 1f)
        val facade = kit.materials.facade.createInstance().apply {
            setParameter("brick", t.brick, t.repeat)
            setParameter("windows", t.windows, t.repeat)
            setParameter("emissiveStrength", 2.4f)
        }
        val props = kit.litTextured(t.rust, uvScale = 1f, roughness = 1f, metallic = 0.7f)
        val emissive = kit.emissive(1f, 1f, 1f, 2.6f)
        val glow = kit.spriteAdd(1f, 1f, 1f, 1f)

        val roadMesh = CityChunkFactory.buildRoad(kit.engine)
        val walkMesh = CityChunkFactory.buildSidewalks(kit.engine)

        for (i in 0 until Track.CHUNK_COUNT) {
            val meshes = CityChunkFactory.build(kit.engine, i)
            // ground + additive glows: main view only (the road must not reflect itself)
            surfaces[i] = kit.renderable(
                listOf(Prim(roadMesh, roadMaterial), Prim(walkMesh, paving), Prim(meshes.glow, glow)),
                layer = Layers.MAIN, receiveShadows = true
            )
            // everything that should appear in the wet-road reflection
            city[i] = kit.renderable(
                listOf(Prim(meshes.facade, facade), Prim(meshes.props, props), Prim(meshes.emissive, emissive)),
                layer = Layers.REFLECTED
            )
        }

        val em = EntityManager.get()
        for (i in 0 until MAX_LAMP_LIGHTS) {
            val e = em.create()
            LightManager.Builder(LightManager.Type.POINT)
                .color(1f, 0.80f, 0.52f)
                .intensity(LAMP_LUMENS)
                .falloff(28f)
                .position(0f, Track.LAMP_Y - 0.4f, 0f)
                .castShadows(false)
                .build(kit.engine, e)
            lampLights[i] = e
        }
    }

    /** Binds (or unbinds, when null) the planar reflection target to the road shader. */
    fun setReflectionTexture(texture: Texture?) {
        if (texture != null) {
            roadMaterial.setParameter("reflection", texture, kit.textures.clamp)
            roadMaterial.setParameter("reflectionStrength", reflectionStrength)
        } else {
            roadMaterial.setParameter("reflection", kit.textures.black, kit.textures.clamp)
            roadMaterial.setParameter("reflectionStrength", 0f)
        }
    }

    fun applyQuality(q: QualityPreset) {
        reflectionStrength = if (q.planarReflection) 1.25f else 0f
        activeLamps = q.lampLights.coerceAtMost(MAX_LAMP_LIGHTS)
        for (i in 0 until MAX_LAMP_LIGHTS) {
            val want = i < activeLamps
            if (want && !lampInScene[i]) kit.scene.addEntity(lampLights[i])
            if (!want && lampInScene[i]) kit.scene.removeEntity(lampLights[i])
            lampInScene[i] = want
        }
    }

    fun update(distance: Double) {
        // recycle blocks: one behind the player, the rest ahead
        val first = floor(distance / Track.CHUNK_LENGTH).toLong() - 1
        for (i in 0 until Track.CHUNK_COUNT) {
            val k = first + i
            val slot = Math.floorMod(k, Track.CHUNK_COUNT.toLong()).toInt()
            val z = Track.relativeZ(k * Track.CHUNK_LENGTH.toDouble(), distance)
            kit.setPosition(surfaces[slot], 0f, 0f, z)
            kit.setPosition(city[slot], 0f, 0f, z)
        }

        // lamp n stands at s = n * spacing + offset; even n on the left, odd on the right
        if (activeLamps > 0) {
            val lm = kit.engine.lightManager
            val firstLamp = floor((distance - 12.0 - Track.LAMP_OFFSET) / Track.LAMP_SPACING).toLong() + 1
            for (j in 0 until activeLamps) {
                val n = firstLamp + j
                val slot = Math.floorMod(n, activeLamps.toLong()).toInt()
                val side = if (Math.floorMod(n, 2L) == 0L) -1f else 1f
                val z = Track.relativeZ(n * Track.LAMP_SPACING.toDouble() + Track.LAMP_OFFSET, distance)
                lm.setPosition(lm.getInstance(lampLights[slot]), side * Track.LAMP_X, Track.LAMP_Y - 0.4f, z)
            }
        }
    }

    companion object {
        const val MAX_LAMP_LIGHTS = 6
        const val LAMP_LUMENS = 5200f
    }
}
