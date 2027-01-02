package com.pocketscan.app.backup

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The manifest is a file format that outlives the build that wrote it.
 *
 * Two things have to hold forever: a scan written by this version restores with its labels and
 * its folder, and an archive written by an **older** version still restores at all. The second
 * one is why the new keys are optional rather than required — a backup taken last year is the
 * only copy somebody has.
 */
class DocumentArchiveTest {

    private fun page(position: Int = 0) = DocumentArchive.ManifestPage(
        id = "page-$position",
        position = position,
        originalEntry = "p$position-original.jpg",
        processedEntry = null,
        filter = "original",
        quad = null,
        brightness = 0,
        contrast = 0,
        detail = 0,
        ocrText = null,
        ocrWords = null,
        ocrSource = null
    )

    @Test
    fun `tags and the folder name survive the round trip`() {
        val manifest = DocumentArchive.manifestOf(
            documentId = "doc-1",
            name = "Invoices March",
            createdAt = 1_700_000_000_000,
            updatedAt = 1_700_000_100_000,
            pages = listOf(page(0)),
            tags = "tax,March",
            folderName = "Invoices"
        )
        val restored = DocumentArchive.parseManifest(manifest)
        assertEquals("tax,March", restored?.tags)
        assertEquals("Invoices", restored?.folderName)
        assertEquals("Invoices March", restored?.name)
        assertEquals(1, restored?.pages?.size)
    }

    @Test
    fun `an empty label list and an unfiled scan stay empty`() {
        val manifest = DocumentArchive.manifestOf(
            documentId = "doc-2",
            name = "Notes",
            createdAt = 1,
            updatedAt = 2,
            pages = listOf(page(0))
        )
        // Not written at all when there is nothing to say, so the file stays small.
        assertTrue(!manifest.has("tags"))
        assertTrue(!manifest.has("folder"))
        val restored = DocumentArchive.parseManifest(manifest)
        assertEquals("", restored?.tags)
        assertNull(restored?.folderName)
    }

    @Test
    fun `an archive from the previous version still restores`() {
        // Exactly what v1.24 wrote: no tags, no folder, version 1.
        val old = JSONObject(
            """
            {
              "version": 1,
              "id": "doc-3",
              "name": "Old scan",
              "createdAt": 1690000000000,
              "updatedAt": 1690000001000,
              "pages": [
                {
                  "id": "page-0",
                  "position": 0,
                  "original": "p0-original.jpg",
                  "filter": "original",
                  "brightness": 0,
                  "contrast": 0,
                  "detail": 0
                }
              ]
            }
            """.trimIndent()
        )
        val restored = DocumentArchive.parseManifest(old)
        assertEquals("Old scan", restored?.name)
        assertEquals("", restored?.tags)
        assertNull(restored?.folderName)
        assertEquals(1, restored?.pages?.size)
        assertEquals("p0-original.jpg", restored?.pages?.first()?.originalEntry)
    }

    @Test
    fun `a blank folder name is read as unfiled`() {
        val manifest = DocumentArchive.manifestOf(
            documentId = "doc-4",
            name = "Scan",
            createdAt = 1,
            updatedAt = 2,
            pages = listOf(page(0)),
            folderName = "   "
        )
        assertTrue(!manifest.has("folder"))
        assertNull(DocumentArchive.parseManifest(manifest)?.folderName)
    }

    @Test
    fun `the manifest announces the format version it was written with`() {
        val manifest = DocumentArchive.manifestOf(
            documentId = "doc-5",
            name = "Scan",
            createdAt = 1,
            updatedAt = 2,
            pages = listOf(page(0))
        )
        assertEquals(2, manifest.optInt("version"))
    }
}
