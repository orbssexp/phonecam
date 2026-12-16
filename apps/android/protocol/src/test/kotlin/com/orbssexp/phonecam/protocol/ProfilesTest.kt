package com.orbssexp.phonecam.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ProfilesTest {
    private val sizes1080 = listOf(Size(640, 480), Size(1280, 720), Size(1920, 1080))
    private val ranges30 = listOf(15..30, 30..30)
    private val ranges60 = listOf(15..30, 30..60, 60..60)

    @Test
    fun tableMatchesSpec() {
        val e = Profiles.economy
        assertEquals(Triple(1280, 720, 30), Triple(e.width, e.height, e.fps))
        assertEquals(5_000_000, e.bitrateBps)
        assertEquals(10_000_000, Profiles.balanced.bitrateBps)
        assertEquals(Triple(3840, 2160, 30), Profiles.quality.let { Triple(it.width, it.height, it.fps) })
        assertEquals(30_000_000, Profiles.quality.bitrateBps)
        assertEquals(Triple(1920, 1080, 60), Profiles.fps60.let { Triple(it.width, it.height, it.fps) })
        assertEquals(16_000_000, Profiles.fps60.bitrateBps)
    }

    @Test
    fun byNameKnowsSmoothAlias() {
        assertEquals(Profiles.fps60.width, Profiles.byName("smooth")!!.width)
        assertNotNull(Profiles.byName("economy"))
        assertNull(Profiles.byName("nope"))
    }

    @Test
    fun qualityOn1080pPhoneClampsTo1080p30() {
        val r = Profiles.resolve(Profiles.quality, sizes1080, ranges60)
        assertEquals(1920, r.width)
        assertEquals(1080, r.height)
        assertEquals(30, r.fps)
    }

    @Test
    fun fps60OnPhoneWithBest30Gives30() {
        val r = Profiles.resolve(Profiles.fps60, sizes1080, ranges30)
        assertEquals(30, r.fps)
        assertEquals(1080, r.height)
    }

    @Test
    fun exactMatchReturnedUnchanged() {
        val r = Profiles.resolve(Profiles.fps60, sizes1080, ranges60)
        assertEquals(Profiles.fps60, r)
    }

    @Test
    fun clampedBitrateNeverExceedsRequested() {
        val r = Profiles.resolve(Profiles.quality, sizes1080, ranges60)
        assert(r.bitrateBps in 1..Profiles.quality.bitrateBps)
    }

    @Test
    fun emptySupportedListThrowsClearError() {
        val ex = assertThrows(IllegalArgumentException::class.java) {
            Profiles.resolve(Profiles.economy, emptyList(), ranges30)
        }
        assert(ex.message!!.isNotBlank())
    }
}
