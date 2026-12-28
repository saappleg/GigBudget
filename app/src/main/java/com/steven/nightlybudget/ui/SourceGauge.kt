package com.steven.nightlybudget.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.EarningsSource
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.ui.theme.PlatformColors
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R
import kotlin.math.roundToInt

data class SourceGaugeSegment(
    val label: String,
    val cents: Long,
    val color: Color,
)

@Composable
fun sourceGaugeSegments(sources: List<EarningsSource>): List<SourceGaugeSegment> {
    val palette = MaterialTheme.colorScheme
    return sources.map { source ->
        val color = when (source.account) {
            Account.UBER -> Color(PlatformColors.UBER_BLUE)
            Account.LYFT -> Color(PlatformColors.LYFT_PINK)
            Account.DOORDASH -> palette.error
            Account.SPARK -> palette.secondary
            Account.FLEX -> palette.tertiary
            Account.CASH -> palette.primary
            Account.BANK, null -> palette.onSurfaceVariant
            // An added account gets one of the theme's accent roles, always the same one for the
            // same account so its slice keeps its colour from night to night.
            else -> listOf(palette.tertiary, palette.error, palette.secondary, palette.primary)[
                (source.account.id.hashCode() and 0x7fffffff) % 4
            ]
        }
        SourceGaugeSegment(source.label, source.cents, color)
    }
}

/**
 * The filled length remains the existing target-coverage percentage. Its color proportions come
 * from earnings logged for the night, so transferring a balance never changes which app earned it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SourceGaugeBar(
    progress: Float,
    sources: List<SourceGaugeSegment>,
    label: String,
    modifier: Modifier = Modifier,
) {
    val fraction = progress.coerceIn(0f, 1f)
    val fill by animateFloatAsState(
        targetValue = fraction,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "sourceGaugeFill",
    )
    val activeSources = sources.filter { it.cents > 0L }
    val total = activeSources.sumOf { it.cents }
    val sourceSummary = activeSources.joinToString(", ") {
        it.label + " " + Money.format(it.cents)
    }
    val accessibleLabel = if (sourceSummary.isBlank()) {
        stringResource(R.string.ui_sourcegauge_accessible_empty, label)
    } else {
        stringResource(R.string.ui_sourcegauge_accessible_label, label, sourceSummary)
    }
    val percentDescription = stringResource(
        R.string.ui_sourcegauge_percent_state,
        (fraction * 100f).roundToInt(),
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val fallbackColor = MaterialTheme.colorScheme.primary

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(percent = 50))
            .semantics {
                contentDescription = accessibleLabel
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                stateDescription = percentDescription
            },
    ) {
        val height = size.height
        val radius = height / 2f
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = CornerRadius(radius, radius),
        )

        val filledWidth = size.width * fill
        if (filledWidth <= 0f) return@Canvas
        if (activeSources.isEmpty() || total <= 0L) {
            drawRoundRect(
                color = fallbackColor,
                topLeft = Offset.Zero,
                size = Size(filledWidth, height),
                cornerRadius = CornerRadius((filledWidth / 2f).coerceAtMost(radius), radius),
            )
            return@Canvas
        }

        var cursor = 0f
        var firstColor: Color? = null
        var lastColor: Color? = null
        activeSources.forEachIndexed { index, source ->
            val segmentWidth = if (index == activeSources.lastIndex) {
                (filledWidth - cursor).coerceAtLeast(0f)
            } else {
                filledWidth * (source.cents.toDouble() / total.toDouble()).toFloat()
            }
            if (segmentWidth > 0f) {
                if (firstColor == null) firstColor = source.color
                lastColor = source.color
                drawRect(
                    color = source.color,
                    topLeft = Offset(cursor, 0f),
                    size = Size(segmentWidth, height),
                )
            }
            cursor += segmentWidth
        }

        if (filledWidth >= height) {
            firstColor?.let { drawCircle(it, radius, Offset(radius, radius)) }
            lastColor?.let { drawCircle(it, radius, Offset(filledWidth - radius, radius)) }
        } else {
            val capColor = firstColor ?: fallbackColor
            drawRoundRect(
                color = capColor,
                topLeft = Offset.Zero,
                size = Size(filledWidth, height),
                cornerRadius = CornerRadius(filledWidth / 2f, radius),
            )
        }
    }
}

@Composable
fun SourceGaugeLegend(sources: List<SourceGaugeSegment>) {
    val visible = sources.filter { it.cents > 0L }
    if (visible.isEmpty()) {
        Text(
            text = stringResource(R.string.ui_sourcegauge_no_earnings),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    Text(
        text = buildAnnotatedString {
            visible.forEachIndexed { index, source ->
                if (index > 0) append("   ")
                withStyle(SpanStyle(color = source.color, fontWeight = FontWeight.Bold)) {
                    append("●")
                }
                append(" " + source.label + " " + Money.format(source.cents))
            }
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}