package me.dthuy.jobflow.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// The selected tab sits in a brighter glass droplet (UX design, Glass navigation).
private val NavIndicator = Color.White.copy(alpha = 0.9f)
private val BarInset = 4.dp
private val ItemSize = 56.dp
private val BarThickness = 56.dp
private val RailEdge = 12.dp

@Composable
fun JobFlowBottomNavigation(
    selectedTab: TopLevelTab,
    onSelectTab: (TopLevelTab) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassTabs(selectedTab, onSelectTab, backdrop, vertical = false)
    }
}

/**
 * The same glass pill as [JobFlowBottomNavigation], standing on the start edge for windows from 600 dp wide, where
 * the hand holds the sides. Like the bar it hides under full-screen tasks. Content pads [NavigationRailSpace] at the
 * start to stay clear of it.
 */
@Composable
fun JobFlowNavigationRail(
    selectedTab: TopLevelTab,
    onSelectTab: (TopLevelTab) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
        modifier
            .fillMaxHeight()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .padding(start = RailEdge),
        contentAlignment = Alignment.Center,
    ) {
        GlassTabs(selectedTab, onSelectTab, backdrop, vertical = true)
    }
}

/** The start padding content needs beside the rail: its edge gap, the pill and the same gap again. */
val NavigationRailSpace = RailEdge + BarThickness + RailEdge

/** The pill itself: tabs in a row for the bar, in a column for the rail, with the droplet moving along that axis. */
@Composable
private fun GlassTabs(
    selectedTab: TopLevelTab,
    onSelectTab: (TopLevelTab) -> Unit,
    backdrop: Backdrop,
    vertical: Boolean,
) {
    val destinations = remember { TopLevelTab.entries.toList() }
    val selectedIndex = destinations.indexOf(selectedTab).coerceAtLeast(0)
    // Tabs of 56 in a 56 thick pill (UX design, Glass navigation).
    val length = ItemSize * destinations.size + BarInset * 2
    Box(
        modifier = Modifier
            .glassBar(backdrop)
            .then(if (vertical) Modifier.size(BarThickness, length) else Modifier.size(length, BarThickness)),
    ) {
        ElasticNavIndicator(
            selectedIndex = selectedIndex,
            vertical = vertical,
            modifier = if (vertical) {
                Modifier.padding(horizontal = BarInset).fillMaxWidth()
            } else {
                Modifier.padding(vertical = BarInset).fillMaxHeight()
            },
        )
        val items = @Composable {
            destinations.forEach { tab ->
                JobFlowBottomNavItem(
                    tab = tab,
                    selected = tab == selectedTab,
                    vertical = vertical,
                    onClick = { if (tab != selectedTab) onSelectTab(tab) },
                )
            }
        }
        if (vertical) {
            Column(Modifier.padding(vertical = BarInset).fillMaxWidth()) { items() }
        } else {
            Row(
                Modifier.padding(horizontal = BarInset).fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items()
            }
        }
    }
}

/** The droplet: its two ends chase the selected tab at different speeds, along x for the bar and y for the rail. */
@Composable
private fun ElasticNavIndicator(selectedIndex: Int, vertical: Boolean, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val itemPx = with(density) { ItemSize.toPx() }

    val targetStart = selectedIndex * itemPx + with(density) { BarInset.toPx() }
    val targetEnd = targetStart + itemPx

    val start = remember { Animatable(targetStart) }
    val end = remember { Animatable(targetEnd) }
    var previousIndex by remember { mutableStateOf(selectedIndex) }

    LaunchedEffect(selectedIndex, itemPx) {
        val forward = selectedIndex > previousIndex
        previousIndex = selectedIndex
        val leadEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
        val followEasing = FastOutSlowInEasing

        coroutineScope {
            launch {
                start.animateTo(
                    targetValue = targetStart,
                    animationSpec = tween(durationMillis = 350, easing = if (forward) followEasing else leadEasing),
                )
            }
            launch {
                end.animateTo(
                    targetValue = targetEnd,
                    animationSpec = tween(durationMillis = 350, easing = if (forward) leadEasing else followEasing),
                )
            }
        }
    }

    val extent = with(density) { (end.value - start.value).toDp() }
    Box(
        modifier =
        modifier
            .offset {
                val at = start.value.roundToInt()
                if (vertical) IntOffset(0, at) else IntOffset(at, 0)
            }
            .then(if (vertical) Modifier.height(extent) else Modifier.width(extent))
            .background(NavIndicator, CircleShape),
    )
}

@Composable
private fun JobFlowBottomNavItem(tab: TopLevelTab, selected: Boolean, vertical: Boolean, onClick: () -> Unit) {
    val tint by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
        animationSpec = tween(durationMillis = 260),
        label = "bottomNavIconTint",
    )
    // 56 along the pill and its full thickness across, so the touch target is at least 48 both ways.
    Box(
        modifier =
        (if (vertical) Modifier.height(ItemSize).fillMaxWidth() else Modifier.width(ItemSize).fillMaxHeight())
            .clickable(
                role = Role.Tab,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = stringResource(tab.label),
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Frosted, lens-distorted pill drawn from whatever the [backdrop] layer captured behind the bar. */
@Composable
private fun Modifier.glassBar(backdrop: Backdrop): Modifier {
    val density = LocalDensity.current
    val blurRadiusPx = with(density) { 16.dp.toPx() }
    val lensRadiusPx = with(density) { 16.dp.toPx() }
    val lensStrengthPx = with(density) { 32.dp.toPx() }
    return shadow(
        elevation = 20.dp,
        shape = CircleShape,
        ambientColor = Color(0x0D000000),
        spotColor = Color(0x1F000000),
    ).drawBackdrop(
        backdrop = backdrop,
        shape = { CircleShape },
        effects = {
            vibrancy()
            blur(blurRadiusPx)
            lens(lensRadiusPx, lensStrengthPx)
        },
        onDrawSurface = { drawRect(Color.White.copy(alpha = 0.5f)) },
    ).border(
        width = 1.dp,
        color = Color(0x2BFFFFFF), // Bezel gloss highlight
        shape = CircleShape,
    )
}
