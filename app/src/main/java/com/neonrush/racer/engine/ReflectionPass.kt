package com.neonrush.racer.engine

import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.RenderTarget
import com.google.android.filament.Scene
import com.google.android.filament.Texture
import com.google.android.filament.View
import com.google.android.filament.Viewport

/**
 * Planar reflection for the wet road.
 *
 * A second View renders the reflectable layer (buildings, signs, lamps, cars) from a
 * camera mirrored through the road plane (y = 0) into an off-screen target that is a
 * fraction (0.5 on HIGH) of the screen resolution. The road material then samples
 * that target in screen space. Mirroring the eye and look-at point while keeping
 * +Y as "up" yields the mirror image flipped vertically, which the shader undoes
 * with a single `1 - v` - so no winding inversion or oblique clip plane is needed.
 */
class ReflectionPass(private val engine: Engine, scene: Scene) {
    val view: View = engine.createView()
    private val cameraEntity = EntityManager.get().create()
    val camera: Camera = engine.createCamera(cameraEntity)

    private var color: Texture? = null
    private var depth: Texture? = null
    private var target: RenderTarget? = null

    /** True when the pass has a valid target and should be rendered this frame. */
    var active = false
        private set

    /** Invoked with the new colour texture, or null when the pass is switched off. */
    var onTextureChanged: ((Texture?) -> Unit)? = null

    init {
        view.scene = scene
        view.camera = camera
        view.setVisibleLayers(0xFF, Layers.REFLECTION_VIEW_MASK)
        view.isPostProcessingEnabled = false
        view.setShadowingEnabled(false)
        camera.setExposure(1f, 1.2f, 100f)
    }

    fun configure(enabled: Boolean, screenWidth: Int, screenHeight: Int, scale: Float) {
        // unbind from the road material before the old texture is destroyed
        onTextureChanged?.invoke(null)
        release()
        val w = (screenWidth * scale).toInt()
        val h = (screenHeight * scale).toInt()
        active = enabled && w >= 16 && h >= 16
        if (!active) return

        val c = Texture.Builder()
            .width(w).height(h).levels(1)
            .usage(Texture.Usage.COLOR_ATTACHMENT or Texture.Usage.SAMPLEABLE)
            .format(Texture.InternalFormat.R11F_G11F_B10F)
            .build(engine)
        val d = Texture.Builder()
            .width(w).height(h).levels(1)
            .usage(Texture.Usage.DEPTH_ATTACHMENT)
            .format(Texture.InternalFormat.DEPTH24)
            .build(engine)
        val rt = RenderTarget.Builder()
            .texture(RenderTarget.AttachmentPoint.COLOR, c)
            .texture(RenderTarget.AttachmentPoint.DEPTH, d)
            .build(engine)
        color = c; depth = d; target = rt
        view.renderTarget = rt
        view.viewport = Viewport(0, 0, w, h)
        onTextureChanged?.invoke(c)
    }

    /** Mirrors the main camera through the road plane. */
    fun mirror(
        ex: Double, ey: Double, ez: Double,
        tx: Double, ty: Double, tz: Double,
        fov: Double, aspect: Double, near: Double, far: Double
    ) {
        if (!active) return
        camera.setProjection(fov, aspect, near, far, Camera.Fov.VERTICAL)
        camera.lookAt(ex, -ey, ez, tx, -ty, tz, 0.0, 1.0, 0.0)
    }

    private fun release() {
        view.renderTarget = null
        target?.let { engine.destroyRenderTarget(it) }
        color?.let { engine.destroyTexture(it) }
        depth?.let { engine.destroyTexture(it) }
        target = null; color = null; depth = null
        active = false
    }

    fun destroy() {
        onTextureChanged?.invoke(null)
        release()
        engine.destroyView(view)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
    }
}
