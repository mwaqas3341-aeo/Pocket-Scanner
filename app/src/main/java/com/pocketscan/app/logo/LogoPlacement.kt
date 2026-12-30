package com.pocketscan.app.logo

import com.pocketscan.app.stamp.StampPlacement

/** Which corner a logo sits in. Stored by name, so adding one later cannot shuffle old settings. */
enum class LogoCorner(val label: String) {
    TOP_LEFT("Top left"),
    TOP_RIGHT("Top right"),
    BOTTOM_LEFT("Bottom left"),
    BOTTOM_RIGHT("Bottom right"),
    CENTRE("Centre");

    companion object {
        fun fromName(name: String?): LogoCorner =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: BOTTOM_RIGHT
    }
}

/**
 * Corner + size → the page fractions [com.pocketscan.app.stamp.StampRenderer] draws in.
 *
 * One implementation for both the manual Logo screen and the automatic one, so a logo applied
 * while scanning lands in exactly the same place as one applied by hand.
 */
object LogoPlacement {

    fun forCorner(corner: LogoCorner, size: Float): StampPlacement {
        val width = size.coerceIn(0.06f, 0.7f)
        val margin = (width / 2f + 0.035f).coerceAtMost(0.46f)
        return when (corner) {
            LogoCorner.TOP_LEFT -> StampPlacement(margin, margin, width)
            LogoCorner.TOP_RIGHT -> StampPlacement(1f - margin, margin, width)
            LogoCorner.BOTTOM_LEFT -> StampPlacement(margin, 1f - margin, width)
            LogoCorner.BOTTOM_RIGHT -> StampPlacement(1f - margin, 1f - margin, width)
            LogoCorner.CENTRE -> StampPlacement(0.5f, 0.5f, width)
        }
    }
}
