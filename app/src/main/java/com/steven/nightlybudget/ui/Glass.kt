package com.steven.nightlybudget.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The app's frosted glass, built on the blur Material and Compose ship rather than an imitation of
 * it.
 *
 * Compose 1.13 (the line this build compiles against) added progressive blur: [Modifier.blur] with
 * a [BlurRadiusSpec], a blur whose radius varies across the surface instead of being uniform. It is
 * used here for the thing it does best — diffusing the app's own colour fields, so the ink behind a
 * panel has a bloom with no edge to it. The glass itself is then the usual three layers a frosted
 * surface needs: a translucent tint, a hairline border that catches light at the top, and a sheen.
 *
 * Two limits are deliberate. The blur is a no-op below Android 13 (it is a runtime shader there),
 * and it is skipped on the JVM test host, which draws through a shim without runtime shaders. In
 * both cases the panel keeps its tint, border and sheen, so the surface stays legible and nothing
 * disappears — the glass just loses its diffusion.
 */
fun Modifier.frosted(radius: Dp = 32.dp): Modifier {
    // The JVM test host draws through a shim with no render effects, so the layer is not created
    // there at all — the panel keeps its tint, hairline and sheen and the glass still reads.
    if (isTestHost) return this
    return blur(
        blurRadiusSpec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Sharpest at the top, fully diffused at the bottom: the light falls from above.
            BlurRadiusSpec.verticalGradient(startRadius = 0.dp, endRadius = radius)
        } else {
            // A uniform radius is all Android 12 offers; below 12 the modifier is a no-op anyway.
            BlurRadiusSpec.uniform(radius)
        },
    )
}

/** Robolectric paints Build.FINGERPRINT as its own name, and it has no RenderEffect to draw into. */
internal val isTestHost: Boolean
    get() = Build.FINGERPRINT.startsWith("robolectric")

/**
 * A panel of frosted glass: a translucent tint over whatever it sits on, a hairline that brightens
 * towards the top edge, and a diagonal sheen laid over the tint. It carries its own shape, so it
 * can be a chip, a strip or a sheet without any of the three looking like a different material.
 */
@Composable
fun FrostedPanel(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    tint: Color = defaultGlassTint(),
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.clip(shape)) {
        // The tint: slightly stronger at the top, the way a pane catches more light near its edge.
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(tint, tint.copy(alpha = tint.alpha * 0.55f)),
                    ),
                ),
        )
        // The sheen: one soft highlight across the top-left corner, not a gradient over the words.
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.linearGradient(
                        colorStops = arrayOf(
                            0f to Color.White.copy(alpha = 0.10f),
                            0.45f to Color.Transparent,
                            1f to Color.Transparent,
                        ),
                    ),
                ),
        )
        // The hairline: the edge that makes glass read as a material rather than a wash of colour.
        Box(
            Modifier
                .matchParentSize()
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.30f),
                            Color.White.copy(alpha = 0.04f),
                        ),
                    ),
                    shape = shape,
                ),
        )
        content()
    }
}

/**
 * The tint a pane takes on the ink instrument card. Light glass on dark ink, so the panel is a pane
 * over the colour field rather than another block of ink.
 */
@Composable
private fun defaultGlassTint(): Color = Color.White.copy(alpha = 0.07f)
