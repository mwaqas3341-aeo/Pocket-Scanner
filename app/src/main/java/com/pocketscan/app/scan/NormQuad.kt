package com.pocketscan.app.scan

import kotlin.math.abs

/**
 * A document quad in *normalized* image coordinates (0f..1f), ordered
 * top-left, top-right, bottom-right, bottom-left.
 *
 * Stored in Room as a flat comma separated string: "tlX,tlY,trX,trY,brX,brY,blX,blY".
 */
data class NormQuad(
    val tlX: Float, val tlY: Float,
    val trX: Float, val trY: Float,
    val brX: Float, val brY: Float,
    val blX: Float, val blY: Float
) {
    fun flat(): FloatArray = floatArrayOf(tlX, tlY, trX, trY, brX, brY, blX, blY)

    /** True when the quad covers the whole frame (nothing to correct). */
    fun isFull(tolerance: Float = 0.01f): Boolean =
        abs(tlX) < tolerance && abs(tlY) < tolerance &&
            abs(trX - 1f) < tolerance && abs(trY) < tolerance &&
            abs(brX - 1f) < tolerance && abs(brY - 1f) < tolerance &&
            abs(blX) < tolerance && abs(blY - 1f) < tolerance

    fun encode(): String = listOf(tlX, tlY, trX, trY, brX, brY, blX, blY)
        .joinToString(",") { String.format(java.util.Locale.US, "%.5f", it) }

    companion object {
        val FULL = NormQuad(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)

        fun decode(value: String?): NormQuad? {
            if (value.isNullOrBlank()) return null
            val parts = value.split(",").mapNotNull { it.trim().toFloatOrNull() }
            if (parts.size != 8) return null
            return NormQuad(
                parts[0], parts[1], parts[2], parts[3],
                parts[4], parts[5], parts[6], parts[7]
            )
        }
    }
}
