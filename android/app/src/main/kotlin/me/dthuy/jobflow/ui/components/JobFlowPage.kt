package me.dthuy.jobflow.ui.components

import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.adaptiveContentWidth

/**
 * A top-level tab page with an iOS-style title: the large title is the first line of the content and scrolls with it
 * one-to-one, so there is a single motion and no collapsing bar. As it reaches the pinned bar it blurs out while a
 * small centred title fades in, and the bar's edge fades the content under it instead of showing a solid container.
 * Every scroll-driven value is read in the draw phase, so scrolling never recomposes. [contentPadding] comes from the
 * app scaffold and keeps the last card clear of the floating navigation bar.
 */
@Composable
fun JobFlowPage(
    title: String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val handOff = with(LocalDensity.current) { HAND_OFF.toPx() }
    val scroll = rememberScrollState()
    val progress = { scroll.handOffProgress(handOff) }
    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .adaptiveContentWidth()
                .padding(
                    start = contentPadding.calculateStartPadding(layoutDirection) + Spacing.md,
                    top = statusBar + BAR_HEIGHT,
                    end = contentPadding.calculateEndPadding(layoutDirection) + Spacing.md,
                ),
            verticalArrangement = Arrangement.spacedBy(Spacing.ms),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .semantics { heading() }
                    .graphicsLayer {
                        val p = progress()
                        alpha = 1f - p
                        renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && p > 0f) {
                            BlurEffect((MAX_BLUR * p).toPx(), (MAX_BLUR * p).toPx())
                        } else {
                            null
                        }
                    },
            )
            content()
            Spacer(Modifier.height(contentPadding.calculateBottomPadding() + Spacing.md))
        }
        PinnedBar(title = title, statusBar = statusBar, progress = progress)
    }
}

@Composable
private fun PinnedBar(title: String, statusBar: Dp, progress: () -> Float) {
    val edge = MaterialTheme.colorScheme.background
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(statusBar + BAR_HEIGHT + EDGE_FADE)
            // The scroll edge: near-opaque behind the status bar and title, fading out below, once content is under it.
            .drawBehind {
                val solid = (statusBar + BAR_HEIGHT).toPx() / size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to edge,
                        solid to edge.copy(alpha = EDGE_ALPHA),
                        1f to edge.copy(alpha = 0f),
                    ),
                    alpha = progress(),
                )
            },
    ) {
        Box(
            modifier = Modifier
                .padding(top = statusBar)
                .fillMaxWidth()
                .height(BAR_HEIGHT),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    // The large title already speaks the name; this copy is visual only.
                    .clearAndSetSemantics {}
                    .graphicsLayer { alpha = progress() },
            )
        }
    }
}

/** 0 while the large title is clear of the bar, 1 once it has scrolled under it. */
private fun ScrollState.handOffProgress(range: Float): Float = ((value - range) / range).coerceIn(0f, 1f)

private val BAR_HEIGHT = 48.dp
private val EDGE_FADE = 24.dp

// The large title (36 dp line) hands off over its lower half: it starts halfway under the bar, done once hidden.
private val HAND_OFF = 18.dp
private val MAX_BLUR = 8.dp
private const val EDGE_ALPHA = 0.92f
