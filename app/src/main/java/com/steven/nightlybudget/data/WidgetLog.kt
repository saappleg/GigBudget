package com.steven.nightlybudget.data

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * A short trail of what the home-screen widget did, kept where the app can show it. A widget that
 * fails is invisible — the launcher only says "an error occurred" — so this is the only way to tell
 * apart a receiver the system never called, a composition that threw, and RemoteViews the launcher
 * refused. Newest line last, and only the last few are kept.
 */
object WidgetLog {
    private const val FILE = "widget_log.txt"
    private const val KEEP_LINES = 40
    private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val REPEAT = Regex("""\(×(\d+)\)$""")

    fun received(context: Context, action: String) = append(context, "broadcast $action")

    fun attempted(context: Context, ring: Boolean) =
        append(context, if (ring) "asked to draw (ring)" else "asked to draw (no ring)")

    /** Android accepted the update call with the RemoteViews for the widget. */
    fun contentSet(context: Context) = append(context, "RemoteViews sent")

    /** A session ending is normal — Glance cancels the scope it composed in. */
    fun sessionEnded(context: Context) = append(context, "session ended")

    fun failed(context: Context, error: Throwable) = append(
        context,
        "failed: ${error.javaClass.simpleName}: ${error.message ?: "no message"}",
    )

    /** The tail of the log, or null when the widget has never been touched on this phone. */
    fun last(context: Context): String? = runCatching {
        File(context.filesDir, FILE).readText().trim().ifBlank { null }
    }.getOrNull()

    /** Everything kept, for copying off the phone: the same lines the card shows, nothing trimmed. */
    fun full(context: Context): String? = last(context)

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE).delete() }
    }

    private fun append(context: Context, line: String) {
        runCatching {
            val file = File(context.filesDir, FILE)
            val kept = if (file.exists()) {
                file.readLines().filter(String::isNotBlank).toMutableList()
            } else {
                mutableListOf()
            }
            // A placement produces a burst of options broadcasts; counting them keeps forty lines
            // of room for the events that actually say something.
            val previous = kept.lastOrNull()?.substringAfter(" · ")
            val base = previous?.substringBefore(" (×")
            if (base == line) {
                val seen = REPEAT.find(previous)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                kept[kept.lastIndex] = "${LocalDateTime.now().format(FORMAT)} · $line (×${seen + 1})"
            } else {
                kept.add("${LocalDateTime.now().format(FORMAT)} · $line")
            }
            file.writeText(kept.takeLast(KEEP_LINES).joinToString("\n") + "\n")
        }
    }
}
