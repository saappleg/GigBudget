package com.steven.nightlybudget.reminders

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.steven.nightlybudget.MainActivity
import com.steven.nightlybudget.R
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.Tonight

/**
 * Tonight's figure one swipe from the shade, without opening the app. The tile is read-only on
 * purpose: the two things a driver does in the app are already notification actions, and a tile that
 * asked for a number would need a full-screen intent to collect it.
 */
class TonightTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val open = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        collapseToApp(open)
    }

    private fun collapseToApp(open: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    7,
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
        val state = runCatching { BudgetStore.load(this) }.getOrNull()
        tile.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        }
        if (state == null || !state.settings.onboarded) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = getString(R.string.ui_tonighttileservice_not_set_up)
            }
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
            return
        }
        if (state.settings.securityLockEnabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = getString(R.string.gigbudget_unlock_to_view)
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
            return
        }
        val nowMillis = System.currentTimeMillis()
        val actualNow = java.time.Instant.ofEpochMilli(nowMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        val night = Tonight.of(
            state,
            Dates.nightDateAt(state.settings, nowMillis),
            onBreak = state.activeBreakStartedAt != null,
            now = nowMillis,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // The tile says the same thing as the shade, and adds the clock while a shift runs.
            val running = state.activeShiftStartedAt != null
            val clock = ShiftClock.short(ShiftClock.workingMinutes(state, System.currentTimeMillis()))
            tile.subtitle = if (running) "${night.tileLabel} · $clock" else night.tileLabel
        }
        tile.state = if (night.covered || state.activeShiftStartedAt != null) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }

    companion object {
        /**
         * Offers the tile once, from Settings. Nobody adds a tile they have never been told about,
         * and Android asks the driver to confirm anyway (API 33+).
         */
        fun requestAdd(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            runCatching {
                val manager = context.getSystemService(StatusBarManager::class.java) ?: return
                manager.requestAddTileService(
                    ComponentName(context, TonightTileService::class.java),
                    context.getString(R.string.app_name),
                    Icon.createWithResource(context, R.drawable.ic_notification),
                    context.mainExecutor,
                    // The system shows the confirmation itself; the result code needs no handling.
                    java.util.function.Consumer<Int> { },
                )
            }
        }

        /** Asks the system to call [onStartListening] again after the budget changes. */
        fun refresh(context: Context) {
            runCatching {
                requestListeningState(
                    context,
                    ComponentName(context, TonightTileService::class.java),
                )
            }
        }
    }
}
