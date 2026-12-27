package com.neonrush.racer

import com.neonrush.racer.game.RaceSession
import com.neonrush.racer.world.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RaceSessionTest {
    private val step = 1f / 120f

    private fun RaceSession.run(seconds: Float, each: (RaceSession) -> Unit = {}) {
        repeat((seconds / step).toInt()) {
            step(step)
            each(this)
        }
    }

    @Test
    fun cruiseSpeedClimbsTo220AndNeverExceedsItWithoutNitro() {
        val s = RaceSession()
        var max = 0f
        s.run(150f) { max = maxOf(max, it.speedKmh) }
        assertEquals(220f, s.speedKmh, 0.5f)
        assertTrue("max was $max", max <= 220.5f)
    }

    @Test
    fun nitroBoostsDrainsAndRecharges() {
        val s = RaceSession()
        s.run(120f)                      // reach top cruise speed
        s.nitroInput = true
        s.run(1.5f)
        assertTrue(s.nitroActive)
        assertTrue("boost should exceed cruise: ${s.speedKmh}", s.speedKmh > 230f)
        assertTrue(s.speedKmh <= 265.5f)
        s.run(3f)                        // meter lasts about 3.2 s
        assertFalse(s.nitroActive)
        // still holding the button: the boost must stay locked out, not stutter back on
        var reignited = false
        s.run(6f) { if (it.nitroActive) reignited = true }
        assertFalse(reignited)
        assertTrue(s.nitro > 0.4f)       // ...while the meter refills
        s.nitroInput = false
        s.run(12f)
        assertEquals(1f, s.nitro, 1e-3f)
        assertEquals(220f, s.speedKmh, 0.5f)
    }

    @Test
    fun brakingSlowsToFloorSpeed() {
        val s = RaceSession()
        s.run(60f)
        s.brakeInput = true
        s.run(5f)
        assertTrue(s.braking)
        assertEquals(40f, s.speedKmh, 0.5f)
    }

    @Test
    fun steeringIsClampedToTheRoadAndSettlesIntoALane() {
        val s = RaceSession()
        s.steerInput = 1
        s.run(4f) { assertTrue(abs(it.x) <= Track.MAX_PLAYER_X + 1e-4f) }
        assertEquals(Track.MAX_PLAYER_X, s.x, 1e-3f)
        s.steerInput = 0
        s.run(2f)
        assertEquals(Track.laneCenter(3), s.x, 0.02f)

        s.steerInput = -1
        s.run(0.35f)                     // short tap to the left, then release mid-way
        s.steerInput = 0
        s.run(2f)
        val lane = Track.nearestLane(s.x)
        assertEquals(Track.laneCenter(lane), s.x, 0.02f)
    }

    @Test
    fun scoreIsDistancePlusCoinBonus() {
        val s = RaceSession()
        s.run(10f)
        val base = s.score
        assertEquals(s.distance.toInt(), base)
        s.coins = 3
        assertEquals(base + 3 * RaceSession.COIN_BONUS, s.score)
    }

    @Test
    fun laneHelpersRoundTrip() {
        for (lane in 0 until Track.LANES) assertEquals(lane, Track.nearestLane(Track.laneCenter(lane)))
        assertEquals(-5.25f, Track.laneCenter(0), 1e-6f)
        assertEquals(5.25f, Track.laneCenter(3), 1e-6f)
    }
}
