package com.neonrush.racer.engine

/**
 * Turns vsync timestamps into a clamped delta and a fixed-step simulation budget.
 * A stall (GC, app switch) can never make the car tunnel through traffic because
 * the delta is clamped and the simulation always advances in [fixedStep] slices.
 */
class FrameClock(
    private val maxDelta: Float = 0.05f,
    val fixedStep: Float = 1f / 120f,
    private val maxStepsPerFrame: Int = 8
) {
    private var lastNanos = 0L
    private var accumulator = 0f

    /** Smoothed frames per second, for the debug read-out. */
    var fps = 60f
        private set

    fun reset() {
        lastNanos = 0L
        accumulator = 0f
    }

    /** @return seconds since the previous frame, clamped to [maxDelta]. */
    fun tick(frameTimeNanos: Long): Float {
        if (lastNanos == 0L) {
            lastNanos = frameTimeNanos
            return fixedStep
        }
        val raw = (frameTimeNanos - lastNanos) / 1_000_000_000f
        lastNanos = frameTimeNanos
        if (raw > 0f) fps += (1f / raw - fps) * 0.05f
        return raw.coerceIn(0f, maxDelta)
    }

    /** Runs [step] zero or more times so that simulated time tracks [dt]. */
    fun runFixedSteps(dt: Float, step: (Float) -> Unit) {
        accumulator += dt
        var n = 0
        while (accumulator >= fixedStep && n < maxStepsPerFrame) {
            step(fixedStep)
            accumulator -= fixedStep
            n++
        }
        if (n == maxStepsPerFrame) accumulator = 0f
    }
}
