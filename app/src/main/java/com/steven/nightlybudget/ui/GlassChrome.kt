package com.steven.nightlybudget.ui

import android.app.ActivityManager
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

// Backdrop blur is available on Android 12+ and is disabled on low-memory devices and the JVM host.
private val glassChromeAvailable: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isTestHost

internal val isTestHost: Boolean
    get() = Build.FINGERPRINT.startsWith("robolectric")

@Composable
fun rememberChromeGlassEnabled(reduceTransparency: Boolean): Boolean {
    val context = LocalContext.current.applicationContext
    val supported = remember(context) {
        glassChromeAvailable && context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == false
    }
    return supported && !reduceTransparency
}

/** Use a moderate blur on frequently redrawn app bars. */
@Composable
fun frostedChromeStyle(): HazeBlurStyle =
    HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainer).then {
        blurRadius(20.dp)
        noiseFactor(0.06f)
    }

/** Blur the page behind this bar. A no-op where the platform cannot do it. */
@Composable
fun Modifier.chromeGlass(
    hazeState: HazeState,
    enabled: Boolean,
    style: HazeBlurStyle = frostedChromeStyle(),
): Modifier =
    if (enabled) {
        hazeBlur(input = HazeInput.Backdrop(hazeState), style = style)
    } else {
        this
    }

internal const val CHROME_BOTTOM_ALPHA = 0.86f
const val CHROME_TINT_ALPHA = 0.92f

/** Draw the surface tint, highlight and border over the blurred backdrop. */
fun Modifier.chromePane(shape: Shape, tint: Color): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    // The body of the pane: a touch stronger at the top, the way a pane catches more light near
    // its edge.
    drawOutline(
        outline = outline,
        brush = Brush.verticalGradient(
            listOf(tint, tint.copy(alpha = tint.alpha * CHROME_BOTTOM_ALPHA)),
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

/** Use a surface role to preserve text contrast over changing content. */
@Composable
fun glassChromeTint(alpha: Float = CHROME_TINT_ALPHA): Color =
    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = alpha)
