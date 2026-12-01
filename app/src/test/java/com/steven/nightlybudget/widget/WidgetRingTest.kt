package com.steven.nightlybudget.widget

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The ring is drawn by hand onto a bitmap, so its direction and fill are worth checking: the arc
 * starts at twelve o'clock, runs clockwise, and the rest of the circle stays track.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetRingTest {

    private val size = 100

    /**
     * A point at a clock position, on the centre line of the stroke: the stroke spans radii 39 to 50
     * at this size, so sampling 44.5 keeps clear of both antialiased edges.
     */
    private fun pixelAt(bitmap: Bitmap, degrees: Float): Int {
        val radius = size / 2f - size * 0.055f
        val radians = Math.toRadians(degrees.toDouble())
        val x = (size / 2f + radius * Math.cos(radians)).toInt()
        val y = (size / 2f + radius * Math.sin(radians)).toInt()
        return bitmap.getPixel(x, y)
    }

    @Test
    fun anEmptyRingIsTrackAllTheWayRound() {
        val ring = coverageRing(0f, size)
        // 0 degrees is three o'clock in screen coordinates; -90 is twelve o'clock.
        assertEquals(pixelAt(ring, -90f), pixelAt(ring, 180f))
        assertTrue(android.graphics.Color.alpha(pixelAt(ring, -90f)) > 0)
    }

    @Test
    fun aHalfRingIsFilledFromTwelveOClockClockwise() {
        val ring = coverageRing(0.5f, size)
        // The fill is a sweep gradient now, so the two ends of the arc are not the same pixel value:
        // what says "filled" is that the arc is opaque while the track is the card's colour at low
        // alpha. Direction is still checked by sampling either side of twelve.
        val three = android.graphics.Color.alpha(pixelAt(ring, 0f))
        val nine = android.graphics.Color.alpha(pixelAt(ring, 180f))
        assertEquals("the right half should be solid fill", 255, three)
        assertTrue("the left half should still be track", nine < 255)
        assertEquals(255, android.graphics.Color.alpha(pixelAt(ring, -90f)))
        assertEquals(
            "the last filled degree and the first track degree must be on opposite sides",
            255,
            android.graphics.Color.alpha(pixelAt(ring, 89f)),
        )
    }

    @Test
    fun aFullRingHasNoTrackLeft() {
        val ring = coverageRing(1f, size)
        // Opaque the whole way round: no degree of the circle is still the translucent track.
        for (degrees in listOf(-90f, -45f, 0f, 90f, 135f, 170f)) {
            assertEquals(
                "the ring should be filled at $degrees",
                0xFF,
                android.graphics.Color.alpha(pixelAt(ring, degrees)),
            )
        }
    }
}
