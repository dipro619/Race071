package com.neonrush.racer.vehicle

import android.content.res.AssetManager
import android.opengl.Matrix
import android.util.Log
import com.google.android.filament.EntityManager
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.neonrush.racer.engine.Layers
import com.neonrush.racer.engine.Prim
import com.neonrush.racer.engine.QualityPreset
import com.neonrush.racer.engine.SceneKit
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * The yellow/black number 07 car.
 *
 * Hierarchy:  root (lane position + yaw)
 *               |- body (pitch + roll)  -> shell meshes or car.glb, tail glow, nitro flames
 *               |- 4 wheels             -> spin + front steering
 *               |- contact shadow, headlight pool, tyre spray, headlight spot
 *
 * If assets/models/car.glb exists it is loaded through gltfio and replaces the
 * shell (and the wheels, when it contains nodes named wheel_fl / wheel_fr /
 * wheel_rl / wheel_rr). Otherwise the procedural mesh from [CarMeshFactory] is used.
 * All effects are procedural in both cases.
 */
class PlayerCar(private val kit: SceneKit, assets: AssetManager) {
    val root: Int = kit.node()
    private val body: Int = kit.node(root)

    /** True when car.glb was found and loaded. */
    var usingGlb = false
        private set

    // procedural wheels (entity ids) or glb wheel nodes
    private val wheels = IntArray(4)
    private val wheelBase = arrayOfNulls<FloatArray>(4)
    private var glbWheels = false

    private val tailMaterial: MaterialInstance = kit.emissive(1f, 1f, 1f, IDLE_TAIL_GAIN)
    private val tailGlowMaterial: MaterialInstance = kit.spriteAdd(1f, 1f, 1f, 0.2f)
    private val flameMaterial: MaterialInstance = kit.spriteAdd(1f, 1f, 1f, 2.6f)
    private val sprayMaterial: MaterialInstance = kit.spriteAlpha(0.70f, 0.78f, 0.90f, 0f)
    private val poolMaterial: MaterialInstance = kit.spriteAdd(1f, 0.92f, 0.72f, 0.2f)

    private var shell = 0
    private val flames: Int
    private val spray: Int
    private val spot: Int
    private var spotInScene = false

    // gltfio objects (only when a glb is loaded)
    private var assetLoader: AssetLoader? = null
    private var materialProvider: UbershaderProvider? = null
    private var resourceLoader: ResourceLoader? = null
    private var asset: FilamentAsset? = null
    private var glbBrakeMaterials: List<MaterialInstance> = emptyList()

    // animation state
    private var steer = 0f
    private var roll = 0f
    private var pitch = 0f
    private var spin = 0f
    private var brakeGlow = 0f
    private val m = FloatArray(16)
    private val r = FloatArray(16)

    init {
        usingGlb = loadGlb(assets)
        if (!usingGlb) buildProceduralShell()
        if (!glbWheels) buildProceduralWheels()

        // effects shared by both variants
        kit.renderable(listOf(Prim(CarMeshFactory.shadow(kit.engine), kit.spriteAlpha(0f, 0f, 0f, 0.78f))), parent = root, priority = 5)
        kit.renderable(listOf(Prim(CarMeshFactory.headlightPool(kit.engine), poolMaterial)), parent = root, priority = 5)
        kit.renderable(listOf(Prim(CarMeshFactory.tailGlow(kit.engine), tailGlowMaterial)), parent = body, priority = 6)
        flames = kit.renderable(listOf(Prim(CarMeshFactory.flames(kit.engine), flameMaterial)), parent = body, priority = 6)
        spray = kit.renderable(listOf(Prim(CarMeshFactory.spray(kit.engine), sprayMaterial)), parent = root, priority = 6)

        // one merged headlight spot, raised above the bonnet so it actually lights the road
        spot = kit.node(root)
        LightManager.Builder(LightManager.Type.SPOT)
            .color(1f, 0.93f, 0.78f)
            .intensity(9000f)
            .position(0f, 2.2f, -1f)
            .direction(0f, -0.28f, -1f)
            .falloff(45f)
            .spotLightCone(0.30f, 0.62f)
            .castShadows(false)
            .build(kit.engine, spot)
    }

    private fun buildProceduralShell() {
        val meshes = CarMeshFactory.player(kit.engine)
        val t = kit.textures
        val paint = kit.carPaint(t.livery, 1f, 1f, 1f)
        val carbon = kit.litTextured(t.carbon, uvScale = 1f, roughness = 1f, metallic = 0.25f)
        val trim = kit.litColor(roughness = 1f, metallic = 0f, reflectance = 0.7f)
        val head = kit.emissive(1f, 1f, 1f, 4f)
        shell = kit.renderable(
            listOf(
                Prim(meshes.paint, paint), Prim(meshes.carbon, carbon), Prim(meshes.trim, trim),
                Prim(meshes.headlights, head), Prim(meshes.taillights, tailMaterial)
            ),
            parent = body, layer = Layers.REFLECTED, castShadows = true
        )
    }

    private fun buildProceduralWheels() {
        val (tyreMesh, rimMesh) = CarMeshFactory.wheel(kit.engine)
        val rubber = kit.litColor(roughness = 1f, metallic = 0f)
        val chrome = kit.litColor(roughness = 1f, metallic = 1f)
        for (i in 0 until 4) {
            wheels[i] = kit.renderable(
                listOf(Prim(tyreMesh, rubber), Prim(rimMesh, chrome)),
                parent = root, layer = Layers.REFLECTED
            )
        }
    }

    /** @return true if assets/models/car.glb exists and was loaded. */
    private fun loadGlb(assets: AssetManager): Boolean {
        val data = try {
            assets.open(GLB_PATH).use { it.readBytes() }
        } catch (e: IOException) {
            return false   // no model bundled: use the procedural car
        }
        try {
            val buffer = ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder())
            buffer.put(data)
            buffer.flip()

            val engine = kit.engine
            val provider = UbershaderProvider(engine)
            val loader = AssetLoader(engine, provider, EntityManager.get())
            val loaded = loader.createAsset(buffer)
            if (loaded == null) {
                loader.destroy()
                provider.destroyMaterials()
                provider.destroy()
                Log.w(TAG, "car.glb could not be parsed, using procedural car")
                return false
            }
            val resources = ResourceLoader(engine)
            resources.loadResources(loaded)
            loaded.releaseSourceData()
            materialProvider = provider; assetLoader = loader; resourceLoader = resources; asset = loaded

            // Normalise: centre it, sit it on the ground, scale to the gameplay length,
            // and turn it so the nose points toward -Z (glTF models face +Z).
            val c = loaded.boundingBox.center
            val h = loaded.boundingBox.halfExtent
            val lengthAlongX = h[0] > h[2] * 1.2f
            val scale = CarMeshFactory.CAR_LENGTH / (2f * max(max(h[0], h[2]), 0.001f))
            Matrix.setIdentityM(m, 0)
            Matrix.rotateM(m, 0, if (lengthAlongX) 90f else 180f, 0f, 1f, 0f)
            Matrix.scaleM(m, 0, scale, scale, scale)
            Matrix.translateM(m, 0, -c[0], -(c[1] - h[1]), -c[2])
            val tm = engine.transformManager
            val rootInstance = tm.getInstance(loaded.root)
            tm.setParent(rootInstance, tm.getInstance(body))
            tm.setTransform(rootInstance, m)

            val rm = engine.renderableManager
            for (e in loaded.renderableEntities) {
                val i = rm.getInstance(e)
                if (i != 0) {
                    rm.setLayerMask(i, 0xFF, Layers.REFLECTED)
                    rm.setCastShadows(i, true)
                }
            }
            kit.scene.addEntities(loaded.entities)

            // optional animated wheel nodes
            var found = 0
            for (i in 0 until 4) {
                val e = loaded.getFirstEntityByName(WHEEL_NODES[i])
                if (e != 0 && tm.hasComponent(e)) {
                    wheels[i] = e
                    wheelBase[i] = tm.getTransform(tm.getInstance(e), FloatArray(16))
                    found++
                }
            }
            glbWheels = found == 4

            // optional brake-light materials (any material whose name mentions tail/brake)
            glbBrakeMaterials = loaded.instance.materialInstances.filter {
                val n = it.name.lowercase()
                n.contains("tail") || n.contains("brake")
            }
            return true
        } catch (t: Throwable) {
            Log.w(TAG, "car.glb failed to load, using procedural car", t)
            return false
        }
    }

    fun applyQuality(q: QualityPreset) {
        if (q.headlightSpots && !spotInScene) kit.scene.addEntity(spot)
        if (!q.headlightSpots && spotInScene) kit.scene.removeEntity(spot)
        spotInScene = q.headlightSpots
    }

    /**
     * @param x lateral position, @param speed m/s, @param lateralVelocity m/s (+ = right)
     * @param boost 0..1 smoothed nitro amount, @param time seconds for flicker effects
     */
    fun update(dt: Float, x: Float, speed: Float, lateralVelocity: Float, braking: Boolean, boost: Float, time: Float) {
        val k = 1f - exp(-dt * 10f)
        steer += ((lateralVelocity * 3.2f).coerceIn(-24f, 24f) - steer) * k
        roll += ((lateralVelocity * 0.75f).coerceIn(-6f, 6f) - roll) * k
        val targetPitch = if (braking && speed > 4f) -2.4f else boost * 1.7f
        pitch += (targetPitch - pitch) * (1f - exp(-dt * 7f))
        spin = (spin - speed / CarMeshFactory.WHEEL_RADIUS * dt * 57.29578f) % 360f

        val speedFactor = (speed / 60f).coerceIn(0f, 1.2f)
        val yaw = -Math.toDegrees(atan2(lateralVelocity, max(speed, 8f)).toDouble()).toFloat() * 1.6f
        val bounce = 0.006f * sin(time * 31f) * speedFactor

        kit.setPose(root, x, 0f, 0f, yawDeg = yaw)
        // body leans out of the turn, dips under braking, squats under nitro
        kit.setPose(body, 0f, bounce, 0f, pitchDeg = pitch, rollDeg = roll)

        // wheels: 0 = front-left, 1 = front-right, 2 = rear-left, 3 = rear-right
        for (i in 0 until 4) {
            val front = i < 2
            val steerDeg = if (front) -steer else 0f
            if (glbWheels) {
                val base = wheelBase[i] ?: continue
                Matrix.setIdentityM(r, 0)
                Matrix.rotateM(r, 0, steerDeg, 0f, 1f, 0f)
                Matrix.rotateM(r, 0, -spin, 1f, 0f, 0f)
                Matrix.multiplyMM(m, 0, base, 0, r, 0)
                kit.setTransform(wheels[i], m)
            } else {
                val wx = if (i % 2 == 0) -CarMeshFactory.WHEEL_X else CarMeshFactory.WHEEL_X
                val wz = if (front) CarMeshFactory.FRONT_AXLE_Z else CarMeshFactory.REAR_AXLE_Z
                kit.setPose(wheels[i], wx, CarMeshFactory.WHEEL_RADIUS, wz, yawDeg = steerDeg, pitchDeg = spin)
            }
        }

        // brake lights
        val brakeTarget = if (braking) 1f else 0f
        brakeGlow += (brakeTarget - brakeGlow) * (1f - exp(-dt * 18f))
        tailMaterial.setParameter("tint", 1f, 1f, 1f, IDLE_TAIL_GAIN + (BRAKE_TAIL_GAIN - IDLE_TAIL_GAIN) * brakeGlow)
        tailGlowMaterial.setParameter("tint", 1f, 1f, 1f, 0.18f + 0.75f * brakeGlow)
        if (glbBrakeMaterials.isNotEmpty()) {
            val e = 0.6f + 5f * brakeGlow
            for (mi in glbBrakeMaterials) {
                try {
                    mi.setParameter("emissiveFactor", e, e * 0.05f, e * 0.03f)
                } catch (_: Throwable) {
                }
            }
        }

        // nitro flames: length follows the boost, with a two-frequency flicker
        if (boost > 0.03f) {
            val flicker = 1f + 0.18f * sin(time * 55f) + 0.10f * sin(time * 91f)
            kit.setPose(flames, 0f, 0.30f, 2.24f, sx = 0.9f + 0.15f * boost, sy = 1f, sz = boost * 1.9f * flicker)
            flameMaterial.setParameter("tint", 1f, 1f, 1f, 1.6f + 1.6f * boost)
        } else {
            kit.setPosition(flames, 0f, -500f, 0f)
        }

        // rear tyre spray grows with speed
        val sprayAlpha = ((speed - 8f) / 45f).coerceIn(0f, 1f) * 0.30f
        sprayMaterial.setParameter("tint", 0.70f, 0.78f, 0.90f, sprayAlpha)
        kit.setPose(spray, 0f, 0f, 0f, sx = 1f, sy = 0.8f + 0.3f * abs(sin(time * 23f)), sz = 1f + 0.35f * speedFactor)

        poolMaterial.setParameter("tint", 1f, 0.92f, 0.72f, 0.20f)
    }

    /** Releases gltfio objects; call before the engine is destroyed. */
    fun destroy() {
        val loader = assetLoader ?: return
        resourceLoader?.destroy()
        asset?.let { loader.destroyAsset(it) }
        loader.destroy()
        materialProvider?.destroyMaterials()
        materialProvider?.destroy()
        assetLoader = null; asset = null; resourceLoader = null; materialProvider = null
    }

    companion object {
        private const val TAG = "PlayerCar"
        const val GLB_PATH = "models/car.glb"
        val WHEEL_NODES = arrayOf("wheel_fl", "wheel_fr", "wheel_rl", "wheel_rr")
        const val IDLE_TAIL_GAIN = 1.5f
        const val BRAKE_TAIL_GAIN = 6.5f
    }
}
