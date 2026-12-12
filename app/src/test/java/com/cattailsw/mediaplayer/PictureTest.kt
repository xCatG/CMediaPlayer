package com.cattailsw.mediaplayer

import org.junit.Assert.*
import org.junit.Test

class PictureTest {
    @Test fun defaultsAndCorruptPreferencesAreSafe() {
        assertEquals(Picture(), Picture.restore(null, 100, 0, null))
        assertEquals(Picture(), Picture.restore("MISSING", 145, -3, "UNKNOWN"))
        assertEquals(Picture(CrtMode.G200, 0, 100, FrameShape.CLASSIC),
            Picture.restore("G200", -1, 101, "CLASSIC"))
    }

    @Test fun everyChoiceRoundTrips() {
        assertEquals(9, CrtMode.entries.size)
        for (mode in CrtMode.entries) for (shape in FrameShape.entries) {
            val picture = Picture(mode, 71, 17, shape)
            assertEquals(picture, Picture.restore(mode.name, 71, 17, shape.name))
            assertEquals(mode != CrtMode.ORIGINAL, picture.filtered)
            assertFalse(picture.copy(strength = 0).filtered)
        }
    }

    @Test fun onlyFlatGrillesHaveCornerAdjustment() {
        assertEquals(setOf(CrtMode.FD, CrtMode.G200, CrtMode.T966, CrtMode.FW900),
            CrtMode.entries.filter { it.flat }.toSet())
    }

    @Test fun aspectOverridesRetainTheirExactRatios() {
        assertNull(FrameShape.SOURCE.ratio)
        assertEquals(4f / 3f, FrameShape.CLASSIC.ratio)
        assertEquals(16f / 9f, FrameShape.WIDE.ratio)
    }
}
