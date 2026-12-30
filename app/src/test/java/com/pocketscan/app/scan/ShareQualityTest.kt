package com.pocketscan.app.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three size choices are the whole contract behind the file-size question: Good must always
 * be the smallest and Excellent the largest, in both knobs, otherwise the picker lies to the user.
 */
class ShareQualityTest {

    @Test
    fun `good shrinks more than best which shrinks more than excellent`() {
        val dims = ShareQuality.entries.map { it.maxDimension }
        assertEquals(dims.sorted(), dims)
        assertEquals(dims.distinct(), dims)

        val qualities = ShareQuality.entries.map { it.jpegQuality }
        assertEquals(qualities.sorted(), qualities)
    }

    @Test
    fun `good is the only one that meaningfully downsizes`() {
        assertTrue(ShareQuality.GOOD.maxDimension <= 1200)
        assertTrue(ShareQuality.BEST.maxDimension in 1201..2000)
        assertTrue(ShareQuality.EXCELLENT.maxDimension >= 2000)
    }

    @Test
    fun `jpeg quality stays in a range encoders accept`() {
        ShareQuality.entries.forEach { quality ->
            assertTrue(quality.jpegQuality in 30..100)
        }
    }

    @Test
    fun `labels are the three words the dialog shows`() {
        assertEquals(
            listOf("Good", "Best", "Excellent"),
            ShareQuality.entries.map { it.label }
        )
    }

    @Test
    fun `detail line names the pixels and the jpeg quality`() {
        assertEquals("1800 px · JPEG 80", ShareQuality.BEST.detail)
    }
}
