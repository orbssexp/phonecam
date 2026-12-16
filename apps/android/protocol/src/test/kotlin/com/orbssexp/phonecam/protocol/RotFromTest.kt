package com.orbssexp.phonecam.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RotFromTest {
    // Rows: sensor orientation 0, 90, 180, 270. Columns: device rotation 0..3 (Surface.ROTATION_*).
    // Back camera: clockwise quarter turns needed to be upright = (sensor - device) mod 4 (in quarter turns).
    private val backTable = arrayOf(
        intArrayOf(0, 3, 2, 1),
        intArrayOf(1, 0, 3, 2),
        intArrayOf(2, 1, 0, 3),
        intArrayOf(3, 2, 1, 0),
    )

    @Test
    fun backCameraAllSixteenCombinations() {
        for (s in 0..3) for (d in 0..3) {
            assertEquals(backTable[s][d], rotFrom(s * 90, d, Rot.LENS_BACK), "sensor=${s * 90} device=$d")
        }
    }

    @Test
    fun typicalPortraitPhoneBackCameraIsOne() {
        assertEquals(1, rotFrom(90, 0, Rot.LENS_BACK))
    }

    @Test
    fun frontCameraAddsInsteadOfSubtracting() {
        assertEquals(1, rotFrom(270, 2, Rot.LENS_FRONT))
        assertEquals(3, rotFrom(270, 0, Rot.LENS_FRONT))
    }
}
