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
import android.util.SizeF
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.steven.nightlybudget.MainActivity
import com.steven.nightlybudget.R
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.data.WidgetLog
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.EarningsSource
import com.steven.nightlybudget.domain.EarningsSources
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.TargetResult
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.ui.theme.PlatformColors
import java.time.LocalDate
import kotlin.math.roundToInt

// The hero's neon lime and pale end keep the widget's dial and progress in the app's palette.
private val HERO_ACCENT = android.graphics.Color.parseColor("#A1F373")
private val HERO_ACCENT_SOFT = android.graphics.Color.parseColor("#DDFBC8")
private val HERO_ACCENT_GLOW = android.graphics.Color.parseColor("#47A1F373")
private val RING_TRACK = android.graphics.Color.parseColor("#42F0F2F4")

/** Widget uses the same dated funding display as Tonight, including a covered-night handoff. */
internal fun widgetDisplayTarget(state: AppState, nowMillis: Long): TargetResult {
    val date = Dates.nightDateAt(state.settings, nowMillis)
    val actualNow = java.time.Instant.ofEpochMilli(nowMillis)
        .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
    val current = TargetEngine.compute(state, date, actualNow.toLocalTime(), actualNow, nowMillis)
    val display = Tonight.display(state, date, now = nowMillis, calculatedTarget = current)
    return current.copy(
        nextShift = display.plan,
        dueTotalCents = display.plan?.dueCents ?: 0L,
        allowanceCents = display.plan?.allowanceCents ?: 0L,
        totalCents = display.targetCents,
        coveredCents = display.coveredCents,
    )
}

/** The same RemoteViews sent to the launcher, also inflated by our host-rendering tests. */
internal fun widgetViews(
    context: Context,
    target: TargetResult,
    widthDp: Int = 280,
    heightDp: Int = 180,
    timerRunning: Boolean = false,
    earningsSources: List<EarningsSource> = emptyList(),
): RemoteViews {
    val total = target.totalCents
    val covered = target.coveredCents.coerceIn(0L, total.coerceAtLeast(0L))
    val progress = if (total > 0L) covered.toFloat() / total else 0f
    val next = target.nextShift
    val night = when {
        next == null -> context.getString(R.string.ui_budgetapp_no_night_planned)
        next.date == target.today -> context.getString(R.string.widget_preview_night)
        else -> {
            val relative = if (next.date == target.today.plusDays(1)) {
                context.getString(R.string.ui_budgetwidget_tomorrow_night)
            } else {
                Dates.relative(next.date, target.today)
            }
            context.getString(
                R.string.ui_budgetwidget_night_with_date,
                relative,
                Dates.short(next.date),
            )
        }
    }
    // The widget leads with what is left, exactly like the shade, the hero and the tile. It used to
    // print the gross target above a caption about what was still to earn, so two surfaces could
    // disagree about the same night; the target is now the supporting line instead.
    val remaining = (total - covered).coerceAtLeast(0L)
    // The hero's own three sentences, so the card and the widget cannot describe the same night in
    // two different ways.
    val caption = when {
        total <= 0L -> context.getString(R.string.ui_budgetwidget_nothing_due)
        remaining <= 0L -> context.getString(R.string.ui_budgetwidget_covered_by_available)
        else -> context.getString(
            R.string.ui_budgetwidget_still_to_earn_target,
            Money.format(total),
        )
    }
    // Measure against the launcher's actual available bounds, not a fixed grid assumption.
    val compact = widthDp < 200 || heightDp < 145
    val hasRing = widthDp >= 240 && heightDp >= 145
    val hasStats = widthDp >= 250 && heightDp >= 175
    val hasTrack = heightDp >= 145
    val hasCaption = heightDp >= 150 && widthDp >= 200
    val widthScale = widthDp / 250f
    val digits = Money.format(remaining).length.coerceAtLeast(5)
    val reservedForRing = if (hasRing) 66f else 0f
    val usableWidth = (widthDp - (if (compact) 16 else 30) - reservedForRing).coerceAtLeast(60f)
    val amountSp = minOf(heightDp * 0.145f, 37.5f * widthScale, usableWidth / (digits * 0.61f))
        .coerceAtLeast(12f)
    val smallSp = minOf(heightDp * 0.061f, 14.3f * widthScale).coerceIn(10f, 15f)
    val captionSp = minOf(heightDp * 0.061f, 12.6f * widthScale).coerceIn(10f, 14f)
    val statSp = minOf(heightDp * 0.072f, 16.2f * widthScale).coerceIn(12f, 19f)
    val statLabelSp = minOf(heightDp * 0.05f, 11.2f * widthScale).coerceIn(9f, 12f)
    val ringDp = minOf(heightDp * 0.2f, 48f * widthScale).coerceIn(32f, 58f)
    val trackDp = minOf(heightDp * 0.028f, 10f * widthScale).coerceIn(5f, 10f)
    return RemoteViews(context.packageName, R.layout.budget_widget_native).apply {
        setTextViewText(R.id.widget_night, night)
        setTextViewText(R.id.widget_amount, Money.format(remaining))
        setTextViewText(R.id.widget_caption, caption)
        // A larger dial is drawn larger rather than upscaled: the bitmap follows the view it fills.
        setImageViewBitmap(
            R.id.widget_ring,
            coverageRing(
                progress,
                (ringDp * 3f).roundToInt().coerceAtLeast(120),
                earningsSources,
            ),
        )
        // The hero's frosted strip, with the same two halves of the target on it.
        setTextViewText(R.id.widget_gas, Money.format(target.allowanceCents))
        setTextViewText(R.id.widget_bills, Money.format(target.dueTotalCents))
        val density = context.resources.displayMetrics.density
        setImageViewBitmap(
            R.id.widget_track,
            coverageBar(
                progress,
                (widthDp * density).roundToInt().coerceAtLeast(120),
                (trackDp * density).roundToInt().coerceAtLeast(6),
                earningsSources,
            ),
        )
        val horizontalPadding = ((if (compact) 8 else 15) * density).roundToInt()
        val verticalPadding = ((if (compact) 7 else 13) * density).roundToInt()
        setViewPadding(R.id.widget_root, horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
        setViewVisibility(R.id.widget_ring, if (hasRing) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.widget_track, if (hasTrack) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.widget_stats, if (hasStats) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.widget_caption, if (hasCaption) View.VISIBLE else View.GONE)
        // A 2-cell width cannot fit three readable actions. Keep Fare and Timer and let the
        // panel itself open the full app; restore Log automatically when resized wider.
        setViewVisibility(R.id.widget_log, if (widthDp >= 200) View.VISIBLE else View.GONE)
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
        val shortActionLabel = widthDp < 260
        setTextViewText(
            R.id.widget_log,
            context.getString(
                if (shortActionLabel) R.string.widget_log_shift_short else R.string.widget_log_shift,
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

internal fun coverageRing(
    progress: Float,
    sizePx: Int = 168,
    earningsSources: List<EarningsSource> = emptyList(),
): Bitmap {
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
        val sources = earningsSources.filter { it.cents > 0L }
        if (sources.isEmpty()) {
            // Older/manual data keeps the familiar accent gradient when it has no source detail.
            paint.color = HERO_ACCENT_GLOW
            paint.strokeWidth = stroke * 2.4f
            canvas.drawArc(oval, -90f, sweep, false, paint)
            paint.strokeWidth = stroke
            val steps = 36
            paint.strokeCap = Paint.Cap.BUTT
            for (step in 0 until steps) {
                val from = -90f + sweep * step / steps
                val to = -90f + sweep * (step + 1) / steps + if (step == steps - 1) 0f else 1.2f
                val middle = (step + 0.5f) / steps
                val mix = if (middle <= 0.5f) middle * 2f else (1f - middle) * 2f
                paint.color = blend(HERO_ACCENT_SOFT, HERO_ACCENT, mix)
                canvas.drawArc(oval, from, to - from, false, paint)
            }
            paint.strokeCap = Paint.Cap.ROUND
        } else {
            val total = sources.sumOf { it.cents }
            var start = -90f
            sources.forEachIndexed { index, source ->
                val segmentSweep = if (index == sources.lastIndex) {
                    (-90f + sweep - start).coerceAtLeast(0f)
                } else {
                    sweep * (source.cents.toDouble() / total.toDouble()).toFloat()
                }
                if (segmentSweep > 0f) {
                    val color = sourceColor(source)
                    val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = stroke * 2.2f
                        strokeCap = Paint.Cap.ROUND
                        this.color = withAlpha(color, 56)
                    }
                    canvas.drawArc(oval, start, segmentSweep, false, glow)
                    paint.strokeWidth = stroke
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.color = color
                    canvas.drawArc(
                        oval,
                        start,
                        segmentSweep + if (index < sources.lastIndex) 0.8f else 0f,
                        false,
                        paint,
                    )
                }
                start += segmentSweep
            }
        }
    }
    return bitmap
}

/** A small horizontal twin of the ring, made as a bitmap so every earning source gets its own color. */
internal fun coverageBar(
    progress: Float,
    widthPx: Int,
    heightPx: Int,
    earningsSources: List<EarningsSource> = emptyList(),
): Bitmap {
    val width = widthPx.coerceAtLeast(1)
    val height = heightPx.coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val radius = height / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = RING_TRACK
    canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, paint)

    val fillWidth = width * progress.coerceIn(0f, 1f)
    if (fillWidth <= 0f) return bitmap
    val sources = earningsSources.filter { it.cents > 0L }
    val total = sources.sumOf { it.cents }
    if (total > 0L) {
        var left = 0f
        var firstColor: Int? = null
        var lastColor: Int? = null
        sources.forEachIndexed { index, source ->
            val segmentWidth = if (index == sources.lastIndex) {
                (fillWidth - left).coerceAtLeast(0f)
            } else {
                fillWidth * (source.cents.toDouble() / total.toDouble()).toFloat()
            }
            if (segmentWidth > 0f) {
                val color = sourceColor(source)
                firstColor = firstColor ?: color
                lastColor = color
                paint.color = color
                canvas.drawRect(left, 0f, left + segmentWidth, height.toFloat(), paint)
            }
            left += segmentWidth
        }
        if (fillWidth >= height) {
            firstColor?.let { canvas.drawCircle(radius, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it }) }
            lastColor?.let { canvas.drawCircle(fillWidth - radius, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it }) }
        } else {
            paint.color = firstColor ?: HERO_ACCENT
            canvas.drawRoundRect(RectF(0f, 0f, fillWidth, height.toFloat()), radius, radius, paint)
        }
    } else {
        val steps = 36
        for (step in 0 until steps) {
            val from = fillWidth * step / steps
            val to = fillWidth * (step + 1) / steps
            val mix = (step + 0.5f) / steps
            paint.color = blend(HERO_ACCENT_SOFT, HERO_ACCENT, mix)
            canvas.drawRect(from, 0f, to + if (step == steps - 1) 0f else 0.6f, height.toFloat(), paint)
        }
        if (fillWidth >= height) {
            canvas.drawCircle(radius, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HERO_ACCENT_SOFT })
            canvas.drawCircle(fillWidth - radius, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HERO_ACCENT })
        } else {
            paint.color = HERO_ACCENT
            canvas.drawRoundRect(RectF(0f, 0f, fillWidth, height.toFloat()), radius, radius, paint)
        }
    }
    return bitmap
}

private fun sourceColor(source: EarningsSource): Int = when (source.account) {
    Account.UBER -> PlatformColors.UBER_BLUE.toInt()
    Account.LYFT -> PlatformColors.LYFT_PINK.toInt()
    Account.DOORDASH -> 0xFFFF5A3DL.toInt()
    Account.SPARK -> 0xFF2AA9E0L.toInt()
    Account.FLEX -> 0xFFFF9900L.toInt()
    Account.CASH -> HERO_ACCENT
    Account.BANK -> 0xFF9AA3ADL.toInt()
    null -> HERO_ACCENT_SOFT
    // An added account keeps one colour for its slice across redraws.
    else -> when ((source.account.id.hashCode() and 0x7fffffff) % 4) {
        0 -> 0xFFFF5A3DL.toInt()
        1 -> 0xFF2AA9E0L.toInt()
        2 -> 0xFFFF9900L.toInt()
        else -> 0xFF9AA3ADL.toInt()
    }
}

private fun withAlpha(color: Int, alpha: Int): Int =
    android.graphics.Color.argb(
        alpha.coerceIn(0, 255),
        android.graphics.Color.red(color),
        android.graphics.Color.green(color),
        android.graphics.Color.blue(color),
    )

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

/** On Android 12+ the host supplies the real possible sizes; older hosts provide
 * orientation-dependent min/max dimensions rather than one trustworthy current size. */
internal fun widgetSizes(options: Bundle): List<SizeF> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        @Suppress("DEPRECATION")
        val reported = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            .orEmpty().filter { it.width.isFinite() && it.height.isFinite() && it.width > 0f && it.height > 0f }
            .distinct()
        if (reported.isNotEmpty()) return reported.take(12)
    }
    fun dp(key: String, fallback: Int) = options.getInt(key, fallback).takeIf { it > 0 } ?: fallback
    val minWidth = dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
    val minHeight = dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
    val maxWidth = dp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minWidth)
    val maxHeight = dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minHeight)
    return listOf(SizeF(minWidth.toFloat(), maxHeight.toFloat()), SizeF(maxWidth.toFloat(), minHeight.toFloat())).distinct()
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
                if (state.settings.securityLockEnabled) {
                    val open = PendingIntent.getActivity(
                        context, 0, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    ids.forEach { id ->
                        val views = RemoteViews(context.packageName, R.layout.budget_widget_locked)
                        views.setOnClickPendingIntent(R.id.widget_locked, open)
                        manager.updateAppWidget(id, views)
                    }
                    return
                }
                val nowMillis = System.currentTimeMillis()
                val target = widgetDisplayTarget(state, nowMillis)
                ids.forEach { id ->
                    val options = manager.getAppWidgetOptions(id)
                    val sizes = widgetSizes(options)
                    val sources = target.nextShift?.let { night ->
                        EarningsSources.forNight(state.shifts, Dates.key(night.date))
                    }.orEmpty()
                    fun render(size: SizeF) = widgetViews(
                        context,
                        target,
                        size.width.roundToInt(),
                        size.height.roundToInt(),
                        timerRunning = state.activeShiftStartedAt != null,
                        earningsSources = sources,
                    )
                    WidgetLog.attempted(context, ring = sizes.any { it.width >= 240 && it.height >= 145 })
                    val views = when {
                        sizes.size == 1 -> render(sizes.first())
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                            RemoteViews(sizes.associateWith(::render))
                        else -> RemoteViews(render(sizes.last()), render(sizes.first()))
                    }
                    manager.updateAppWidget(id, views)
                }
                WidgetLog.contentSet(context)
            } catch (error: Exception) {
                WidgetLog.failed(context, error)
                Log.e("BudgetWidget", "Native widget update failed", error)
            }
        }
    }
}
