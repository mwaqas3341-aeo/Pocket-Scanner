package com.pocketscan.app.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdjustmentsTest {

    @Test
    fun `defaults are a no-op`() {
        assertTrue(Adjustments.NONE.isIdentity)
        assertTrue(Adjustments().isIdentity)
    }

    @Test
    fun `any non-zero value is not identity`() {
        assertFalse(Adjustments(brightness = 1).isIdentity)
        assertFalse(Adjustments(contrast = -1).isIdentity)
        assertFalse(Adjustments(detail = 1).isIdentity)
    }

    @Test
    fun `values are clamped to the slider ranges`() {
        val clamped = Adjustments(brightness = 400, contrast = -400, detail = 250).clamped()
        assertEquals(100, clamped.brightness)
        assertEquals(-100, clamped.contrast)
        assertEquals(100, clamped.detail)
    }

    @Test
    fun `clamping leaves in-range values alone`() {
        val given = Adjustments(brightness = 12, contrast = -34, detail = 56)
        assertEquals(given, given.clamped())
    }

    @Test
    fun `copy keeps the untouched channels`() {
        val adjusted = Adjustments(brightness = 20).copy(contrast = 30)
        assertEquals(Adjustments(brightness = 20, contrast = 30, detail = 0), adjusted)
    }
}
