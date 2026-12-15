package com.steven.nightlybudget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.steven.nightlybudget.MainActivity
import com.steven.nightlybudget.R
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.data.WidgetLog
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.TargetResult
import java.time.LocalDate
import kotlin.math.roundToInt

// The hero's own marigold and its pale end, so the widget's dial, track and labels are the colours
// the card in the app is drawn with rather than a near-miss amber.
private val HERO_ACCENT = android.graphics.Color.parseColor("#FFC24B")
private val HERO_ACCENT_SOFT = android.graphics.Color.parseColor("#FFE2A6")
private val HERO_ACCENT_GLOW = android.graphics.Color.parseColor("#47FFC24B")
private val RING_TRACK = android.graphics.Color.parseColor("#42F7F4EC")

/** The same RemoteViews sent to the launcher, also inflated by our host-rendering tests. */
internal fun widgetViews(
    context: Context,
    target: TargetResult,
    widthDp: Int = 280,
    heightDp: Int = 180,
    timerRunning: Boolean = false,
): RemoteViews {
    val total = target.totalCents
    val covered = target.coveredCents.coerceIn(0L, total.coerceAtLeast(0L))
    val progress = if (total > 0L) covered.toFloat() / total else 0f
    val next = target.nextShift
    val night = when {
        next == null -> "No night planned"
        next.date == target.today -> "Tonight"
        else -> "${Dates.relative(next.date, target.today)} · ${Dates.short(next.date)}"
    }
    // The widget leads with what is left, exactly like the shade, the hero and the tile. It used to
    // print the gross target above a caption about what was still to earn, so two surfaces could
    // disagree about the same night; the target is now the supporting line instead.
    val remaining = (total - covered).coerceAtLeast(0L)
    // The hero's own three sentences, so the card and the widget cannot describe the same night in
    // two different ways.
    val caption = when {
        total <= 0L -> "nothing due on this night"
        remaining <= 0L -> "covered by the money you already have"
        else -> "still to earn · ${Money.format(total)} target"
    }
    // Every size on the card is worked out from the size the launcher reports, so a placement dragged
    // taller grows the figure, the type, the dial and the track to fill the new height instead of
    // leaving it in one empty band above the buttons. The height sets the size and the width caps it:
    // the figure sits beside the dial and the strip is split in half, so only the card's width can
    // say how far the type may grow before it clips. The caps are what the card's longest lines need
    // at 250dp wide, and the floors are the 4x2 card's own sizes. At the 4x3 card (250x180dp) every
    // one of these is exactly the size the layout used to hard-code: 26sp figure, 36dp dial, 5dp track.
    val widthScale = widthDp / 250f
    val amountSp = minOf(heightDp * 0.145f, 37.5f * widthScale).coerceAtLeast(21f)
    val smallSp = minOf(heightDp * 0.061f, 14.3f * widthScale).coerceAtLeast(11f)
    val captionSp = minOf(heightDp * 0.061f, 12.6f * widthScale).coerceAtLeast(11f)
    val statSp = minOf(heightDp * 0.072f, 16.2f * widthScale).coerceAtLeast(13f)
    val statLabelSp = minOf(heightDp * 0.05f, 11.2f * widthScale).coerceAtLeast(9f)
    val ringDp = minOf(heightDp * 0.2f, 48f * widthScale).coerceAtLeast(36f)
    val trackDp = minOf(heightDp * 0.028f, 10f * widthScale).coerceAtLeast(5f)
    return RemoteViews(context.packageName, R.layout.budget_widget_native).apply {
        setTextViewText(R.id.widget_night, night)
        setTextViewText(R.id.widget_amount, Money.format(remaining))
        setTextViewText(R.id.widget_caption, caption)
        // A larger dial is drawn larger rather than upscaled: the bitmap follows the view it fills.
        setImageViewBitmap(
            R.id.widget_ring,
            coverageRing(progress, (ringDp * 3f).roundToInt().coerceAtLeast(120)),
        )
        // The hero's frosted strip, with the same two halves of the target on it.
        setTextViewText(R.id.widget_gas, Money.format(target.allowanceCents))
        setTextViewText(R.id.widget_bills, Money.format(target.dueTotalCents))
        setProgressBar(R.id.widget_track, 100, (progress * 100f).roundToInt(), false)
        // Narrow placements give the amount priority instead of clipping it behind the dial, and a
        // two-row placement drops the track and then the strip rather than squeezing them to slivers.
        setViewVisibility(R.id.widget_ring, if (widthDp < 240) View.GONE else View.VISIBLE)
        setViewVisibility(R.id.widget_track, if (heightDp >= 130) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.widget_stats, if (heightDp >= 150) View.VISIBLE else View.GONE)
        // At two rows there is only room for the night, the figure and the actions: dropping the
        // caption keeps the buttons on the card instead of half off the bottom edge.
        setViewVisibility(R.id.widget_caption, if (heightDp >= 135) View.VISIBLE else View.GONE)
        // The type is handed the sizes worked out above: everything on the card follows the height,
        // so a two-row placement shrinks the figure until the buttons fit and a tall placement grows
        // it until the card is filled.
        setTextViewTextSize(R.id.widget_night, TypedValue.COMPLEX_UNIT_SP, smallSp)
        setTextViewTextSize(R.id.widget_amount, TypedValue.COMPLEX_UNIT_SP, amountSp)
        setTextViewTextSize(R.id.widget_caption, TypedValue.COMPLEX_UNIT_SP, captionSp)
        setTextViewTextSize(R.id.widget_gas_label, TypedValue.COMPLEX_UNIT_SP, statLabelSp)
        setTextViewTextSize(R.id.widget_bills_label, TypedValue.COMPLEX_UNIT_SP, statLabelSp)
        setTextViewTextSize(R.id.widget_gas, TypedValue.COMPLEX_UNIT_SP, statSp)
        setTextViewTextSize(R.id.widget_bills, TypedValue.COMPLEX_UNIT_SP, statSp)
        setTextViewTextSize(R.id.widget_log, TypedValue.COMPLEX_UNIT_SP, smallSp)
        setTextViewTextSize(R.id.widget_fare, TypedValue.COMPLEX_UNIT_SP, smallSp)
        setTextViewTextSize(R.id.widget_timer, TypedValue.COMPLEX_UNIT_SP, smallSp)
        // The dial and the track are the two things the layout fixes in dp, so their size travels with
        // the card. Android 11 and older have no call for this; there the type still follows the
        // height and the dial and track keep the card's base sizes.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setViewLayoutWidth(R.id.widget_ring, ringDp, TypedValue.COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.widget_ring, ringDp, TypedValue.COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.widget_track, trackDp, TypedValue.COMPLEX_UNIT_DIP)
        }
        setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ))
        // A one-tap way into the night's log without hunting for the app in the drawer.
        setOnClickPendingIntent(R.id.widget_log, PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_LOG_SHIFT, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ))
        // The two actions a driver reaches for at a red light: a fare, and the shift clock. The fare
        // opens the mounted pad (an amount still has to be typed); the clock toggles from here, so
        // starting a night never needs the app to be opened at all.
        setOnClickPendingIntent(R.id.widget_fare, PendingIntent.getActivity(
            context, 3, Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_QUICK_FARE, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ))
        setOnClickPendingIntent(R.id.widget_timer, PendingIntent.getBroadcast(
            context, 4, Intent(context, WidgetActionReceiver::class.java).apply {
                action = WidgetActionReceiver.ACTION_TOGGLE_TIMER
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ))
        // Three labels in one row: the full words on a wide placement, the short ones where the
        // ring takes the space. A clipped action is worse than an abbreviated one.
        val compact = widthDp < 260
        setTextViewText(
            R.id.widget_log,
            context.getString(
                if (compact) R.string.widget_log_shift_short else R.string.widget_log_shift,
            ),
        )
        setTextViewText(
            R.id.widget_timer,
            context.getString(
                if (timerRunning) R.string.widget_timer_stop else R.string.widget_timer_start,
            ),
        )
    }
}

internal fun coverageRing(progress: Float, sizePx: Int = 168): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val stroke = sizePx * 0.11f
    val inset = stroke / 2f
    val oval = RectF(inset, inset, sizePx - inset, sizePx - inset)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    paint.color = RING_TRACK
    canvas.drawArc(oval, 0f, 360f, false, paint)
    val share = progress.coerceIn(0f, 1f)
    val sweep = 360f * share
    if (sweep > 1f) {
        // The same three passes the hero's dial makes: a soft glow under the arc, the arc in a
        // marigold sweep gradient, and the head left rounded. A single flat colour here was the one
        // place the widget did not match the card it mirrors.
        paint.color = HERO_ACCENT_GLOW
        paint.strokeWidth = stroke * 2.4f
        canvas.drawArc(oval, -90f, sweep, false, paint)
        paint.strokeWidth = stroke
        // The gradient is drawn as short arcs rather than with a shader: a widget's picture is a
        // bitmap handed to another app's process, and at 38dp the steps are invisible while the
        // colours stay exactly the hero's two ambers.
        val steps = 36
        paint.strokeCap = Paint.Cap.BUTT
        for (step in 0 until steps) {
            val from = -90f + sweep * step / steps
            // One degree of overlap, so consecutive arcs cannot leave a hairline between them.
            val to = -90f + sweep * (step + 1) / steps + if (step == steps - 1) 0f else 1.2f
            val middle = (step + 0.5f) / steps
            val mix = if (middle <= 0.5f) middle * 2f else (1f - middle) * 2f
            paint.color = blend(HERO_ACCENT_SOFT, HERO_ACCENT, mix)
            canvas.drawArc(oval, from, to - from, false, paint)
        }
        paint.strokeCap = Paint.Cap.ROUND
    }
    return bitmap
}

/** Blends two ARGB colours; [mix] 0 is [from], 1 is [to]. */
private fun blend(from: Int, to: Int, mix: Float): Int {
    val t = mix.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val a = (from shr shift) and 0xFF
        val b = (to shr shift) and 0xFF
        return (a + (b - a) * t).roundToInt().coerceIn(0, 255)
    }
    return android.graphics.Color.argb(channel(24), channel(16), channel(8), channel(0))
}

/** Updates placed widgets whenever the saved budget changes or the app opens. */
object WidgetUpdater {
    fun request(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        BudgetWidgetReceiver.update(context, manager,
            manager.getAppWidgetIds(ComponentName(context, BudgetWidgetReceiver::class.java)))
    }
}

class BudgetWidgetReceiver : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        WidgetLog.received(context, intent.action ?: "no action")
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager,
        appWidgetId: Int, newOptions: Bundle) {
        // Complete the update inside the broadcast lifetime; no deferred task can be lost if
        // Android stops the receiver process after a resize.
        update(context, manager, intArrayOf(appWidgetId))
    }

    companion object {
        fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            try {
                // The widget follows the same cut-off the screen does, so it cannot call a new night
                // tonight while the app still shows the one that is running.
                val state = BudgetStore.load(context)
                val nowMillis = System.currentTimeMillis()
                val actualNow = java.time.Instant.ofEpochMilli(nowMillis)
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                val target = TargetEngine.compute(
                    state,
                    Dates.nightDateAt(state.settings.cutoffMinuteOfDay, nowMillis),
                    actualNow.toLocalTime(),
                    actualNow,
                )
                ids.forEach { id ->
                    val options = manager.getAppWidgetOptions(id)
                    val width = options
                        .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280).let { if (it > 0) it else 280 }
                    val height = options
                        .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180).let { if (it > 0) it else 180 }
                    WidgetLog.attempted(context, ring = width >= 240)
                    manager.updateAppWidget(
                        id,
                        widgetViews(
                            context,
                            target,
                            width,
                            height,
                            timerRunning = state.activeShiftStartedAt != null,
                        ),
                    )
                }
                WidgetLog.contentSet(context)
            } catch (error: Exception) {
                WidgetLog.failed(context, error)
                Log.e("BudgetWidget", "Native widget update failed", error)
            }
        }
    }
}
