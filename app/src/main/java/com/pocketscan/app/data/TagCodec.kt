package com.pocketscan.app.data

/**
 * Labels on a scan ("tax", "March", "client: Ahmed").
 *
 * Why a comma-separated column instead of a `tags` table and a join: a scan has at most a dozen
 * labels, the list is only ever read with the document itself, and a join table would mean a new
 * entity, a new DAO, a relation and a second query on every library row — for something the user
 * thinks of as a note on the scan, not as a separate object with a life of its own. One `TEXT`
 * column is a single `ALTER TABLE`, survives export and backup unchanged, and search stays a
 * plain `LIKE`.
 *
 * Everything that touches that string goes through here, so the rules live in one place:
 * no commas (they are the separator), no newlines, no label that is only punctuation, no
 * duplicates that differ only in case, and a hard cap so a paste cannot fill the row.
 */
object TagCodec {

    /** What separates one label from the next inside the stored column. */
    const val SEPARATOR = ','

    /** Enough labels to organise a scan without turning the row into a paragraph. */
    const val MAX_TAGS = 12

    /** Long enough for "Receipt — March 2026", short enough to fit on a chip. */
    const val MAX_TAG_LENGTH = 24

    private val WHITESPACE = Regex("\\s+")

    /**
     * Reads the stored column back into labels, dropping anything a hand-edited or older row
     * might contain that [normalise] would not have written.
     */
    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(SEPARATOR)
            .mapNotNull { normalise(it) }
            .distinctBy { it.lowercase() }
            .take(MAX_TAGS)
    }

    /**
     * Turns whatever was typed into a label, or null when it is not one.
     *
     * Commas become spaces rather than being rejected, because people type "tax, march" as a
     * single entry all the time and silently dropping the second half would be worse than
     * storing it as "tax march".
     */
    fun normalise(value: String): String? {
        val cleaned = value
            .replace(SEPARATOR, ' ')
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace(WHITESPACE, " ")
            .trim()
            .take(MAX_TAG_LENGTH)
            .trim()
        if (cleaned.isEmpty()) return null
        // "#" or "***" on their own is a slip of the thumb, not a label worth keeping.
        if (cleaned.none { it.isLetterOrDigit() }) return null
        return cleaned
    }

    /** Writes labels to the column, normalised, de-duplicated and capped. */
    fun join(tags: List<String>): String =
        tags.mapNotNull { raw -> normalise(raw) }
            .distinctBy { it.lowercase() }
            .take(MAX_TAGS)
            .joinToString(SEPARATOR.toString())

    /** Adds one label, keeping the user's order; a duplicate (any case) changes nothing. */
    fun add(tags: List<String>, value: String): List<String> {
        val cleaned = normalise(value) ?: return tags
        if (tags.any { it.equals(cleaned, ignoreCase = true) }) return tags
        if (tags.size >= MAX_TAGS) return tags
        return tags + cleaned
    }

    /** Removes a label, ignoring case so the chip always matches what it shows. */
    fun remove(tags: List<String>, value: String): List<String> =
        tags.filterNot { it.equals(value, ignoreCase = true) }

    /** True when [tags] already contains [value] — used by the suggestions list. */
    fun contains(tags: List<String>, value: String): Boolean =
        tags.any { it.equals(value, ignoreCase = true) }

    /** Sorted, de-duplicated labels across every scan, for the filter row. */
    fun merge(rows: List<String>): List<String> =
        rows.flatMap { parse(it) }
            .distinctBy { it.lowercase() }
            .sortedBy { it.lowercase() }
}
