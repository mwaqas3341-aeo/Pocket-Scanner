package com.pocketscan.app.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OcrWordCodecTest {

    @Test
    fun `round trips boxes and dimensions`() {
        val words = listOf(
            OcrWord("Total", 10f, 20f, 80f, 40f),
            OcrWord("1,250.00", 200f, 20f, 320f, 44f)
        )

        val decoded = OcrWordCodec.decode(OcrWordCodec.encode(600, 800, words))!!

        assertEquals(600, decoded.width)
        assertEquals(800, decoded.height)
        assertEquals(2, decoded.words.size)
        assertEquals("Total", decoded.words[0].text)
        assertEquals(80f, decoded.words[0].right, 0.01f)
        assertEquals("1,250.00", decoded.words[1].text)
        assertEquals(320f, decoded.words[1].right, 0.01f)
    }

    @Test
    fun `escapes tabs backslashes and newlines in words`() {
        val tricky = "a\tb\\c\nd"
        val decoded = OcrWordCodec.decode(
            OcrWordCodec.encode(10, 10, listOf(OcrWord(tricky, 1f, 2f, 3f, 4f)))
        )!!
        assertEquals(tricky, decoded.words.first().text)
    }

    @Test
    fun `empty word list keeps the header`() {
        val decoded = OcrWordCodec.decode(OcrWordCodec.encode(100, 200, emptyList()))!!
        assertEquals(100, decoded.width)
        assertEquals(0, decoded.words.size)
    }

    @Test
    fun `garbage is rejected instead of crashing`() {
        assertNull(OcrWordCodec.decode(null))
        assertNull(OcrWordCodec.decode(""))
        assertNull(OcrWordCodec.decode("not-a-header"))
        assertNull(OcrWordCodec.decode("a,b\n"))
    }
}
