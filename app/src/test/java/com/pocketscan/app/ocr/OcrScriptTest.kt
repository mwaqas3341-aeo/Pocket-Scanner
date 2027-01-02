package com.pocketscan.app.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The script setting is stored as a string, so the strings are the contract.
 *
 * A changed id silently switches somebody's phone back to Latin on the next launch, and two
 * scripts sharing an id would make one of them unselectable. Both are cheap to check and
 * expensive to notice in the field.
 */
class OcrScriptTest {

    @Test
    fun `every script has a distinct, non-empty id`() {
        val ids = OcrScript.entries.map { it.id }
        assertEquals("ids must be unique", ids.size, ids.toSet().size)
        assertTrue(ids.none { it.isBlank() })
        // Lower case and no spaces: they are written into SharedPreferences and work names.
        assertTrue(ids.all { id -> id == id.lowercase() && !id.contains(' ') })
    }

    @Test
    fun `stored ids read back to the same script`() {
        OcrScript.entries.forEach { script ->
            assertEquals(script, OcrScript.fromId(script.id))
        }
    }

    @Test
    fun `a missing or unknown id falls back to Latin`() {
        assertEquals(OcrScript.LATIN, OcrScript.fromId(null))
        assertEquals(OcrScript.LATIN, OcrScript.fromId(""))
        assertEquals(OcrScript.LATIN, OcrScript.fromId("klingon"))
        assertEquals(OcrScript.DEFAULT, OcrScript.fromId("klingon"))
    }

    @Test
    fun `each script names the module that delivers its model`() {
        val modules = OcrScript.entries.map { it.module }
        assertEquals(modules.size, modules.toSet().size)
        assertTrue(
            "every script must come from Play services, not from the APK",
            modules.all { it.startsWith("play-services-mlkit-text-recognition") }
        )
        // The Latin module is the plain artifact name; the others carry their script.
        OcrScript.entries.filter { it != OcrScript.LATIN }.forEach { script ->
            assertEquals(
                "play-services-mlkit-text-recognition-${script.id}",
                script.module
            )
        }
    }

    @Test
    fun `the picker shows something in the script and names its languages`() {
        OcrScript.entries.forEach { script ->
            assertTrue(script.sample.isNotBlank())
            assertTrue(script.languages.isNotBlank())
            // A label is shown as-is, so it is capitalised; the id is not.
            assertTrue(script.label.first().isUpperCase())
        }
        assertTrue(OcrScript.DEVANAGARI.languages.contains("Hindi"))
    }

    @Test
    fun `the scripts that cannot be read are listed so the app can say so`() {
        // Urdu and Arabic are the ones users here ask for and ML Kit has no model for at all.
        assertTrue(OcrScript.unsupported.contains("Urdu"))
        assertTrue(OcrScript.unsupported.contains("Arabic"))
        // Nothing in that list may also be offered.
        val offered = OcrScript.entries.map { it.label.lowercase() }
        assertTrue(OcrScript.unsupported.none { name -> offered.contains(name.lowercase()) })
    }
}
