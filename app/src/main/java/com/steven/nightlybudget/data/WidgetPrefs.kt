package com.steven.nightlybudget.data

import android.content.Context

/**
 * A switch the driver can flip from the app to draw the widget without its bitmap ring. It exists
 * because a launcher that refuses the full widget gives no reason, and this is the fastest way to
 * find out whether the ring is the part being refused — without waiting for another build.
 */
object WidgetPrefs {
    private const val PREFS = "nightly_budget_widget"
    private const val SAFE = "safe_mode"

    fun safeMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(SAFE, false)

    fun setSafeMode(context: Context, safe: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(SAFE, safe)
            .apply()
    }
}
