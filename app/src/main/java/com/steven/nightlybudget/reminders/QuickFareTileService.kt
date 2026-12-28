package com.steven.nightlybudget.reminders

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.steven.nightlybudget.QuickEntryActivity
import com.steven.nightlybudget.R

/**
 * "Log a fare" one swipe from the shade: opens the same floating fare pad the live card's buttons
 * use, so the driver never leaves the map. The tile carries no figure of its own; the pad reads the
 * night when it opens.
 */
class QuickFareTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val open = Intent(this, QuickEntryActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(QuickEntryActivity.EXTRA_MODE, QuickEntryActivity.MODE_FARE)
        }
        collapseToApp(open)
    }

    private fun collapseToApp(open: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    8,
                    open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        } else {
            collapseToAppLegacy(open)
        }
    }

    // API 24–33 have no PendingIntent overload; API 34+ is handled above.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun collapseToAppLegacy(open: Intent) = startActivityAndCollapse(open)

    private fun render() {
        val tile = qsTile ?: return
        tile.label = getString(R.string.shortcut_fare_short)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        }
        tile.state = Tile.STATE_ACTIVE
        tile.updateTile()
    }
}
