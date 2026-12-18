package com.steven.nightlybudget.reminders

import android.graphics.Bitmap
import com.steven.nightlybudget.domain.TonightNumber
import com.steven.nightlybudget.ui.theme.ShadeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The live update's bar and its picture are the only things the app paints on it, so they have to
 * mean something: the filled part is the covered share of the night, the rest is the track, and the
 * dial on the ink tile is the same share drawn round. The fill is a gradient rather than one flat
 * colour — neon lime into pale lime — because a two-colour bar read as a progress widget from
 * any other app, and the dial is a lit gauge: a glow under the arc, a gradient across it and a
 * bright head where the night has reached. The tracker dot and the pace milestone are still gone on
 * purpose: each one drew a second, unrelated scale next to the money.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveCardTest {

    private val neonLime = 0xFFA1F373.toInt()
    private val pale = 0xFFDDFBC8.toInt()
    private val track = 0xFFE0E6DA.toInt()
    private val ink = 0xFF0A0A14.toInt()

    private val colours = ShadeColors(
        accent = neonLime,
        track = track,
        accentSoft = pale,
        accentDeep = 0xFF321300.toInt(),
    )

    /**
     * A lit pixel: opaque and bright enough to be the arc rather than the track. The track is the
     * surface tone blended over the ink at low alpha; the lime arc has a strong green channel.
     */
    private fun lit(bitmap: Bitmap, x: Int, y: Int): Boolean {
        val pixel = bitmap.getPixel(x, y)
        return android.graphics.Color.alpha(pixel) == 255 &&
            android.graphics.Color.green(pixel) > 180 &&
            android.graphics.Color.green(pixel) > android.graphics.Color.red(pixel)
    }

    private fun litPixels(bitmap: Bitmap): Int {
        var count = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (lit(bitmap, x, y)) count += 1
            }
        }
        return count
    }

    private fun litColours(bitmap: Bitmap): Set<Int> {
        val out = mutableSetOf<Int>()
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (lit(bitmap, x, y)) out += bitmap.getPixel(x, y)
            }
        }
        return out
    }

    /** The dial's unlit side: pixels that are not the ink of the tile. */
    private fun paintedPixels(bitmap: Bitmap): Int {
        var count = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (bitmap.getPixel(x, y) != ink) count += 1
            }
        }
        return count
    }

    private fun number(target: Long = 40_000L, covered: Long = 10_000L) = TonightNumber(
        date = LocalDate.of(2026, 3, 2),
        plan = null,
        targetCents = target,
        coveredCents = covered,
        remainingCents = target - covered,
        earnedCents = 0L,
        inHandCents = covered,
        pendingCents = 0L,
        perHourCents = 0L,
        shiftMinutes = 300,
        onBreak = false,
    )

    @Test
    fun `the bar's lengths are the money and always add up to a whole bar`() {
        val segments = LiveCard.segments(25, colours)

        assertEquals(100, segments.sumOf { it.first })
        // A quarter of the bar is fill, the rest is the track, and the track comes last.
        assertEquals(25, segments.filter { it.second != colours.track }.sumOf { it.first })
        assertEquals(75, segments.last().first)
        assertEquals(colours.track, segments.last().second)
    }

    @Test
    fun `the covered part is a gradient, not one flat colour`() {
        val fill = LiveCard.segments(50, colours).filter { it.second != colours.track }

        assertTrue("the fill should be graded", fill.map { it.second }.distinct().size >= 4)
        assertEquals("the fill starts at the accent", neonLime, fill.first().second)
        assertEquals("and ends at its pale end", pale, fill.last().second)
    }

    @Test
    fun `an empty night is all track and a covered one is all fill`() {
        assertEquals(listOf(100 to colours.track), LiveCard.segments(0, colours))

        val full = LiveCard.segments(100, colours)
        assertEquals(100, full.sumOf { it.first })
        assertTrue(full.none { it.second == colours.track })
    }

    @Test
    fun `the bar is styled by progress and carries no second scale`() {
        val style = LiveCard.style(number(), colours)

        // $100 of a $400 night: a quarter of the bar is fill.
        assertEquals(25, style.progress)
        assertEquals(25, style.progressSegments.filter { it.color != colours.track }.sumOf { it.length })
        assertTrue(style.isStyledByProgress)
        // No dot and no marker: the bar measures money, and a second scale on it read as a glitch.
        assertEquals(0, style.progressPoints.size)
        assertNull(style.progressTrackerIcon)
    }

    @Test
    fun `the card has a picture, not only type`() {
        val empty = LiveCard.icon(0)
        val quarter = LiveCard.icon(25)
        val full = LiveCard.icon(100)

        // 64dp at 3x, the size the shade asks a large icon for.
        assertEquals(192, full.width)
        assertEquals(192, full.height)
        // The middle of the tile is ink: the dial leaves it clear instead of printing a figure.
        assertEquals(ink, quarter.getPixel(96, 96))
        // At 0% the dial is still drawn — its track — but nothing on it is lit.
        assertTrue(paintedPixels(empty) > 0)
        assertEquals(0, litPixels(empty))
        // And the ring fills further round as more of the night is covered.
        assertTrue(litPixels(quarter) > litPixels(empty))
        assertTrue(litPixels(full) > litPixels(quarter))
        // The arc is a gradient with a bright head, not one flat stroke.
        assertTrue("the arc should carry several colours", litColours(quarter).size >= 4)
        assertNotEquals(ink, empty.getPixel(96, 26))
    }

    @Test
    fun `a night with no target draws an empty bar`() {
        val empty = number(target = 0L, covered = 0L)

        assertNull(empty.coveredPercent)
        assertEquals(0, LiveCard.style(empty, colours).progress)
        assertEquals(listOf(100 to colours.track), LiveCard.segments(0, colours))
    }
}
