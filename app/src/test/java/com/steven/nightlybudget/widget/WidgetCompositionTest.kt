package com.steven.nightlybudget.widget

import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.steven.nightlybudget.R
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.TargetResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * A home-screen widget is only ever inflated by the launcher, so a layout the widget host refuses —
 * an unsupported view class, an attribute it cannot apply — shows up on the phone as "Problem
 * loading widget" with no stack trace. `RemoteViews.apply` runs the same validation the launcher
 * runs, so any such regression fails the build here instead.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetCompositionTest {

    private fun render(widthDp: Int): Pair<View, TargetResult> {
        val context = RuntimeEnvironment.getApplication()
        val today = LocalDate.now()
        val state = BudgetStore.load(context).copy(
            items = listOf(
                BudgetItem(
                    id = "due",
                    name = "Phone",
                    amountCents = 8_400L,
                    dueDate = today.plusDays(2).toString(),
                ),
            ),
        )
        val target = TargetEngine.compute(state, today)
        val root = widgetViews(context, target, widthDp).apply(context, FrameLayout(context))
        return root to target
    }

    @Test
    fun theWidgetAdvancesWithTonightAfterCoverage() {
        val date = LocalDate.of(2026, 3, 2)
        val now = date.atTime(18, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val state = com.steven.nightlybudget.domain.AppState(
            balances = mapOf(com.steven.nightlybudget.domain.Account.UBER to 15_000L),
            settings = com.steven.nightlybudget.domain.Settings(
                drivingDays = setOf(java.time.DayOfWeek.MONDAY),
                gasAllowanceCents = 10_000L,
                foodAllowanceCents = 0L,
            ),
        )
        val target = widgetDisplayTarget(state, now)
        val number = com.steven.nightlybudget.domain.Tonight.display(state, date, now = now)
        assertEquals(date.plusDays(7), target.nextShift?.date)
        assertEquals(number.targetDate, target.nextShift?.date)
        assertEquals(10_000L, target.totalCents)
        assertEquals(5_000L, target.coveredCents)
        val context = RuntimeEnvironment.getApplication()
        val root = widgetViews(context, target).apply(context, FrameLayout(context))
        assertEquals("$50.00", root.findViewById<TextView>(R.id.widget_amount).text.toString())
    }

    @Test
    fun theWidgetInflatesTheSameWayTheLauncherDoes() {
        val (root, target) = render(widthDp = 280)
        val amount = root.findViewById<TextView>(R.id.widget_amount)
        val night = root.findViewById<TextView>(R.id.widget_night)
        // The widget leads with what is left, the same figure the shade, hero and tile print.
        val remaining = (target.totalCents - target.coveredCents).coerceAtLeast(0L)
        assertEquals(Money.format(remaining), amount.text.toString())
        // The night label follows the clock: "Tonight" in the evening, "Tomorrow night" after the
        // 4am cutoff, so the test derives it instead of pinning one time of day.
        val expectedNight = target.nextShift?.let { shift ->
            if (shift.date == target.today) "Tonight"
            else "${Dates.relative(shift.date, target.today)} · ${Dates.short(shift.date)}"
        } ?: "No night planned"
        assertEquals(expectedNight, night.text.toString())
    }

    @Test
    fun everyViewTheWidgetUsesIsAllowedInARemoteViewsLayout() {
        // A deeper tree than needed on purpose: the whole layout has to inflate, not just the root.
        val (root, _) = render(widthDp = 280)
        // Night, amount, caption, the two labels and two figures on the frosted strip, then the three
        // actions: log, fare and the shift clock. The swatches and the divider are TextViews too —
        // a bare android.view.View is refused by the launcher — so only the ones with words count.
        assertEquals(10, countLabelledTextViews(root))
    }

    @Test
    fun aShortPlacementDropsTheTrackAndTheStripInsteadOfSqueezingThem() {
        val context = RuntimeEnvironment.getApplication()
        val target = TargetEngine.compute(BudgetStore.load(context), LocalDate.now())
        val tall = widgetViews(context, target, 280, 180)
            .apply(context, FrameLayout(context))
        assertEquals(View.VISIBLE, tall.findViewById<View>(R.id.widget_track).visibility)
        assertEquals(View.VISIBLE, tall.findViewById<View>(R.id.widget_stats).visibility)

        val short = widgetViews(context, target, 280, 110)
            .apply(context, FrameLayout(context))
        assertEquals(View.GONE, short.findViewById<View>(R.id.widget_track).visibility)
        assertEquals(View.GONE, short.findViewById<View>(R.id.widget_stats).visibility)
    }

    @Test
    fun theStripCarriesTheSameTwoHalvesOfTheTargetAsTheHero() {
        val (root, target) = render(widthDp = 280)
        assertEquals(Money.format(target.allowanceCents),
            root.findViewById<TextView>(R.id.widget_gas).text.toString())
        assertEquals(Money.format(target.dueTotalCents),
            root.findViewById<TextView>(R.id.widget_bills).text.toString())
        // The track is now a source-colored bitmap drawn at the same coverage share as the dial.
        val track = root.findViewById<ImageView>(R.id.widget_track)
        assertTrue(track.drawable != null)
        assertTrue(track.drawable.intrinsicWidth > 0)
    }

    @Test
    fun theTimerActionNamesWhatItWillDo() {
        val context = RuntimeEnvironment.getApplication()
        val target = TargetEngine.compute(BudgetStore.load(context), LocalDate.now())
        val running = widgetViews(context, target, 280, timerRunning = true)
            .apply(context, FrameLayout(context))
        assertEquals("Stop", running.findViewById<TextView>(R.id.widget_timer).text.toString())
        val stopped = widgetViews(context, target, 280, timerRunning = false)
            .apply(context, FrameLayout(context))
        assertEquals("Timer", stopped.findViewById<TextView>(R.id.widget_timer).text.toString())
    }

    @Test
    fun aNarrowPlacementDropsTheRingInsteadOfClippingTheAmount() {
        val (narrow, _) = render(widthDp = 200)
        val (wide, _) = render(widthDp = 280)
        assertEquals(View.GONE, narrow.findViewById<ImageView>(R.id.widget_ring).visibility)
        assertEquals(View.VISIBLE, wide.findViewById<ImageView>(R.id.widget_ring).visibility)
    }

    @Test
    fun aTwoCellPlacementKeepsAmountAndTwoActionsVisible() {
        val context = RuntimeEnvironment.getApplication()
        val target = TargetEngine.compute(BudgetStore.load(context), LocalDate.now())
        val root = widgetViews(context, target, 140, 120).apply(context, FrameLayout(context))
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_log).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_ring).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_stats).visibility)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_fare).visibility)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_timer).visibility)
        val density = context.resources.displayMetrics.density
        root.measure(
            View.MeasureSpec.makeMeasureSpec((140 * density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((120 * density).toInt(), View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val actions = root.findViewById<View>(R.id.widget_actions)
        assertTrue(actions.bottom <= root.height - root.paddingBottom)
        assertTrue(root.findViewById<TextView>(R.id.widget_amount).text.isNotEmpty())
    }

    @Test
    fun rotationUsesPairedDimensionsRatherThanBothMinimums() {
        val options = android.os.Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 140)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 340)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 220)
        }
        assertEquals(listOf(android.util.SizeF(140f, 220f), android.util.SizeF(340f, 120f)), widgetSizes(options))
    }

    @Test
    fun modernHostProvidesExactResizeVariants() {
        val sizes = arrayListOf(android.util.SizeF(140f, 120f), android.util.SizeF(300f, 180f))
        val options = android.os.Bundle().apply {
            putParcelableArrayList(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes)
        }
        assertEquals(sizes, widgetSizes(options))
    }

    private fun countLabelledTextViews(view: View): Int {
        var count = if (view is TextView && view.text.isNotEmpty()) 1 else 0
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) {
                count += countLabelledTextViews(view.getChildAt(index))
            }
        }
        return count
    }
}
