package com.steven.nightlybudget.widget

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.steven.nightlybudget.MainActivity
import com.steven.nightlybudget.R
import com.steven.nightlybudget.domain.AppState

/**
 * Long-press shortcuts on the app icon for the gig apps the driver added. One press opens the
 * mounted fare pad already set to that app, the same way the built-in quick-fare shortcut opens
 * the pad. The shortcuts follow the added gig apps: renaming one renames its shortcut, and
 * removing the last one clears the list.
 */
object QuickShortcuts {
    private const val PREFIX = "custom_gig_"

    fun sync(context: Context, state: AppState) {
        val apps = state.settings.customAccounts.filter { it.gig }
        // Leave room for the static shortcuts so the launcher never drops one of them.
        val room = (ShortcutManagerCompat.getMaxShortcutCountPerActivity(context) - 1).coerceAtLeast(0)
        val shortcuts = apps.take(room).map { account ->
            val open = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_QUICK_FARE
                putExtra(MainActivity.EXTRA_FARE_PLATFORM, account.name)
            }
            ShortcutInfoCompat.Builder(context, PREFIX + account.id)
                .setShortLabel(
                    context.getString(R.string.ui_quickshortcuts_short_label, account.label).take(25),
                )
                .setLongLabel(
                    context.getString(R.string.ui_quickshortcuts_long_label, account.label).take(40),
                )
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_launcher_foreground))
                .setIntent(open)
                .build()
        }
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }
}
