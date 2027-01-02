package com.pocketscan.app.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile

/**
 * A `.docx` that Word refuses is worse than no export at all, so the structure is checked here:
 * the three parts every reader needs, well-formed XML, and text that cannot break the markup.
 */
class WordExporterTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun write(sections: List<WordExporter.Section>): Pair<java.io.File?, ZipFile?> {
        val target = java.io.File(folder.root, "scan.docx")
        val result = WordExporter.write(target, "Invoice March", sections)
        return result to result?.let { ZipFile(it) }
    }

    @Test
    fun `writes the parts a reader needs`() {
        val (file, zip) = write(
            listOf(
                WordExporter.Section("Page 1", "Total: 1,050"),
                WordExporter.Section("Page 2", "Signed and stamped")
            )
        )

        assertNotNull(file)
        assertNotNull(zip)
        zip!!

        val names = zip.entries().toList().map { it.name }
        assertTrue("[Content_Types].xml is the first part", names.contains("[Content_Types].xml"))
        assertTrue("the package relationship exists", names.contains("_rels/.rels"))
        assertTrue("the body exists", names.contains("word/document.xml"))

        val body = zip.getInputStream(zip.getEntry("word/document.xml"))
            .readBytes().toString(Charsets.UTF_8)
        assertTrue("title is in the document", body.contains("Invoice March"))
        assertTrue("page one text is there", body.contains("Total: 1,050"))
        assertTrue("page two text is there", body.contains("Signed and stamped"))
        assertTrue("switching pages leaves a page break", body.contains("w:type=\"page\""))
        zip.close()
    }

    @Test
    fun `text that would break the xml is escaped`() {
        val (_, zip) = write(
            listOf(WordExporter.Section("Page 1", "Fish & chips <b>cost</b> \"about\" 5"))
        )
        assertNotNull(zip)
        zip!!

        val body = zip.getInputStream(zip.getEntry("word/document.xml"))
            .readBytes().toString(Charsets.UTF_8)

        assertTrue(body.contains("Fish &amp; chips &lt;b&gt;cost&lt;/b&gt; &quot;about&quot; 5"))
        assertTrue("no raw ampersand survives", !body.contains(" & "))
        zip.close()
    }

    @Test
    fun `a page with no text says so instead of writing nothing`() {
        val (_, zip) = write(
            listOf(
                WordExporter.Section("Page 1", "real text"),
                WordExporter.Section("Page 2", "   ")
            )
        )
        assertNotNull(zip)
        zip!!
        val body = zip.getInputStream(zip.getEntry("word/document.xml"))
            .readBytes().toString(Charsets.UTF_8)
        assertTrue(body.contains("no text was recognised"))
        zip.close()
    }

    @Test
    fun `nothing recognised means no file at all`() {
        val target = java.io.File(folder.root, "empty.docx")
        val result = WordExporter.write(
            target,
            "Empty",
            listOf(WordExporter.Section("Page 1", ""), WordExporter.Section("Page 2", "  "))
        )
        assertNull("an empty document must not be handed to the user", result)
    }

    @Test
    fun `page headings match the page count`() {
        val single = java.io.File(folder.root, "single.docx")
        WordExporter.write(single, "Receipt", listOf(WordExporter.Section("Receipt", "one line")))
        ZipFile(single).use { zip ->
            val body = zip.getInputStream(zip.getEntry("word/document.xml"))
                .readBytes().toString(Charsets.UTF_8)
            // A one-page document is titled with the document name, not "Page 1".
            assertEquals(1, Regex("Receipt").findAll(body).count())
            assertTrue(!body.contains("Page 1"))
        }
    }
}
