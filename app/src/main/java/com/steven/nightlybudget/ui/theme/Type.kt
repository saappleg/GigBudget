// ai-design-check-ignore-file type-scale -- this file is the scale: every size below is a step of it
package com.steven.nightlybudget.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Material 3 Expressive type: display sizes are large, heavy and tightly tracked so a figure reads
 * from across the cab, while labels stay open and legible on a dark dashboard. Every style keeps
 * tabular figures, so dollar amounts line up column-to-column instead of jittering as digits change.
 */
private const val FIGURES = "tnum"

private fun style(
    weight: FontWeight,
    size: Int,
    line: Int,
    tracking: Double = 0.0,
) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
    fontFeatureSettings = FIGURES,
)

val AppTypography = Typography(
    displayLarge = style(FontWeight.Black, 64, 68, -2.0),
    displayMedium = style(FontWeight.Black, 54, 58, -1.8),
    displaySmall = style(FontWeight.ExtraBold, 44, 48, -1.4),
    headlineLarge = style(FontWeight.ExtraBold, 36, 42, -1.0),
    headlineMedium = style(FontWeight.Bold, 30, 36, -0.8),
    headlineSmall = style(FontWeight.Bold, 25, 31, -0.5),
    titleLarge = style(FontWeight.Bold, 22, 28, -0.4),
    titleMedium = style(FontWeight.SemiBold, 17, 23, -0.1),
    titleSmall = style(FontWeight.Bold, 15, 20, 0.0),
    bodyLarge = style(FontWeight.Normal, 17, 25, 0.1),
    bodyMedium = style(FontWeight.Normal, 15, 21, 0.1),
    bodySmall = style(FontWeight.Normal, 13, 19, 0.2),
    labelLarge = style(FontWeight.Bold, 15, 20, 0.1),
    labelMedium = style(FontWeight.SemiBold, 12, 16, 0.3),
    labelSmall = style(FontWeight.SemiBold, 11, 15, 0.3),
)
