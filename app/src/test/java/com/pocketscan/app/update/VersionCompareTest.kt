package com.pocketscan.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionCompareTest {

    @Test
    fun `newer patch wins`() {
        assertTrue(VersionCompare.isNewer("1.0.1", "1.0.0"))
        assertFalse(VersionCompare.isNewer("1.0.0", "1.0.1"))
    }

    @Test
    fun `v prefix and missing segments are ignored`() {
        assertTrue(VersionCompare.isNewer("v1.1", "1.0.9"))
        assertEquals(0, VersionCompare.compare("1.2", "1.2.0"))
        assertFalse(VersionCompare.isNewer("1.2.0", "1.2"))
    }

    @Test
    fun `double digit segments compare numerically not alphabetically`() {
        assertTrue(VersionCompare.isNewer("1.10.0", "1.9.0"))
        assertTrue(VersionCompare.isNewer("2.0.0", "1.99.99"))
    }

    @Test
    fun `prerelease suffixes still compare sanely`() {
        assertTrue(VersionCompare.isNewer("1.2.1", "1.2.0-beta1"))
        assertFalse(VersionCompare.isNewer("1.2.0-beta1", "1.2.0"))
    }

    @Test
    fun `garbage does not crash`() {
        assertFalse(VersionCompare.isNewer("", "1.0.0"))
        assertFalse(VersionCompare.isNewer("latest", "1.0.0"))
        assertEquals(0, VersionCompare.compare("abc", "xyz"))
    }
}
