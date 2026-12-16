package me.dthuy.jobflow.navigation

import me.dthuy.jobflow.ui.feed.FeedRoute
import me.dthuy.jobflow.ui.home.HomeRoute
import me.dthuy.jobflow.ui.inputs.InputsRoute
import me.dthuy.jobflow.ui.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class TopLevelTabsTest {
    @Test
    fun `jobs tab is the whole stack`() {
        assertEquals(listOf(FeedRoute), topLevelStack(FeedRoute))
    }

    @Test
    fun `other tabs sit on top of jobs`() {
        assertEquals(listOf(FeedRoute, HomeRoute), topLevelStack(HomeRoute))
        assertEquals(listOf(FeedRoute, InputsRoute), topLevelStack(InputsRoute))
        assertEquals(listOf(FeedRoute, SettingsRoute), topLevelStack(SettingsRoute))
    }

    @Test
    fun `selected tab follows the top of the stack`() {
        assertEquals(TopLevelTab.SETTINGS, TopLevelTab.of(topLevelStack(SettingsRoute)))
        assertEquals(TopLevelTab.HOME, TopLevelTab.of(topLevelStack(HomeRoute)))
        assertEquals(TopLevelTab.JOBS, TopLevelTab.of(topLevelStack(FeedRoute)))
    }
}
