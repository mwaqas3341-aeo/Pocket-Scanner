package com.pocketscan.app.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * How new scans are named.
 *
 * Asked once in Profile → File naming and remembered from then on, because "Scan 30 Dec 2026,
 * 15:21" is exactly right for one person and useless for the next. The three styles cover what
 * people actually do: date-and-time (a diary), date only (a day's paperwork), and a numbered
 * series ("Invoice 001"), which is what offices need when the name has to match a paper file.
 */
class NamePreferences(context: Context) {

    enum class Style(val id: String, val label: String, val hint: String) {
        DATE_TIME("datetime", "Date and time", "Scan 30 Dec 2026, 15:21"),
        DATE("date", "Date only", "Scan 30 Dec 2026"),
        NUMBERED("numbered", "Numbered series", "Invoice 001, Invoice 002, …")
    }

    enum class DateStyle(val id: String, val label: String, val pattern: String) {
        LONG("long", "30 Dec 2026", "d MMM yyyy"),
        DMY("dmy", "30-12-2026", "dd-MM-yyyy"),
        YMD("ymd", "2026-12-30", "yyyy-MM-dd")
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var style: Style
        get() = Style.entries.firstOrNull { it.id == prefs.getString(KEY_STYLE, null) }
            ?: Style.DATE_TIME
        set(value) = prefs.edit().putString(KEY_STYLE, value.id).apply()

    /** The word(s) in front of the date or number: "Scan", "Invoice", a client's name. */
    var prefix: String
        get() = prefs.getString(KEY_PREFIX, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_PREFIX
        set(value) = prefs.edit()
            .putString(KEY_PREFIX, value.trim().ifBlank { DEFAULT_PREFIX }.take(24))
            .apply()

    var dateStyle: DateStyle
        get() = DateStyle.entries.firstOrNull { it.id == prefs.getString(KEY_DATE_STYLE, null) }
            ?: DateStyle.LONG
        set(value) = prefs.edit().putString(KEY_DATE_STYLE, value.id).apply()

    /**
     * The next name. [sequence] is the number of scans already in the library, so a numbered
     * series continues instead of restarting at 001 on every capture.
     */
    fun nameFor(timestamp: Long, sequence: Int): String {
        val prefix = prefix
        return when (style) {
            Style.DATE_TIME -> {
                val format = SimpleDateFormat("${dateStyle.pattern}, HH:mm", Locale.getDefault())
                "$prefix ${format.format(Date(timestamp))}"
            }

            Style.DATE -> {
                val format = SimpleDateFormat(dateStyle.pattern, Locale.getDefault())
                "$prefix ${format.format(Date(timestamp))}"
            }

            Style.NUMBERED -> "$prefix ${(sequence + 1).toString().padStart(3, '0')}"
        }
    }

    /** One line for the Profile screen: "Named like: Scan 30 Dec 2026, 15:21". */
    fun previewLabel(): String = "Named like: ${nameFor(System.currentTimeMillis(), 0)}"

    private companion object {
        const val PREFS = "pocketscan_naming"
        const val KEY_STYLE = "style"
        const val KEY_PREFIX = "prefix"
        const val KEY_DATE_STYLE = "date_style"
        const val DEFAULT_PREFIX = "Scan"
    }
}
