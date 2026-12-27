package com.neonrush.racer.world

import kotlin.math.roundToInt

/**
 * Track geometry constants and lane maths.
 *
 * World convention: the player stays near z = 0 and drives toward -Z; the world
 * scrolls past. Everything that lives on the road stores a *track position* `s`
 * (metres from the start, a Double so precision never degrades on long runs) and is
 * placed at z = -(s - distance) each frame.
 */
object Track {
    const val LANES = 4
    const val LANE_WIDTH = 3.5f
    const val ROAD_HALF_WIDTH = 7f

    /** Half-width of the textured carriageway including the shoulders. */
    const val SURFACE_HALF_WIDTH = 8f

    /** Furthest the player's centre may move from the centre line. */
    const val MAX_PLAYER_X = ROAD_HALF_WIDTH - 1.05f

    const val CHUNK_LENGTH = 60f
    const val CHUNK_COUNT = 8

    /** Street lamps alternate sides every [LAMP_SPACING] metres. */
    const val LAMP_SPACING = 30f
    const val LAMP_OFFSET = 15f
    const val LAMP_X = 6.8f
    const val LAMP_Y = 7.9f

    fun laneCenter(lane: Int): Float = (lane - (LANES - 1) * 0.5f) * LANE_WIDTH

    fun nearestLane(x: Float): Int =
        (x / LANE_WIDTH + (LANES - 1) * 0.5f).roundToInt().coerceIn(0, LANES - 1)

    /** z coordinate (relative to the player) of track position [s]. */
    fun relativeZ(s: Double, distance: Double): Float = (-(s - distance)).toFloat()
}
