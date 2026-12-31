package com.pocketscan.app.ui.tools

import android.content.Context

/**
 * The last few tools the user opened, so the Tools tab can offer them first.
 *
 * Most people use two or three tools and ignore the rest; putting those three at the top of the
 * tab is the difference between "where is it" and one tap.
 */
object RecentTools {

    private const val PREFS = "pocketscan_recent_tools"
    private const val KEY = "ids"
    private const val MAX = 3

    fun record(context: Context, tool: ToolId) {
        if (tool == ToolId.UPDATE) return
        val current = read(context).toMutableList()
        current.remove(tool)
        current.add(0, tool)
        val trimmed = current.take(MAX)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, trimmed.joinToString(",") { it.name })
            .apply()
    }

    fun read(context: Context): List<ToolId> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)
            .orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(',')
            .mapNotNull { name -> ToolId.entries.firstOrNull { it.name == name } }
            .take(MAX)
    }
}
