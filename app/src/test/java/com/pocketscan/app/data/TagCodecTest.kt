package com.pocketscan.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules for a stored tag, checked without a database or a phone.
 *
 * These matter more than they look: the tag column is the only thing in the app the user can put
 * an arbitrary string into, and whatever is written there has to survive being split again by
 * [TagCodec.parse] — otherwise a tag containing a comma silently becomes two tags after a
 * restart, which is the kind of bug people notice only after tagging fifty scans.
 */
class TagCodecTest {

    @Test
    fun `blank and punctuation-only input is not a tag`() {
        assertNull(TagCodec.normalise(""))
        assertNull(TagCodec.normalise("   "))
        assertNull(TagCodec.normalise("###"))
        assertNull(TagCodec.normalise(" * "))
        assertEquals("tax", TagCodec.normalise("  tax  "))
    }

    @Test
    fun `a comma becomes a space instead of splitting the tag`() {
        // Typing "tax, march" as one entry must not produce a tag that reads back as two.
        assertEquals("tax march", TagCodec.normalise("tax, march"))
        assertEquals(listOf("tax march"), TagCodec.parse("tax march"))
    }

    @Test
    fun `whitespace and newlines collapse`() {
        assertEquals("site visit", TagCodec.normalise("  site\n\tvisit  "))
    }

    @Test
    fun `parse splits the stored column and ignores rubbish`() {
        assertEquals(listOf("tax", "March"), TagCodec.parse("tax,March"))
        assertEquals(listOf("tax"), TagCodec.parse("tax, ,###"))
        assertTrue(TagCodec.parse(null).isEmpty())
        assertTrue(TagCodec.parse("").isEmpty())
    }

    @Test
    fun `case-only duplicates collapse when reading and when writing`() {
        assertEquals(listOf("Tax"), TagCodec.parse("Tax,tax,TAX"))
        assertEquals("Tax", TagCodec.join(listOf("Tax", "tax", "TAX")))
    }

    @Test
    fun `add keeps order and refuses duplicates`() {
        val tags = TagCodec.add(listOf("tax", "march"), "March")
        assertEquals(listOf("tax", "march"), tags)
        assertEquals(listOf("tax", "march", "paid"), TagCodec.add(tags, " paid "))
        assertEquals(listOf("tax", "march"), TagCodec.add(tags, "   "))
    }

    @Test
    fun `remove ignores case`() {
        assertEquals(listOf("march"), TagCodec.remove(listOf("tax", "march"), "TAX"))
        assertEquals(listOf("tax", "march"), TagCodec.remove(listOf("tax", "march"), "paid"))
    }

    @Test
    fun `there is a hard cap on both count and length`() {
        val many = (1..20).map { "tag$it" }
        val stored = TagCodec.parse(TagCodec.join(many))
        assertEquals(TagCodec.MAX_TAGS, stored.size)
        assertEquals("tag1", stored.first())

        val long = TagCodec.normalise("x".repeat(80))
        assertEquals(TagCodec.MAX_TAG_LENGTH, long?.length)
    }

    @Test
    fun `whatever is written reads back the same`() {
        val tags = listOf("tax", "March 2026", "client: Ahmed", "site visit")
        assertEquals(tags, TagCodec.parse(TagCodec.join(tags)))
    }

    @Test
    fun `merge sorts every scan's tags alphabetically and drops duplicates`() {
        val rows = listOf("tax,March", "march", "", "Zebra,tax")
        assertEquals(listOf("March", "tax", "Zebra"), TagCodec.merge(rows))
    }
}
