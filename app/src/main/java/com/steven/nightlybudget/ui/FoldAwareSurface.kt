package com.steven.nightlybudget.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntRect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

internal data class SeparatingFold(val bounds: IntRect, val vertical: Boolean)

/** Choose the largest unobscured pane. Window and fold bounds use window coordinates. */
internal fun safePane(window: IntRect, folds: List<SeparatingFold>): IntRect {
    if (window.width <= 0 || window.height <= 0) return window
    var pane = window
    for ((fold, vertical) in folds) {
        val candidates = if (vertical) {
            if (fold.right < pane.left || fold.left > pane.right ||
                fold.bottom <= pane.top || fold.top >= pane.bottom
            ) continue
            listOf(
                IntRect(pane.left, pane.top, fold.left.coerceIn(pane.left, pane.right), pane.bottom),
                IntRect(fold.right.coerceIn(pane.left, pane.right), pane.top, pane.right, pane.bottom),
            )
        } else {
            if (fold.bottom < pane.top || fold.top > pane.bottom ||
                fold.right <= pane.left || fold.left >= pane.right
            ) continue
            listOf(
                IntRect(pane.left, pane.top, pane.right, fold.top.coerceIn(pane.top, pane.bottom)),
                IntRect(pane.left, fold.bottom.coerceIn(pane.top, pane.bottom), pane.right, pane.bottom),
            )
        }
        val largest = candidates.maxByOrNull { it.width.toLong() * it.height }
        if (largest != null && largest.width > 0 && largest.height > 0) pane = largest
    }
    return pane
}

/**
 * Keep the app on one side of a separating hinge or tabletop fold. Ordinary flat creases
 * and non-foldable windows retain the full layout.
 */
@Composable
fun FoldAwareSurface(activity: Activity, content: @Composable () -> Unit) {
    val foldsFlow = remember(activity) {
        if (isTestHost) {
            flowOf(emptyList())
        } else {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { info ->
                info.displayFeatures.filterIsInstance<FoldingFeature>()
                    .filter { it.isSeparating || it.occlusionType == FoldingFeature.OcclusionType.FULL }
                    .map { feature ->
                        val bounds = feature.bounds
                        SeparatingFold(
                            IntRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                            feature.orientation == FoldingFeature.Orientation.VERTICAL,
                        )
                    }
            }.catch { emit(emptyList()) }
        }
    }
    val folds by foldsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var windowBounds by remember { mutableStateOf(IntRect.Zero) }
    val pane = remember(windowBounds, folds) { safePane(windowBounds, folds) }
    val density = LocalDensity.current
    Box(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onGloballyPositioned { coordinates ->
                val position = coordinates.positionInWindow()
                val left = position.x.roundToInt()
                val top = position.y.roundToInt()
                val bounds = IntRect(left, top, left + coordinates.size.width, top + coordinates.size.height)
                if (bounds != windowBounds) windowBounds = bounds
            },
    ) {
        val padding = with(density) {
            Modifier.absolutePadding(
                left = (pane.left - windowBounds.left).coerceAtLeast(0).toDp(),
                top = (pane.top - windowBounds.top).coerceAtLeast(0).toDp(),
                right = (windowBounds.right - pane.right).coerceAtLeast(0).toDp(),
                bottom = (windowBounds.bottom - pane.bottom).coerceAtLeast(0).toDp(),
            )
        }
        Box(Modifier.fillMaxSize().then(padding)) { content() }
    }
}
