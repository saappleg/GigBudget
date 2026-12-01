package com.steven.nightlybudget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.data.WidgetLog

/**
 * The widget's shift clock. Starting or stopping a night is a single decision, so it happens here
 * without opening the app: the repository writes the document, and every other surface — the shade,
 * the tile, the widget itself — is refreshed by the same write.
 *
 * It is not exported: only the widget's own PendingIntent can send this, and the action is checked
 * again on arrival so a stray broadcast cannot touch the budget.
 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TOGGLE_TIMER) return
        WidgetLog.received(context, "timer toggle")
        try {
            val repository = BudgetRepository.get(context)
            if (repository.state.value.activeShiftStartedAt != null) {
                repository.stopShift()
            } else {
                repository.startShift()
            }
        } catch (error: Exception) {
            WidgetLog.failed(context, error)
        }
        WidgetUpdater.request(context)
    }

    companion object {
        const val ACTION_TOGGLE_TIMER = "com.steven.nightlybudget.widget.TOGGLE_TIMER"
    }
}
