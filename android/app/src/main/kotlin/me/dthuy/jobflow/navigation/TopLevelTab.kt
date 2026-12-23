package me.dthuy.jobflow.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.feed.FeedRoute
import me.dthuy.jobflow.ui.inputs.InputsRoute
import me.dthuy.jobflow.ui.jobdetail.JobDetailRoute
import me.dthuy.jobflow.ui.settings.SettingsRoute
import me.dthuy.jobflow.ui.tracker.TrackerRoute

enum class TopLevelTab(val route: NavKey, val icon: ImageVector, @param:StringRes val label: Int) {
    JOBS(FeedRoute, Icons.Default.Search, R.string.nav_jobs),
    TRACKER(TrackerRoute, Icons.Default.CheckCircle, R.string.nav_tracker),
    INPUTS(InputsRoute, Icons.Default.Add, R.string.nav_inputs),
    SETTINGS(SettingsRoute, Icons.Default.Settings, R.string.nav_settings),
    ;

    companion object {
        /** The tab the user is in: the topmost tab on [stack], so a screen opened from Settings still belongs to it. */
        fun of(stack: List<NavKey>): TopLevelTab = stack.asReversed().firstNotNullOfOrNull(::tabFor) ?: JOBS

        /**
         * False while a screen opened from a tab, such as the preferences editor, covers it. A job's detail covers
         * the Jobs tab on one pane; with [detailBeside], it sits next to the list and covers nothing.
         */
        fun isTabOnTop(stack: List<NavKey>, detailBeside: Boolean = false): Boolean {
            val top = if (detailBeside && stack.lastOrNull() is JobDetailRoute) stack.dropLast(1) else stack
            return top.lastOrNull()?.let(::tabFor) != null
        }

        private fun tabFor(route: NavKey): TopLevelTab? = entries.firstOrNull { it.route == route }
    }
}

/**
 * The back stack for a selected tab. Jobs, the tab the app opens on, always stays at the bottom, so back from any tab
 * returns to it and its ViewModel (with the loaded feed) lives while the app runs.
 */
fun topLevelStack(tab: NavKey): List<NavKey> = if (tab == FeedRoute) listOf(FeedRoute) else listOf(FeedRoute, tab)
