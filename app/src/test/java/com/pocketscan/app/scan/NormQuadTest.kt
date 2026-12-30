package com.pocketscan.app.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NormQuadTest {

    @Test
    fun `full quad is detected as full`() {
        assertTrue(NormQuad.FULL.isFull())
    }

    @Test
    fun `a cropped quad is not full`() {
        val inset = NormQuad(0.1f, 0.1f, 0.9f, 0.1f, 0.9f, 0.9f, 0.1f, 0.9f)
        assertFalse(inset.isFull())
    }

    @Test
    fun `encode and decode survive a round trip`() {
        val quad = NormQuad(0.12f, 0.08f, 0.93f, 0.11f, 0.88f, 0.95f, 0.06f, 0.9f)
        val decoded = NormQuad.decode(quad.encode())!!

        assertEquals(quad.tlX, decoded.tlX, 0.001f)
        assertEquals(quad.trY, decoded.trY, 0.001f)
        assertEquals(quad.brX, decoded.brX, 0.001f)
        assertEquals(quad.blY, decoded.blY, 0.001f)
    }

    @Test
    fun `decode rejects unusable input`() {
        assertNull(NormQuad.decode(null))
        assertNull(NormQuad.decode(""))
        assertNull(NormQuad.decode("1,2,3"))
        assertNull(NormQuad.decode("a,b,c,d,e,f,g,h"))
    }
}
