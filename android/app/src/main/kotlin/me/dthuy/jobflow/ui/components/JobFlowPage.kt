package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.adaptiveContentWidth

/**
 * A top-level tab page: a medium title that collapses into a pinned bar as the content scrolls, as Material 3 apps do,
 * so content never slides under the status bar. [contentPadding] comes from the app scaffold and keeps the last card
 * clear of the floating navigation bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobFlowPage(
    title: String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    val scrollState = rememberScrollState()
    val barState = rememberTopAppBarState()
    // Collapse only when there is something to scroll: a page that fits would otherwise jump its cards for nothing.
    // A collapsed bar may have made the page fit, so it can still expand.
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = barState,
        canScroll = { scrollState.maxValue > 0 || barState.collapsedFraction > 0f },
    )
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        // The app scaffold's background and blooms show through; only the collapsed bar gets a container.
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            MediumTopAppBar(
                title = { Text(title) },
                scrollBehavior = scrollBehavior,
                // The bar blends between these two as it collapses. Both are the same color so only alpha changes:
                // from Color.Transparent (black at alpha 0) the blend passes through a grey band.
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0f),
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { barPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .adaptiveContentWidth()
                .padding(
                    start = contentPadding.calculateStartPadding(layoutDirection) + Spacing.md,
                    top = barPadding.calculateTopPadding(),
                    end = contentPadding.calculateEndPadding(layoutDirection) + Spacing.md,
                ),
            verticalArrangement = Arrangement.spacedBy(Spacing.ms),
        ) {
            content()
            Spacer(Modifier.height(contentPadding.calculateBottomPadding() + Spacing.md))
        }
    }
}
