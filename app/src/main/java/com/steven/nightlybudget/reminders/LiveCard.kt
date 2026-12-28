package com.steven.nightlybudget.reminders

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import androidx.core.app.NotificationCompat
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.EarningsSource
import com.steven.nightlybudget.domain.TonightNumber
import com.steven.nightlybudget.ui.theme.PlatformColors
import com.steven.nightlybudget.ui.theme.ShadeColors
import com.steven.nightlybudget.widget.coverageRing
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What the live update looks like, beyond its lines of type.
 *
 * Android 16's progress style is the only part of a promoted card the app gets to paint. The
 * covered fill is split by earnings recorded for the current night, not by the balances those
 * earnings later moved through. Uber and Lyft keep their own brand colors across transfers. The
 * picture beside the headline is a lit dial: a
 * glow under the arc, a sweep gradient across it and a bright head where it stops.
 *
 * Everything here is the app's own palette applied to the number the shade has always printed —
 * nothing is computed for the sake of the look.
 */
object LiveCard {
    /** The ink the hero and the widget are painted on, so the card looks like the app on any phone. */
    private const val INK = 0xFF0A0A14.toInt()

    private val ReferencePalette = ShadeColors(
        accent = 0xFFA1F373.toInt(),
        track = 0xFF343642.toInt(),
        accentSoft = 0xFFDDFBC8.toInt(),
        accentDeep = 0xFF355B26.toInt(),
    )

    /** 64dp at 3x: the size the shade asks a large icon for. */
    const val ICON_PX = 192

    /**
     * How many steps the covered part of the bar is drawn in. Six is enough for the eye to read a
     * gradient at a card's width and few enough that each step is still a real share of the night.
     */
    private const val STEPS = 6

    /**
     * The bar as the night stands: the covered part as a graded fill in the app's accent, the rest
     * in the surface tone. The lengths always add up to 100, so the bar cannot disagree with the
     * figure beside it.
     */
    fun segments(
        coveredPercent: Int,
        colours: ShadeColors,
        earningsSources: List<EarningsSource> = emptyList(),
    ): List<Pair<Int, Int>> {
        val covered = coveredPercent.coerceIn(0, 100)
        val rest = 100 - covered
        val out = mutableListOf<Pair<Int, Int>>()
        val sources = earningsSources.filter { it.cents > 0L }

        if (covered > 0) {
            val sourceTotal = sources.sumOf { it.cents }
            if (sourceTotal > 0L) {
                val widths = allocateWidths(covered, sources)
                sources.forEachIndexed { index, source ->
                    val width = widths[index]
                    if (width > 0) out += width to sourceColor(source, colours)
                }
            } else {
                // Old/manual nights without source detail retain the app's familiar accent gradient.
                val base = covered / STEPS
                var extra = covered % STEPS
                for (step in 0 until STEPS) {
                    val length = base + if (extra > 0) {
                        extra -= 1
                        1
                    } else {
                        0
                    }
                    if (length <= 0) continue
                    val mix = if (STEPS == 1) 0f else step / (STEPS - 1f)
                    out += length to blend(colours.accent, colours.accentSoft, mix)
                }
            }
        }
        if (rest > 0) out += rest to colours.track
        if (out.isEmpty()) out += 100 to colours.track
        return out
    }

    private fun allocateWidths(totalWidth: Int, sources: List<EarningsSource>): List<Int> {
        val sourceTotal = sources.sumOf { it.cents }
        if (sourceTotal <= 0L) return List(sources.size) { 0 }

        val exact = sources.map { source ->
            totalWidth.toDouble() * source.cents.toDouble() / sourceTotal.toDouble()
        }
        val widths = exact.map { it.toInt() }.toMutableList()
        var remaining = totalWidth - widths.sum()
        val order = exact.indices.sortedByDescending { index ->
            exact[index] - widths[index]
        }
        var index = 0
        while (remaining > 0 && order.isNotEmpty()) {
            widths[order[index % order.size]] += 1
            remaining -= 1
            index += 1
        }
        return widths
    }

    private fun sourceColor(source: EarningsSource, colours: ShadeColors): Int =
        when (source.account) {
            Account.UBER -> PlatformColors.UBER_BLUE.toInt()
            Account.LYFT -> PlatformColors.LYFT_PINK.toInt()
            Account.DOORDASH -> 0xFFFF5A3DL.toInt()
            Account.SPARK -> 0xFF2AA9E0L.toInt()
            Account.FLEX -> 0xFFFF9900L.toInt()
            Account.CASH -> colours.accent
            Account.BANK -> colours.accentDeep
            null -> colours.accentSoft
            // An added account keeps one colour for its slice across redraws.
            else -> when ((source.account.id.hashCode() and 0x7fffffff) % 4) {
                0 -> 0xFFFF5A3DL.toInt()
                1 -> 0xFF2AA9E0L.toInt()
                2 -> 0xFFFF9900L.toInt()
                else -> colours.accent
            }
        }

    /**
     * The bar itself: the covered share of the night, in graded steps. Styled by progress, so the
     * segments are what the card draws — without that flag the system paints the whole bar in the
     * notification colour and every colour chosen here is thrown away.
     */
    fun style(
        number: TonightNumber,
        colours: ShadeColors,
        earningsSources: List<EarningsSource> = emptyList(),
    ): NotificationCompat.ProgressStyle {
        val covered = number.coveredPercent ?: 0
        val style = NotificationCompat.ProgressStyle()
            .setStyledByProgress(true)
            .setProgress(covered)
        segments(covered, colours, earningsSources).forEach { (length, colour) ->
            style.addProgressSegment(
                NotificationCompat.ProgressStyle.Segment(length).setColor(colour),
            )
        }
        return style
    }

    /**
     * The card's picture: the app's ink instrument tile with the coverage ring on it, filled to the
     * share of the night the accounts already cover.
     *
     * A promoted live update will not carry a custom layout, so the large icon is the only image it
     * can show beside the words. It is drawn as a lit gauge rather than a flat stroke: a lime glow
     * behind the arc, a lime-to-pale gradient across the arc itself, and a bright head where the
     * night has got to. At 0% it is still a dial rather than an empty space.
     */
    fun icon(
        coveredPercent: Int?,
        sizePx: Int = ICON_PX,
        colours: ShadeColors = ReferencePalette,
    ): Bitmap {
        val tile = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tile)
        val inset = sizePx * 0.02f
        canvas.drawRoundRect(
            RectF(inset, inset, sizePx - inset, sizePx - inset),
            sizePx * 0.23f,
            sizePx * 0.23f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK },
        )

        val progress = (coveredPercent ?: 0).coerceIn(0, 100) / 100f
        // The widget's own ring geometry, drawn empty: its track is the dial's unlit side, so the
        // two surfaces cannot draw the same figure differently. The lit part is painted below.
        val ring = coverageRing(0f, (sizePx * 0.82f).roundToInt())
        val at = (sizePx - ring.width) / 2f
        canvas.drawBitmap(ring, at, at, null)

        if (progress <= 0f) return tile

        val centre = sizePx / 2f
        // The same mid-radius and stroke as the widget's ring, so the lit arc sits exactly on
        // the track it belongs to instead of floating inside it.
        val radius = sizePx * 0.364f
        val stroke = sizePx * 0.09f
        val bounds = RectF(
            centre - radius,
            centre - radius,
            centre + radius,
            centre + radius,
        )
        val sweep = 360f * progress

        // 1. The glow: a lime wash under the arc, so the fill looks lit rather than painted on.
        canvas.drawArc(
            bounds,
            -90f,
            sweep,
            false,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke * 2.3f
                strokeCap = Paint.Cap.ROUND
                color = withAlpha(colours.accent, 110)
            },
        )

        // 2. The arc itself, in a sweep gradient aligned with twelve o'clock.
        val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            shader = SweepGradient(
                centre,
                centre,
                intArrayOf(colours.accentSoft, colours.accent, colours.accentSoft),
                null,
            ).apply {
                setLocalMatrix(Matrix().apply { postRotate(-90f, centre, centre) })
            }
        }
        canvas.drawArc(bounds, -90f, sweep, false, arc)

        // 3. The head: a small bright dot where the night has reached, which is what makes the dial
        //    read as a gauge with a live position instead of a partly coloured circle.
        if (sweep > 8f) {
            val radians = Math.toRadians((-90f + sweep).toDouble())
            val x = centre + radius * cos(radians).toFloat()
            val y = centre + radius * sin(radians).toFloat()
            canvas.drawCircle(
                x,
                y,
                stroke * 0.62f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEFFFF1.toInt() },
            )
        }
        return tile
    }

    /** Blends two ARGB colours: [mix] 0 is [from], 1 is [to]. Kept here so every step is exact. */
    private fun blend(from: Int, to: Int, mix: Float): Int {
        val t = mix.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * t).roundToInt().coerceIn(0, 255)
        }
        return Color.argb(channel(24), channel(16), channel(8), channel(0))
    }

    private fun withAlpha(colour: Int, alpha: Int): Int =
        (colour and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
}
