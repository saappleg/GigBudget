package com.steven.nightlybudget.ui

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials

/**
 * Frosted chrome: the app bar and the floating nav capsule blur the page that scrolls under them.
 *
 * This is Haze's backdrop blur, not `Modifier.blur`: the modifier samples what was drawn *behind*
 * the bar in the same window (the page), so the bar is glass over the content rather than a blurry
 * copy of itself. `Modifier.blur` stays where it belongs in this app — on the two aurora colour
 * fields inside the ink hero, which really are blurring their own gradient to lose a hard edge.
 *
 * Placement follows the rule the material-3-frosted skill encodes: glass is a material for chrome
 * (top bar, bottom bar, FAB, sheets), never for the cards and text the driver reads. The content
 * cards stay opaque `surfaceContainer` surfaces.
 *
 * The opaque fallback is the default on anything that cannot blur — Android 11 and older, and the
 * JVM test host — where the bars paint `surfaceContainer` and `surfaceContainerHigh` at full
 * opacity. Nothing is ever legible only because a blur happened to be available.
 */
val glassChromeAvailable: Boolean
    // The JVM test host has no render effect to blur into and would idle waiting for one, so tests
    // exercise the opaque fallback — which is exactly what a phone that cannot blur shows, and the
    // state the fallback has to be designed in anyway.
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isTestHost

/**
 * The blur behind the chrome.
 *
 * Thin material is the right weight for a bar that text sits on, but the stock 20dp radius is too
 * gentle to read as glass once a dark page is underneath — the content just looks slightly out of
 * focus. 34dp turns a card into a soft pool of its own colour, and the 10% grain is what the eye
 * actually reads as *frosted*: a uniform blur alone looks like a transparency, grain looks like
 * etched glass.
 */
@Composable
fun frostedChromeStyle(): HazeBlurStyle =
    HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainer).then {
        blurRadius(34.dp)
        noiseFactor(0.10f)
    }

/** Blur the page behind this bar. A no-op where the platform cannot do it. */
@Composable
fun Modifier.chromeGlass(
    hazeState: HazeState,
    style: HazeBlurStyle = frostedChromeStyle(),
): Modifier =
    if (glassChromeAvailable) {
        hazeBlur(input = HazeInput.Backdrop(hazeState), style = style)
    } else {
        this
    }

/**
 * The pane itself: tint, sheen and hairline, drawn between the blur and the bar's own content.
 *
 * The blur alone is not glass. A blurred backdrop with nothing on top reads as a slightly smeared
 * hole in the page, and it disappears completely wherever the page behind is flat — which is most
 * of the time on a dark screen. The three layers here are what make it a material rather than a
 * gap: a tint of a real surface role so text keeps its contrast, a diagonal sheen so the pane
 * catches light, and a 1dp hairline that gives it an edge at any backdrop brightness.
 */
fun Modifier.chromePane(shape: Shape, tint: Color): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    // The body of the pane: a touch stronger at the top, the way a pane catches more light near
    // its edge.
    drawOutline(
        outline = outline,
        brush = Brush.verticalGradient(
            listOf(tint, tint.copy(alpha = tint.alpha * 0.86f)),
        ),
    )
    // The sheen: one soft highlight from the top-left corner, never a gradient across the words.
    drawOutline(
        outline = outline,
        brush = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.13f),
            0.4f to Color.Transparent,
            1f to Color.Transparent,
            start = Offset.Zero,
            end = Offset(size.width * 0.85f, size.height),
        ),
    )
    // The hairline: the edge that makes glass read as a material rather than a wash of colour.
    drawOutline(
        outline = outline,
        brush = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.06f)),
        ),
        style = Stroke(width = 1.dp.toPx()),
    )
}

/**
 * The tint a glass bar paints over its blur.
 *
 * A real surface role, never a random alpha of the primary: it is what keeps text on the bar at
 * its contrast ratio whatever is showing through the blur. The weight is the balance the form of
 * the material wants — heavy enough that the labels over a bright card stay legible, light enough
 * that the card is still visibly a blurred card underneath rather than a flat slab. `chromePane`
 * draws the rest of the material on top of it. The dock runs lighter than the bar because it sits
 * over the middle of a card, where the blur has a strong colour to carry the material; the bar's
 * worst backdrop is the ink hero, which needs the extra weight to keep its subtitle legible.
 */
@Composable
fun glassChromeTint(alpha: Float = 0.56f): Color =
    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = alpha)
