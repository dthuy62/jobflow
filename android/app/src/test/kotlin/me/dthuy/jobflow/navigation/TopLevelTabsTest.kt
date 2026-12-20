package me.dthuy.jobflow.navigation

import me.dthuy.jobflow.ui.feed.FeedRoute
import me.dthuy.jobflow.ui.getstarted.EditPreferencesRoute
import me.dthuy.jobflow.ui.home.HomeRoute
import me.dthuy.jobflow.ui.inputs.InputsRoute
import me.dthuy.jobflow.ui.jobdetail.JobDetailRoute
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

    @Test
    fun `a screen opened from a tab hides the bar but keeps that tab selected`() {
        val stack = topLevelStack(SettingsRoute) + EditPreferencesRoute
        assertEquals(false, TopLevelTab.isTabOnTop(stack))
        assertEquals(true, TopLevelTab.isTabOnTop(topLevelStack(SettingsRoute)))
        assertEquals(TopLevelTab.SETTINGS, TopLevelTab.of(stack))
    }

    @Test
    fun `a job's detail covers the jobs tab on one pane, and sits beside it on two`() {
        val stack = topLevelStack(FeedRoute) + JobDetailRoute("7")
        assertEquals(false, TopLevelTab.isTabOnTop(stack))
        assertEquals(true, TopLevelTab.isTabOnTop(stack, detailBeside = true))
        assertEquals(TopLevelTab.JOBS, TopLevelTab.of(stack))
        // Two panes change nothing for a full-screen task.
        assertEquals(
            false,
            TopLevelTab.isTabOnTop(topLevelStack(SettingsRoute) + EditPreferencesRoute, detailBeside = true),
        )
    }
}
