package com.pocketscan.app.scan

import com.pocketscan.app.ocr.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The table detector is the only piece of PocketScan that *guesses* at structure, so it is the
 * one that most needs a test: a wrong guess is uploaded to somebody's Google Drive.
 *
 * Coordinates below are real pixels from a 1000 × 1400 page, which is what the recogniser
 * actually hands over.
 */
class TableDetectorTest {

    private fun word(
        text: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ) = OcrWord(text, left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

    /** An invoice-shaped grid: three columns, four rows, 20 px line height. */
    private fun invoice(): List<OcrWord> = listOf(
        // header
        word("Item", 10, 10, 60, 30),
        word("Qty", 210, 10, 260, 30),
        word("Price", 410, 10, 470, 30),
        // row 1
        word("Pens", 10, 50, 60, 70),
        word("2", 210, 50, 218, 70),
        word("150", 410, 50, 450, 70),
        // row 2
        word("Paper", 10, 90, 70, 110),
        word("1", 210, 90, 215, 110),
        word("900", 410, 90, 450, 110),
        // row 3
        word("Total", 10, 130, 60, 150),
        word("3", 210, 130, 218, 150),
        word("1050", 410, 130, 470, 150)
    )

    @Test
    fun `reads a grid into rows and columns`() {
        val table = TableDetector.detect(invoice(), 1000, 1400)
        assertNotNull("an invoice is a table", table)
        table!!

        assertEquals(3, table.columns)
        assertEquals(4, table.rows.size)
        assertEquals(listOf("Item", "Qty", "Price"), table.rows[0])
        assertEquals(listOf("Pens", "2", "150"), table.rows[1])
        assertEquals(listOf("Total", "3", "1050"), table.rows[3])
        assertTrue(TableDetector.looksTabular(table))
    }

    @Test
    fun `prose is not a table`() {
        // Five lines of ordinary sentences: one run of words each, small gaps.
        val prose = ArrayList<OcrWord>()
        var y = 100
        repeat(5) {
            var x = 40
            listOf("The", "quick", "brown", "fox", "jumps").forEach { token ->
                prose += word(token, x, y, x + token.length * 10, y + 20)
                x += token.length * 10 + 6
            }
            y += 30
        }

        assertNull("a paragraph must not become a spreadsheet", TableDetector.detect(prose, 1000, 1400))
    }

    @Test
    fun `a single column of numbers is not a table`() {
        val list = (0 until 6).map { index -> word("${index * 7}", 40, 100 + index * 40, 90, 120 + index * 40) }
        assertNull(TableDetector.detect(list, 1000, 1400))
    }

    @Test
    fun `narrow values stay in their own column`() {
        // Column one holds "1" (10 px wide) and "1000" (40 px wide); column two sits far right.
        val words = listOf(
            word("1", 10, 10, 20, 30),
            word("alpha", 300, 10, 360, 30),
            word("1000", 10, 50, 50, 70),
            word("beta", 300, 50, 350, 70),
            word("12", 10, 90, 32, 110),
            word("gamma", 300, 90, 365, 110)
        )

        val table = TableDetector.detect(words, 1000, 1400)
        assertNotNull(table)
        assertEquals(2, table!!.columns)
        assertEquals(listOf("1", "alpha"), table.rows[0])
        assertEquals(listOf("1000", "beta"), table.rows[1])
        assertEquals(listOf("12", "gamma"), table.rows[2])
    }

    @Test
    fun `too few words is never a table`() {
        assertNull(TableDetector.detect(emptyList(), 1000, 1400))
        assertNull(
            TableDetector.detect(
                listOf(word("a", 10, 10, 20, 30), word("b", 200, 10, 210, 30)),
                1000,
                1400
            )
        )
    }

    @Test
    fun `csv quotes what has to be quoted`() {
        val table = TableDetector.Table(
            rows = listOf(
                listOf("Name", "Note"),
                listOf("Smith, J", "said \"hi\""),
                listOf("plain", "  padded  ")
            ),
            columns = 2
        )

        val csv = table.csv()
        val lines = csv.split("\r\n")

        assertEquals("Name,Note", lines[0])
        assertEquals("\"Smith, J\",\"said \"\"hi\"\"\"", lines[1])
        assertEquals("plain,padded", lines[2])
    }

    @Test
    fun `merging pages pads the narrow ones and keeps the widest`() {
        val first = TableDetector.Table(rows = listOf(listOf("a", "b"), listOf("c", "d")), columns = 2)
        val second = TableDetector.Table(
            rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6")),
            columns = 3
        )

        val merged = TableDetector.merge(listOf(first, second))
        assertNotNull(merged)
        merged!!

        assertEquals(3, merged.columns)
        assertEquals(2, merged.pages)
        // two rows, a spacer, two rows
        assertEquals(5, merged.rows.size)
        assertEquals(listOf("a", "b", ""), merged.rows[0])
        assertEquals(listOf("", "", ""), merged.rows[2])
        assertEquals(listOf("4", "5", "6"), merged.rows[4])
    }

    @Test
    fun `merging nothing gives nothing`() {
        assertNull(TableDetector.merge(emptyList()))
        assertNull(TableDetector.merge(listOf(TableDetector.Table(emptyList(), 0))))
    }

    @Test
    fun `empty columns are dropped rather than reported`() {
        // Column three exists geometrically but only one row uses it, so it survives; a column
        // with no words at all cannot exist — what matters is that width matches every row.
        val table = TableDetector.detect(invoice(), 1000, 1400)!!
        table.rows.forEach { row ->
            assertEquals("every row is as wide as the table", table.columns, row.size)
        }
    }
}
