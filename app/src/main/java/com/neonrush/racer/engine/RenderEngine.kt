package com.neonrush.racer.engine

import android.content.Context
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceView
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.ToneMapper
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.Gltfio

/** Receives one callback per display frame, before the frame is rendered. */
interface FrameListener {
    fun onFrame(dt: Float)
}

/**
 * Owns the Filament lifecycle: engine, swap chain, the main view with its
 * post-processing chain, the procedural IBL, the reflection pass and the
 * vsync-driven render loop.
 */
class RenderEngine(context: Context) : Choreographer.FrameCallback {

    val surfaceView = SurfaceView(context)
    val engine: Engine = Engine.Builder().backend(Engine.Backend.OPENGL).build()
    val renderer: Renderer = engine.createRenderer()
    val scene: Scene = engine.createScene()
    val view: View = engine.createView()
    private val cameraEntity = EntityManager.get().create()
    val camera: Camera = engine.createCamera(cameraEntity)
    val reflection = ReflectionPass(engine, scene)
    val clock = FrameClock()
    val ibl = ProceduralIbl(engine)

    var frameListener: FrameListener? = null
    var quality = QualityPreset.MEDIUM
        private set
    var width = 1
        private set
    var height = 1
        private set

    private val choreographer = Choreographer.getInstance()
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private val displayHelper = DisplayHelper(context)
    private var swapChain: SwapChain? = null
    private var colorGrading: ColorGrading? = null
    private var running = false
    private var fov = 72.0
    private val sunEntity = EntityManager.get().create()

    init {
        view.scene = scene
        view.camera = camera
        camera.setExposure(1f, 1.2f, 100f)   // exposure = 1: light units map 1:1 to display values
        scene.indirectLight = ibl.indirectLight
        scene.skybox = ibl.skybox

        // Cool key light coming toward the camera: long specular glints on the wet road.
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(0.62f, 0.74f, 1.0f)
            .intensity(3.0f)
            .direction(0.25f, -0.55f, 0.8f)
            .castShadows(true)
            .shadowOptions(LightManager.ShadowOptions().apply {
                // only the area around the cars needs shadows; keeps the map sharp and cheap
                mapSize = 1024
                shadowFar = 70f
                stable = true
            })
            .build(engine, sunEntity)
        scene.addEntity(sunEntity)

        renderer.clearOptions = Renderer.ClearOptions().apply { clear = true }

        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let { engine.destroySwapChain(it) }
                swapChain = engine.createSwapChain(surface, uiHelper.swapChainFlags)
                displayHelper.attach(renderer, surfaceView.display)
            }

            override fun onDetachedFromSurface() {
                displayHelper.detach()
                swapChain?.let {
                    engine.destroySwapChain(it)
                    engine.flushAndWait()
                    swapChain = null
                }
            }

            override fun onResized(w: Int, h: Int) {
                width = w.coerceAtLeast(1)
                height = h.coerceAtLeast(1)
                view.viewport = Viewport(0, 0, width, height)
                updateProjection()
                reflection.configure(quality.planarReflection, width, height, quality.reflectionScale)
            }
        }
        uiHelper.attachTo(surfaceView)
        applyQuality(quality)
    }

    /** Applies a preset to the post-processing chain. Safe to call at any time. */
    fun applyQuality(q: QualityPreset) {
        quality = q

        view.antiAliasing = if (q.fxaa) View.AntiAliasing.FXAA else View.AntiAliasing.NONE
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply {
            enabled = q.msaaSamples > 1
            sampleCount = q.msaaSamples.coerceAtLeast(1)
        }
        view.dithering = View.Dithering.TEMPORAL
        view.setShadowingEnabled(q.shadows)

        // Dynamic resolution keeps the frame time inside the 16.6 ms budget.
        view.dynamicResolutionOptions = View.DynamicResolutionOptions().apply {
            enabled = true
            homogeneousScaling = true
            minScale = q.minScale
            maxScale = q.maxScale
            quality = if (q == QualityPreset.HIGH) View.QualityLevel.MEDIUM else View.QualityLevel.LOW
        }

        // Bloom only picks up values above 1.0 (emissive signs, lamps, flames) and the
        // highlight clamp stops very hot pixels from washing out the frame.
        view.bloomOptions = View.BloomOptions().apply {
            enabled = q.bloom
            strength = 0.16f
            levels = q.bloomLevels.coerceAtLeast(1)
            resolution = if (q == QualityPreset.HIGH) 384 else 256
            threshold = true
            highlight = 8f
            blendMode = View.BloomOptions.BlendMode.ADD
        }

        view.vignetteOptions = View.VignetteOptions().apply {
            enabled = q != QualityPreset.LOW
            midPoint = 0.62f
            roundness = 0.45f
            feather = 0.6f
            color = floatArrayOf(0f, 0f, 0.01f, 1f)
        }

        view.fogOptions = View.FogOptions().apply {
            enabled = true
            distance = 18f
            density = q.fogDensity
            height = 0f
            heightFalloff = 0f
            maximumOpacity = 0.95f
            color = floatArrayOf(0.060f, 0.085f, 0.135f)
            fogColorFromIbl = false
        }
        reflection.view.fogOptions = view.fogOptions

        // ACES filmic tone curve + teal shadows / orange highlights.
        colorGrading?.let { engine.destroyColorGrading(it) }
        colorGrading = ColorGrading.Builder()
            .quality(
                when (q) {
                    QualityPreset.LOW -> ColorGrading.QualityLevel.LOW
                    QualityPreset.MEDIUM -> ColorGrading.QualityLevel.MEDIUM
                    QualityPreset.HIGH -> ColorGrading.QualityLevel.HIGH
                }
            )
            .toneMapper(ToneMapper.ACESLegacy())
            .contrast(1.10f)
            .saturation(1.08f)
            .vibrance(1.12f)
            .shadowsMidtonesHighlights(
                floatArrayOf(0.86f, 1.00f, 1.12f, 0.0f),
                floatArrayOf(1.00f, 1.00f, 1.00f, 0.0f),
                floatArrayOf(1.12f, 1.00f, 0.86f, 0.0f),
                floatArrayOf(0.0f, 0.30f, 0.55f, 1.0f)
            )
            .build(engine)
        view.colorGrading = colorGrading

        reflection.configure(q.planarReflection, width, height, q.reflectionScale)
    }

    private fun updateProjection() {
        camera.setProjection(fov, width.toDouble() / height.toDouble(), NEAR, FAR, Camera.Fov.VERTICAL)
    }

    /** Positions the chase camera (and the mirrored reflection camera). */
    fun setCamera(ex: Float, ey: Float, ez: Float, tx: Float, ty: Float, tz: Float, fovDeg: Float) {
        if (kotlin.math.abs(fovDeg - fov) > 0.01) {
            fov = fovDeg.toDouble()
            updateProjection()
        }
        camera.lookAt(
            ex.toDouble(), ey.toDouble(), ez.toDouble(),
            tx.toDouble(), ty.toDouble(), tz.toDouble(),
            0.0, 1.0, 0.0
        )
        reflection.mirror(
            ex.toDouble(), ey.toDouble(), ez.toDouble(),
            tx.toDouble(), ty.toDouble(), tz.toDouble(),
            fov, width.toDouble() / height.toDouble(), NEAR, FAR
        )
    }

    fun resume() {
        if (running) return
        running = true
        clock.reset()
        choreographer.postFrameCallback(this)
    }

    fun pause() {
        running = false
        choreographer.removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        choreographer.postFrameCallback(this)

        val dt = clock.tick(frameTimeNanos)
        frameListener?.onFrame(dt)

        val sc = swapChain ?: return
        if (!uiHelper.isReadyToRender) return
        if (renderer.beginFrame(sc, frameTimeNanos)) {
            // the reflection target must be filled before the road samples it
            if (reflection.active) renderer.render(reflection.view)
            renderer.render(view)
            renderer.endFrame()
        }
    }

    fun destroy() {
        pause()
        uiHelper.detach()
        reflection.destroy()
        engine.destroy()   // releases every remaining Filament object owned by the engine
    }

    companion object {
        const val NEAR = 0.3
        const val FAR = 600.0

        init {
            Filament.init()
            Gltfio.init()
        }
    }
}
