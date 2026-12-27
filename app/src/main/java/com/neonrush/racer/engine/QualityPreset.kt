package com.neonrush.racer.engine

/**
 * Graphics presets. Every value here is applied at runtime by [RenderEngine.applyQuality]
 * and by the world systems, so switching presets never rebuilds geometry.
 */
enum class QualityPreset(
    val label: String,
    /** MSAA sample count (1 = off). */
    val msaaSamples: Int,
    val fxaa: Boolean,
    val bloom: Boolean,
    val bloomLevels: Int,
    /** Planar reflection pass for the wet road, rendered at [reflectionScale] of the screen. */
    val planarReflection: Boolean,
    val reflectionScale: Float,
    /** Dynamic resolution range (fraction of native resolution). */
    val minScale: Float,
    val maxScale: Float,
    val shadows: Boolean,
    /** Number of rain streak quads drawn. */
    val rainStreaks: Int,
    /** Pooled street-lamp point lights that follow the player. */
    val lampLights: Int,
    val headlightSpots: Boolean,
    val fogDensity: Float
) {
    LOW(
        label = "LOW", msaaSamples = 1, fxaa = false, bloom = false, bloomLevels = 0,
        planarReflection = false, reflectionScale = 0f, minScale = 0.5f, maxScale = 0.75f,
        shadows = false, rainStreaks = 160, lampLights = 2, headlightSpots = false,
        fogDensity = 0.0085f
    ),
    MEDIUM(
        label = "MEDIUM", msaaSamples = 1, fxaa = true, bloom = true, bloomLevels = 4,
        planarReflection = false, reflectionScale = 0f, minScale = 0.6f, maxScale = 1f,
        shadows = false, rainStreaks = 450, lampLights = 4, headlightSpots = true,
        fogDensity = 0.0065f
    ),
    HIGH(
        label = "HIGH", msaaSamples = 4, fxaa = true, bloom = true, bloomLevels = 6,
        planarReflection = true, reflectionScale = 0.5f, minScale = 0.7f, maxScale = 1f,
        shadows = true, rainStreaks = 900, lampLights = 6, headlightSpots = true,
        fogDensity = 0.0055f
    );

    companion object {
        fun fromName(name: String?): QualityPreset = entries.firstOrNull { it.name == name } ?: MEDIUM
    }
}

/** Renderable layer bits. The reflection view only draws [REFLECTED]. */
object Layers {
    const val MAIN = 0x01
    const val REFLECTED = 0x03
    const val REFLECTION_VIEW_MASK = 0x02
}
