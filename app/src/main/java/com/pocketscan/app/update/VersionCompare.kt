package com.pocketscan.app.update

/**
 * Tiny semantic-version comparison. Handles "1.2.0", "v1.2.0", "1.2", "1.2.0-beta1"
 * and anything with a numeric prefix per segment. Missing segments count as 0, so
 * "1.2" and "1.2.0" compare equal.
 */
object VersionCompare {

    fun parse(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split('.', '-', '_', '+', ' ')
            .filter { it.isNotEmpty() }
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    /** Negative when [a] is older, 0 when equal, positive when [a] is newer. */
    fun compare(a: String, b: String): Int {
        val left = parse(a)
        val right = parse(b)
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    fun isNewer(remote: String, local: String): Boolean = compare(remote, local) > 0
}
