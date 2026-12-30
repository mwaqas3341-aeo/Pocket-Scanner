package com.pocketscan.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The web fallback only has a redirect header or a page of HTML to work with, so the tag
 * extraction is worth pinning down in tests.
 */
class UpdateCheckerTest {

    @Test
    fun `reads the version out of a redirect location`() {
        assertEquals(
            "1.2.0",
            UpdateChecker.extractVersion("https://github.com/mwaqas3341-aeo/Pocket-Scanner/releases/tag/v1.2.0")
        )
    }

    @Test
    fun `reads the version out of release page html`() {
        val html = """
            <a href="/mwaqas3341-aeo/Pocket-Scanner/releases/tag/v1.2.0" data-view-component="true">
              PocketScan 1.2.0
            </a>
            <a href="/mwaqas3341-aeo/Pocket-Scanner/releases/tag/v1.0.1">older</a>
        """.trimIndent()
        assertEquals("1.2.0", UpdateChecker.extractVersion(html))
    }

    @Test
    fun `accepts a tag without the v prefix`() {
        assertEquals("3.0.1", UpdateChecker.extractVersion("https://x/releases/tag/3.0.1"))
    }

    @Test
    fun `returns null when there is nothing to parse`() {
        assertNull(UpdateChecker.extractVersion(null))
        assertNull(UpdateChecker.extractVersion(""))
        assertNull(UpdateChecker.extractVersion("no release link on this page"))
        assertNull(UpdateChecker.extractVersion("https://github.com/o/r/releases/tag/"))
    }

    @Test
    fun `normalize drops a single leading v`() {
        assertEquals("1.2.0", UpdateChecker.normalize("v1.2.0"))
        assertEquals("1.2.0", UpdateChecker.normalize("V1.2.0"))
        assertEquals("1.2.0", UpdateChecker.normalize(" 1.2.0 "))
    }

    @Test
    fun `extracted versions compare correctly against the installed one`() {
        val remote = UpdateChecker.extractVersion("https://github.com/o/r/releases/tag/v1.2.1")!!
        assertEquals(true, VersionCompare.isNewer(remote, "1.0.1"))
        assertEquals(false, VersionCompare.isNewer(remote, "1.2.1"))
    }
}
