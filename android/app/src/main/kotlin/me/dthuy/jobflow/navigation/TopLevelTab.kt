package me.dthuy.jobflow.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.feed.FeedRoute
import me.dthuy.jobflow.ui.home.HomeRoute
import me.dthuy.jobflow.ui.inputs.InputsRoute
import me.dthuy.jobflow.ui.settings.SettingsRoute

enum class TopLevelTab(val route: NavKey, val icon: ImageVector, @param:StringRes val label: Int) {
    JOBS(FeedRoute, Icons.Default.Search, R.string.nav_jobs),
    HOME(HomeRoute, Icons.Default.Home, R.string.nav_home),
    INPUTS(InputsRoute, Icons.Default.Add, R.string.nav_inputs),
    SETTINGS(SettingsRoute, Icons.Default.Settings, R.string.nav_settings),
    ;

    companion object {
        /** The tab whose route is on top of [stack]; Jobs when the top is not a tab. */
        fun of(stack: List<NavKey>): TopLevelTab = entries.firstOrNull { it.route == stack.lastOrNull() } ?: JOBS
    }
}

/**
 * The back stack for a selected tab. Jobs, the tab the app opens on, always stays at the bottom, so back from any tab
 * returns to it and its ViewModel (with the loaded feed) lives while the app runs.
 */
fun topLevelStack(tab: NavKey): List<NavKey> = if (tab == FeedRoute) listOf(FeedRoute) else listOf(FeedRoute, tab)
