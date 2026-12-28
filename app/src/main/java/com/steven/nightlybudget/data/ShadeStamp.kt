package com.steven.nightlybudget.data

import android.content.Context
import com.steven.nightlybudget.domain.DomainText
import java.time.Instant
import java.time.ZoneId

/**
 * When the ongoing notification last computed its figures.
 *
 * Every alarm this app schedules is inexact — Android is allowed to delay it — so the shade can be
 * showing a number from hours ago. A figure that is stale but says so is a different thing from one
 * that is simply wrong, and until now there was no way to tell them apart from a screenshot.
 */
object ShadeStamp {
    private const val PREFS = "nightly_budget_shade"
    private const val POSTED_AT = "posted_at"

    fun mark(context: Context, millis: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(POSTED_AT, millis)
            .apply()
    }

    fun postedAt(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(POSTED_AT, 0L)

    /** "9:12 PM" for the moment the shade was computed. */
    fun format(millis: Long): String {
        val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime()
        return time.format(DomainText.formatter("h:mm a"))
    }

    /** "as of 9:12 PM", or null before the shade has ever been posted. */
    fun label(context: Context): String? {
        val millis = postedAt(context)
        if (millis <= 0L) return null
        return DomainText.t("as of ${format(millis)}", "a las ${format(millis)}")
    }

    /** Whole hours since the shade was last posted, or null when it never was. */
    fun hoursAgo(context: Context): Long? {
        val millis = postedAt(context)
        if (millis <= 0L) return null
        return (System.currentTimeMillis() - millis).coerceAtLeast(0L) / 3_600_000L
    }
}
