package com.pocketscan.app.scan

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the recognised text of a scan into a real Word document (`.docx`).
 *
 * Why this exists: a PDF is the right way to *keep* a document, but people also want to *edit*
 * one — retype a line, fix a total, carry the wording over into a letter. Word (or Google Docs,
 * or Pages) needs a `.docx`, not a PDF, so the text is written as editable paragraphs with a
 * heading per page.
 *
 * No library, deliberately. A `.docx` is a ZIP containing three small XML files, and pulling in
 * a document engine would have added megabytes — the whole app is 8 MB. What is written here is
 * the smallest structure Word, Google Docs, Pages and LibreOffice all accept without a repair
 * prompt: the content types, the package relationship, and the body.
 *
 * Text only, no page images: the point is editing, and a scan's picture is already available as
 * a PDF or a JPG. Words keep their reading order and page breaks stay where the pages were.
 */
object WordExporter {

    /** One page of the scan: its 1-based number, the heading to show, and its text. */
    data class Section(val title: String, val text: String)

    /**
     * Writes [sections] into [target], with [documentTitle] as the opening heading.
     * Returns the file, or null when there is nothing to write.
     */
    fun write(target: File, documentTitle: String, sections: List<Section>): File? {
        if (sections.all { it.text.isBlank() }) return null
        target.parentFile?.mkdirs()

        ZipOutputStream(FileOutputStream(target)).use { zip ->
            // The mimetype of the package, and the two parts every reader expects first.
            zip.put("[Content_Types].xml", CONTENT_TYPES)
            zip.put("_rels/.rels", ROOT_RELS)
            zip.put("word/document.xml", documentXml(documentTitle, sections))
        }
        return target.takeIf { it.length() > 0 }
    }

    private fun ZipOutputStream.put(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun documentXml(title: String, sections: List<Section>): String {
        val body = StringBuilder()

        body.append(paragraph(title, bold = true, size = 32, centred = false))
        body.append(paragraph("Scanned with PocketScan", size = 18, colour = "808080"))

        sections.forEachIndexed { index, section ->
            // The first page follows the title; every later page starts on a new sheet.
            if (index > 0) body.append(PAGE_BREAK)
            body.append(paragraph(section.title, bold = true, size = 26))

            val lines = section.text.lines()
            if (lines.all { it.isBlank() }) {
                body.append(paragraph("(no text was recognised on this page)", size = 20, colour = "808080"))
            } else {
                lines.forEach { line ->
                    body.append(
                        if (line.isBlank()) {
                            // A blank line stays a blank line rather than being collapsed.
                            "<w:p/>"
                        } else {
                            paragraph(line.trimEnd(), size = 22)
                        }
                    )
                }
            }
        }

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>
"""
    }

    /** A single paragraph. [size] is in half-points, which is what OOXML uses. */
    private fun paragraph(
        text: String,
        bold: Boolean = false,
        size: Int = 22,
        colour: String? = null,
        centred: Boolean = false
    ): String {
        val properties = StringBuilder("<w:rPr>")
        if (bold) properties.append("<w:b/>")
        properties.append("<w:sz w:val=\"").append(size).append("\"/>")
        colour?.let { properties.append("<w:color w:val=\"").append(it).append("\"/>") }
        properties.append("</w:rPr>")

        val paragraphProperties =
            if (centred) "<w:pPr><w:jc w:val=\"center\"/></w:pPr>" else ""

        return "<w:p>$paragraphProperties<w:r>$properties<w:t xml:space=\"preserve\">" +
            escape(text) + "</w:t></w:r></w:p>"
    }

    /**
     * XML escaping, plus the control characters that make Word refuse a file outright.
     * Tabs survive as tabs because OCR text sometimes has them.
     */
    private fun escape(value: String): String {
        val builder = StringBuilder(value.length + 16)
        value.forEach { character ->
            when {
                character == '&' -> builder.append("&amp;")
                character == '<' -> builder.append("&lt;")
                character == '>' -> builder.append("&gt;")
                character == '"' -> builder.append("&quot;")
                character == '\t' -> builder.append("\t")
                character == '\n' -> builder.append(" ")
                character.code < 0x20 -> Unit // drop the rest: illegal in XML 1.0
                else -> builder.append(character)
            }
        }
        return builder.toString()
    }

    private const val PAGE_BREAK = """<w:p><w:r><w:br w:type="page"/></w:r></w:p>"""

    private const val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>
"""

    private const val ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>
"""
}
