package me.dthuy.jobflow.ui.components

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.theme.MaxContentWidth
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.adaptiveContentWidth

/**
 * A top-level tab page with an iOS-style title: the large title is the first line of the content and scrolls with it
 * one-to-one, so there is a single motion and no collapsing bar. As it reaches the pinned bar it blurs out while a
 * small centred title fades in, and the bar's edge fades the content under it instead of showing a solid container.
 * Every scroll-driven value is read in the draw phase, so scrolling never recomposes. [contentPadding] comes from the
 * app scaffold and keeps the last card clear of the floating navigation bar. [subtitle] is one quiet line under the
 * title. On a short window ([LocalPageHeight]) there is no large title: the page starts with the title and subtitle
 * already in the pinned bar, so the content starts right under it.
 */
@Composable
fun JobFlowScaffold(
    title: String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    // Room kept free at each end of the pinned bar, for a button the caller draws over it, such as back.
    barInset: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val handOff = with(LocalDensity.current) { HAND_OFF.toPx() }
    val pinned = LocalPageHeight.current != PageHeight.Tall
    val barHeight = barHeight(subtitle.takeIf { pinned })
    val scroll = rememberScrollState()
    val progress = { scrollProgress(scroll.value.toFloat(), handOff, pinned) }
    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .adaptiveContentWidth()
                .padding(
                    start = contentPadding.calculateStartPadding(layoutDirection) + Spacing.md,
                    top = statusBar + barHeight,
                    end = contentPadding.calculateEndPadding(layoutDirection) + Spacing.md,
                ),
            verticalArrangement = Arrangement.spacedBy(Spacing.ms),
        ) {
            if (!pinned) LargeTitle(title, subtitle, progress)
            content()
            Spacer(Modifier.height(contentPadding.calculateBottomPadding() + Spacing.md))
        }
        PinnedBar(title, subtitle.takeIf { pinned }, pinned, statusBar, barHeight, progress, barInset)
    }
}

/**
 * [JobFlowScaffold] over a [LazyColumn], for long or unbounded lists: the same large title, hand-off and scroll edge.
 * The large title is the list's first item, so progress comes from [state] and is still read only in the draw phase.
 * [itemSpacing] is the gap between items; a list of rows uses 8 and pads its headers. On wide windows the side
 * padding grows instead of the list narrowing, so the whole width still scrolls.
 * With [refresh] the list pulls to refresh: Material 3 Expressive's morphing indicator comes down under the pinned
 * bar and stays while it runs. A screen reader gets the same refresh as an action on the list.
 */
@Suppress("LongParameterList") // Optional slots with defaults, like a Material scaffold.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun JobFlowLazyScaffold(
    title: String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    state: LazyListState = rememberLazyListState(),
    itemSpacing: Dp = Spacing.ms,
    refresh: PullRefresh? = null,
    // As on JobFlowScaffold.
    barInset: Dp = 0.dp,
    content: LazyListScope.() -> Unit,
) {
    val isRefreshing = refresh?.running == true
    val onRefresh = refresh?.onRefresh
    val layoutDirection = LocalLayoutDirection.current
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val handOff = with(LocalDensity.current) { HAND_OFF.toPx() }
    val pinned = LocalPageHeight.current != PageHeight.Tall
    val barHeight = barHeight(subtitle.takeIf { pinned })
    // Once the first item has left, the hand-off is done. Called only from draw lambdas, so scrolling never recomposes.
    val progress = remember(state, handOff, pinned) {
        {
            if (state.firstVisibleItemIndex > 0) {
                1f
            } else {
                scrollProgress(state.firstVisibleItemScrollOffset.toFloat(), handOff, pinned)
            }
        }
    }
    val pull = rememberPullToRefreshState()
    val refreshLabel = stringResource(R.string.action_refresh)
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .pullToRefresh(isRefreshing, pull, enabled = onRefresh != null, onRefresh = { onRefresh?.invoke() }),
    ) {
        val sides = pageSides(maxWidth, contentPadding, layoutDirection)
        LazyColumn(
            state = state,
            modifier = Modifier
                .fillMaxSize()
                .refreshAction(refreshLabel, onRefresh),
            contentPadding = PaddingValues(
                start = sides.calculateStartPadding(layoutDirection),
                top = statusBar + barHeight,
                end = sides.calculateEndPadding(layoutDirection),
                bottom = contentPadding.calculateBottomPadding() + Spacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
        ) {
            if (!pinned) {
                item(key = PageItem.Title, contentType = PageItem.Title) {
                    LargeTitle(title, subtitle, progress)
                }
            }
            content()
        }
        PinnedBar(title, subtitle.takeIf { pinned }, pinned, statusBar, barHeight, progress, barInset)
        if (onRefresh != null) {
            PullToRefreshDefaults.LoadingIndicator(
                state = pull,
                isRefreshing = isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = statusBar + barHeight),
            )
        }
    }
}

/**
 * The space beside a list page's content, the same as JobFlowScaffold's: the capped content width centred in [width],
 * then the scaffold's and the page's padding. A row that runs to the window's edge needs it to undo it.
 */
fun pageSides(width: Dp, contentPadding: PaddingValues, direction: LayoutDirection): PaddingValues {
    val centring = ((width - MaxContentWidth) / 2).coerceAtLeast(0.dp)
    return PaddingValues(
        start = centring + contentPadding.calculateStartPadding(direction) + Spacing.md,
        end = centring + contentPadding.calculateEndPadding(direction) + Spacing.md,
    )
}

/** Pull to refresh is a gesture a screen reader cannot make: the same refresh as an action on the list. */
private fun Modifier.refreshAction(label: String, onRefresh: (() -> Unit)?): Modifier = if (onRefresh == null) {
    this
} else {
    semantics {
        customActions = listOf(
            CustomAccessibilityAction(label) {
                onRefresh()
                true
            },
        )
    }
}

/** A list's pull to refresh: whether a refresh [running], and what a pull starts. */
class PullRefresh(val running: Boolean, val onRefresh: () -> Unit)

/** The page's heading: it blurs out and fades as [progress] goes to 1. Read in the draw phase only. */
@Composable
private fun LargeTitle(title: String, subtitle: String?, progress: () -> Float) {
    Column {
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
        subtitle?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The bar the large title hands off to. When [pinned] there is no large title: the bar's title (and [subtitle]) show
 * from the start and are the page's heading; [progress] then only fades in the edge once content is under it.
 */
@Composable
private fun PinnedBar(
    title: String,
    subtitle: String?,
    pinned: Boolean,
    statusBar: Dp,
    barHeight: Dp,
    progress: () -> Float,
    inset: Dp = 0.dp,
) {
    val edge = MaterialTheme.colorScheme.background
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(statusBar + barHeight + EDGE_FADE)
            // The scroll edge: near-opaque behind the status bar and title, fading out below, once content is under it.
            .drawBehind {
                val solid = (statusBar + barHeight).toPx() / size.height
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
                .height(barHeight)
                .padding(horizontal = Spacing.md + inset),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (pinned) {
                        Modifier.semantics { heading() }
                    } else {
                        // The large title already speaks the name; this copy is visual only.
                        Modifier
                            .clearAndSetSemantics {}
                            .graphicsLayer { alpha = progress() }
                    },
                )
                subtitle?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * The pinned bar's height: 48 dp, or taller when it also holds a [subtitle] and the font scale needs it, so
 * neither line is ever clipped. Text sizes are in sp, so they grow with the user's font scale; the bar grows too.
 */
@Composable
private fun barHeight(subtitle: String?): Dp {
    if (subtitle == null) return BAR_HEIGHT
    val type = MaterialTheme.typography
    val lines = with(LocalDensity.current) {
        type.titleMedium.lineHeight.toDp() + type.bodySmall.lineHeight.toDp()
    }
    return maxOf(BAR_HEIGHT, lines + Spacing.sm)
}

/**
 * 0 at rest, 1 once the hand-off is done. With a large title, it starts once the title is halfway under the bar; when
 * [pinned] there is none, so it starts as soon as content scrolls under the bar.
 */
private fun scrollProgress(scrolled: Float, range: Float, pinned: Boolean): Float =
    ((if (pinned) scrolled else scrolled - range) / range).coerceIn(0f, 1f)

/** The list page's own item, ahead of the caller's; an enum key cannot clash with a caller's string key. */
private enum class PageItem { Title, }

private val BAR_HEIGHT = 48.dp
private val EDGE_FADE = 24.dp

// The large title (36 dp line) hands off over its lower half: it starts halfway under the bar, done once hidden.
private val HAND_OFF = 18.dp
private val MAX_BLUR = 8.dp
private const val EDGE_ALPHA = 0.92f
