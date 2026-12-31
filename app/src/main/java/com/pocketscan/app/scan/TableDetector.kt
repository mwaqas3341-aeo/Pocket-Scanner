package com.pocketscan.app.scan

import com.pocketscan.app.ocr.OcrWord
import kotlin.math.abs
import kotlin.math.max

/**
 * Rebuilds a table out of the OCR word boxes.
 *
 * The recogniser gives words with a box each and no idea what a "column" is, so the shape is
 * recovered from geometry alone, in three passes:
 *
 * 1. **Lines** — words whose vertical centres are within about half a line height of each
 *    other are the same row.
 * 2. **Cells** — inside a row, a gap much wider than the letters themselves is a cell
 *    boundary. A normal space is narrow; a column gap is not.
 * 3. **Columns** — every cell's horizontal centre is matched to the nearest column centre,
 *    where the column centres themselves come from clustering all the cells on the page. This
 *    is what keeps a short entry in a wide column (a date, a number) in the right place.
 *
 * A page only counts as a table when it really looks like one — two or more columns and two
 * or more rows, with most rows actually split into several cells. Prose must not be exported
 * as a one-column spreadsheet.
 */
object TableDetector {

    /** Rows of cells, already padded so every row has the same number of cells. */
    data class Table(
        val rows: List<List<String>>,
        val columns: Int,
        /** How many pages contributed, for the UI to be honest about it. */
        val pages: Int = 1
    ) {
        val isEmpty: Boolean get() = rows.isEmpty() || columns == 0

        /** RFC 4180 quoting: commas, quotes and newlines are safe. */
        fun csv(): String = rows.joinToString("\r\n") { row ->
            row.joinToString(",") { cell -> quote(cell) }
        }

        private fun quote(value: String): String {
            val trimmed = value.trim()
            if (trimmed.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return trimmed
            return "\"" + trimmed.replace("\"", "\"\"") + "\""
        }

        /** A few rows for the preview sheet in the app. */
        fun preview(limit: Int = 6): List<List<String>> = rows.take(limit)
    }

    /**
     * One page's table, or null when the page is not tabular.
     *
     * [pageWidth]/[pageHeight] are only used to reject boxes that are not really on the page.
     */
    fun detect(words: List<OcrWord>, pageWidth: Int, pageHeight: Int): Table? {
        val usable = words.filter { word ->
            word.text.isNotBlank() &&
                word.right > word.left &&
                word.bottom > word.top &&
                (pageWidth <= 0 || word.left < pageWidth) &&
                (pageHeight <= 0 || word.top < pageHeight)
        }
        if (usable.size < 4) return null

        val heights = usable.map { it.bottom - it.top }.sorted()
        val lineHeight = heights[heights.size / 2].coerceAtLeast(1f)

        // The thinnest word on the page is a good stand-in for one character, which is what
        // separates "two words" from "two columns".
        val charWidth = usable
            .map { (it.right - it.left) / max(1, it.text.length) }
            .sorted()
            .first()
            .coerceAtLeast(0.5f)

        val lines = groupIntoLines(usable, lineHeight)
        if (lines.size < 2) return null

        val cellGap = max(lineHeight * 1.1f, charWidth * 2.6f)
        val rowsOfCells = lines.map { line -> splitIntoCells(line, cellGap) }

        val multiCellRows = rowsOfCells.count { it.size >= 2 }
        if (multiCellRows < 2) return null

        val columnCentres = clusterColumns(rowsOfCells, lineHeight)
        if (columnCentres.size < 2) return null

        val rows = rowsOfCells.map { cells ->
            val row = MutableList(columnCentres.size) { "" }
            cells.forEach { cell ->
                val centre = (cell.left + cell.right) / 2f
                val index = nearestColumn(columnCentres, centre)
                // Two cells landing in one column on the same row: keep both words, don't
                // drop one on the floor.
                row[index] = if (row[index].isEmpty()) {
                    cell.text
                } else {
                    row[index] + " " + cell.text
                }
            }
            row
        }

        // Empty columns are dropped last, so the width reported must be the width that survived.
        val trimmed = trimTrailingBlanks(rows)
        val width = trimmed.firstOrNull()?.size ?: columnCentres.size
        return Table(rows = trimmed, columns = width)
    }

    /**
     * Stacks several pages into one table: the first table's column count wins (the widest is
     * used when a later page is wider), and pages are separated by a blank row so the sheet
     * stays readable.
     */
    fun merge(tables: List<Table>): Table? {
        val useful = tables.filter { !it.isEmpty }
        if (useful.isEmpty()) return null
        if (useful.size == 1) return useful.first()

        val columns = useful.maxOf { it.columns }
        val rows = ArrayList<List<String>>()
        useful.forEachIndexed { index, table ->
            if (index > 0) rows.add(List(columns) { "" })
            table.rows.forEach { row ->
                rows.add(row + List(columns - row.size) { "" })
            }
        }
        return Table(rows = rows, columns = columns, pages = useful.size)
    }

    // -------------------------------------------------------------- pass 1: lines

    private class Cell(val text: String, val left: Float, val right: Float)

    private fun groupIntoLines(words: List<OcrWord>, lineHeight: Float): List<List<OcrWord>> {
        val tolerance = lineHeight * 0.55f
        val lines = ArrayList<MutableList<OcrWord>>()
        val centres = ArrayList<Float>()

        words.sortedBy { (it.top + it.bottom) / 2f }.forEach { word ->
            val centre = (word.top + word.bottom) / 2f
            var target = -1
            for (index in lines.indices) {
                if (abs(centres[index] - centre) <= tolerance) {
                    target = index
                    break
                }
            }
            if (target >= 0) {
                lines[target].add(word)
                centres[target] = (centres[target] + centre) / 2f
            } else {
                lines.add(mutableListOf(word))
                centres.add(centre)
            }
        }

        return lines
            .map { line -> line.sortedBy { it.left } }
            .filter { it.isNotEmpty() }
    }

    // -------------------------------------------------------------- pass 2: cells

    private fun splitIntoCells(line: List<OcrWord>, gap: Float): List<Cell> {
        val cells = ArrayList<Cell>()
        var text = StringBuilder()
        var left = line.first().left
        var right = line.first().right

        line.forEachIndexed { index, word ->
            if (index == 0) {
                text = StringBuilder(word.text)
                left = word.left
                right = word.right
                return@forEachIndexed
            }
            val space = word.left - right
            if (space > gap) {
                cells.add(Cell(text.toString(), left, right))
                text = StringBuilder(word.text)
                left = word.left
                right = word.right
            } else {
                text.append(' ').append(word.text)
                right = max(right, word.right)
            }
        }
        cells.add(Cell(text.toString(), left, right))
        return cells
    }

    // ------------------------------------------------------------ pass 3: columns

    /**
     * Clusters every cell centre on the page into columns.
     *
     * Single-linkage with a generous tolerance: a column of short values has centres that
     * wander, and it is worse to split one column in two than to merge two neighbours.
     */
    private fun clusterColumns(rows: List<List<Cell>>, lineHeight: Float): List<Float> {
        val centres = rows.flatMap { row -> row.map { (it.left + it.right) / 2f } }.sorted()
        if (centres.isEmpty()) return emptyList()

        val tolerance = lineHeight * 2.2f
        val columns = ArrayList<MutableList<Float>>()
        centres.forEach { centre ->
            val last = columns.lastOrNull()
            if (last != null && centre - last.average() <= tolerance) {
                last.add(centre)
            } else {
                columns.add(mutableListOf(centre))
            }
        }
        return columns.map { it.average().toFloat() }.sorted()
    }

    private fun nearestColumn(centres: List<Float>, value: Float): Int {
        var best = 0
        var bestDistance = Float.MAX_VALUE
        centres.forEachIndexed { index, centre ->
            val distance = abs(centre - value)
            if (distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return best
    }

    // ------------------------------------------------------------- tidy up

    /** Drops columns that ended up completely empty, and rows at the bottom that are too. */
    private fun trimTrailingBlanks(rows: List<List<String>>): List<List<String>> {
        val kept = rows
            .map { row -> row.map { it.trim() } }
            .filter { row -> row.any { it.isNotEmpty() } }
        if (kept.isEmpty()) return kept

        val width = kept.maxOf { it.size }
        val usedColumns = (0 until width).filter { column ->
            kept.any { row -> row.getOrNull(column).orEmpty().isNotEmpty() }
        }
        return kept.map { row -> usedColumns.map { column -> row.getOrNull(column).orEmpty() } }
    }

    /** Sanity check used by the UI before offering the button. */
    fun looksTabular(table: Table?): Boolean =
        table != null && !table.isEmpty && table.columns >= 2 && table.rows.size >= 2
}
