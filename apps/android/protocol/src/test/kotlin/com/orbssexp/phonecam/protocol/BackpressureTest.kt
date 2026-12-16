package com.orbssexp.phonecam.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BackpressureTest {
    private var now = 0L
    private fun bp(bitrate: Int) = Backpressure(bitrate, { now })

    @Test fun limit_has_a_600kb_floor() {
        assertEquals(600_000, bp(5_000_000).limitBytes())
        assertEquals(600_000, bp(10_000_000).limitBytes())
    }

    @Test fun limit_scales_with_high_bitrates() {
        assertEquals(750_000, bp(30_000_000).limitBytes())
    }

    @Test fun nothing_dropped_below_the_limit() {
        val b = bp(5_000_000)
        assertFalse(b.shouldDrop(false, 0))
        assertFalse(b.shouldDrop(false, 600_000))
        assertFalse(b.shouldDrop(true, 600_000))
        assertFalse(b.needsKeyframeRequest())
        assertEquals(1, b.captureStride())
    }

    @Test fun deltas_dropped_over_limit_until_backlog_below_quarter_then_keyframe_requested_once() {
        val b = bp(5_000_000)
        assertTrue(b.shouldDrop(false, 600_001))
        assertFalse(b.needsKeyframeRequest())
        assertTrue(b.shouldDrop(false, 300_000))
        assertTrue(b.shouldDrop(false, 150_000)) // still not < limit/4
        assertFalse(b.needsKeyframeRequest())
        // recovered: backlog under 150_000; the delta is still dropped (stream is broken until a keyframe)
        assertTrue(b.shouldDrop(false, 149_999))
        assertTrue(b.needsKeyframeRequest())
        assertFalse(b.needsKeyframeRequest())
        // the keyframe gets through and deltas flow again
        assertFalse(b.shouldDrop(true, 10_000))
        assertFalse(b.shouldDrop(false, 10_000))
    }

    @Test fun keyframes_dropped_only_when_backlog_exceeds_limit() {
        val b = bp(5_000_000)
        assertFalse(b.shouldDrop(true, 599_999))
        assertTrue(b.shouldDrop(true, 600_001))
        // still over the limit: next keyframe also dropped
        assertTrue(b.shouldDrop(true, 700_000))
        assertFalse(b.shouldDrop(true, 100_000))
    }

    @Test fun stride_escalates_on_each_drop_episode_up_to_three() {
        val b = bp(5_000_000)
        assertEquals(1, b.captureStride())
        assertTrue(b.shouldDrop(false, 700_000))
        assertEquals(2, b.captureStride())
        // same episode does not escalate again
        assertTrue(b.shouldDrop(false, 700_000))
        assertEquals(2, b.captureStride())
        // recover, then a second episode
        b.shouldDrop(false, 0)
        b.shouldDrop(true, 0)
        assertTrue(b.shouldDrop(false, 700_000))
        assertEquals(3, b.captureStride())
        // third episode stays capped
        b.shouldDrop(false, 0)
        b.shouldDrop(true, 0)
        assertTrue(b.shouldDrop(false, 700_000))
        assertEquals(3, b.captureStride())
    }

    @Test fun stride_steps_down_one_per_eight_seconds_without_drops() {
        val b = bp(5_000_000)
        now = 1_000
        b.shouldDrop(false, 700_000)
        b.shouldDrop(false, 0)
        b.shouldDrop(true, 0)
        now = 2_000
        b.shouldDrop(false, 700_000) // second episode, stride 3
        b.shouldDrop(false, 0)
        b.shouldDrop(true, 0)
        assertEquals(3, b.captureStride())
        now = 2_000 + 7_999
        assertEquals(3, b.captureStride())
        now = 2_000 + 8_000
        assertEquals(2, b.captureStride())
        now = 2_000 + 15_999
        assertEquals(2, b.captureStride())
        now = 2_000 + 16_000
        assertEquals(1, b.captureStride())
        now = 2_000 + 100_000
        assertEquals(1, b.captureStride())
    }

    @Test fun a_new_drop_resets_the_recovery_timer() {
        val b = bp(5_000_000)
        now = 0
        b.shouldDrop(false, 700_000)
        assertEquals(2, b.captureStride())
        now = 6_000
        b.shouldDrop(false, 700_000) // still dropping: keeps the timer fresh
        now = 13_000
        assertEquals(2, b.captureStride())
        now = 14_000
        assertEquals(1, b.captureStride())
    }
}
