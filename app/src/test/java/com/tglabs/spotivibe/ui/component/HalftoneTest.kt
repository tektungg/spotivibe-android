package com.tglabs.spotivibe.ui.component

import org.junit.Assert.assertEquals
import org.junit.Test

class HalftoneTest {

    @Test
    fun `sisi petak adalah jarak titik dalam piksel utuh`() {
        assertEquals("density 2,0", 8, halftoneTileSidePx(8f))
        assertEquals("density 2,625", 11, halftoneTileSidePx(10.5f))
        assertEquals("density 3,25", 13, halftoneTileSidePx(13f))
        assertEquals("density 1,33", 5, halftoneTileSidePx(5.32f))
    }

    /** Bitmap berukuran nol melempar exception di fase gambar. */
    @Test
    fun `tidak pernah nol`() {
        assertEquals(1, halftoneTileSidePx(0.3f))
        assertEquals(1, halftoneTileSidePx(0f))
    }
}
