package me.dthuy.jobflow.navigation

import androidx.navigation3.runtime.NavKey
import me.dthuy.jobflow.ui.feed.FeedRoute
import me.dthuy.jobflow.ui.getstarted.EditPreferencesRoute
import me.dthuy.jobflow.ui.inputs.InputsRoute
import me.dthuy.jobflow.ui.jobdetail.JobDetailRoute
import me.dthuy.jobflow.ui.settings.SettingsRoute
import me.dthuy.jobflow.ui.tracker.TrackerRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class TopLevelTabsTest {
    @Test
    fun `jobs tab is the whole stack`() {
        assertEquals(listOf(FeedRoute), topLevelStack(FeedRoute))
    }

    @Test
    fun `other tabs sit on top of jobs`() {
        assertEquals(listOf(FeedRoute, TrackerRoute), topLevelStack(TrackerRoute))
        assertEquals(listOf(FeedRoute, InputsRoute), topLevelStack(InputsRoute))
        assertEquals(listOf(FeedRoute, SettingsRoute), topLevelStack(SettingsRoute))
    }

    @Test
    fun `selected tab follows the top of the stack`() {
        assertEquals(TopLevelTab.SETTINGS, TopLevelTab.of(topLevelStack(SettingsRoute)))
        assertEquals(TopLevelTab.TRACKER, TopLevelTab.of(topLevelStack(TrackerRoute)))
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
        // The same for a job opened from the Tracker list, which stays the selected tab.
        val fromTracker = topLevelStack(TrackerRoute) + JobDetailRoute("7")
        assertEquals(true, TopLevelTab.isTabOnTop(fromTracker, detailBeside = true))
        assertEquals(TopLevelTab.TRACKER, TopLevelTab.of(fromTracker))
        // Two panes change nothing for a full-screen task.
        assertEquals(
            false,
            TopLevelTab.isTabOnTop(topLevelStack(SettingsRoute) + EditPreferencesRoute, detailBeside = true),
        )
    }

    @Test
    fun `with two panes the first job fills the pane beside a bare list`() {
        val stack = mutableListOf<NavKey>(FeedRoute)
        assertEquals("1", stack.fillDetailPane(twoPanes = true, firstJob = "1", opened = null))
        assertEquals(listOf(FeedRoute, JobDetailRoute("1")), stack)
        // Nothing opens on one pane, with no job, or over another screen.
        assertEquals(
            null,
            mutableListOf<NavKey>(FeedRoute).fillDetailPane(twoPanes = false, firstJob = "1", opened = null),
        )
        assertEquals(
            null,
            mutableListOf<NavKey>(FeedRoute).fillDetailPane(twoPanes = true, firstJob = null, opened = null),
        )
        val editing = mutableListOf(FeedRoute, EditPreferencesRoute)
        editing.fillDetailPane(twoPanes = true, firstJob = "1", opened = null)
        assertEquals(listOf(FeedRoute, EditPreferencesRoute), editing)
    }

    @Test
    fun `a job that opened by itself leaves when the window drops to one pane, a chosen job stays`() {
        val auto = mutableListOf(FeedRoute, JobDetailRoute("1"))
        assertEquals(null, auto.fillDetailPane(twoPanes = false, firstJob = "1", opened = "1"))
        assertEquals(listOf<NavKey>(FeedRoute), auto)
        val chosen = mutableListOf(FeedRoute, JobDetailRoute("2"))
        chosen.fillDetailPane(twoPanes = false, firstJob = "1", opened = "1")
        assertEquals(listOf(FeedRoute, JobDetailRoute("2")), chosen)
    }

    @Test
    fun `a job opened from Tracker stays on one pane even when the Jobs tab had opened it by itself`() {
        val stack = mutableListOf<NavKey>(FeedRoute)
        var opened = stack.fillDetailPane(twoPanes = true, firstJob = "A", opened = null)
        stack.clear()
        stack.addAll(topLevelStack(TrackerRoute))
        opened = stack.fillDetailPane(twoPanes = true, firstJob = "A", opened = opened)
        opened = stack.fillDetailPane(twoPanes = false, firstJob = "A", opened = opened)
        stack.add(JobDetailRoute("A"))
        stack.fillDetailPane(twoPanes = false, firstJob = "A", opened = opened)
        assertEquals(listOf(FeedRoute, TrackerRoute, JobDetailRoute("A")), stack)
    }

    @Test
    fun `a job chosen again after the one that opened by itself left stays on one pane`() {
        val stack = mutableListOf<NavKey>(FeedRoute)
        var opened = stack.fillDetailPane(twoPanes = true, firstJob = "A", opened = null)
        stack.removeLastOrNull()
        opened = stack.fillDetailPane(twoPanes = false, firstJob = "A", opened = opened)
        stack.add(JobDetailRoute("A"))
        stack.fillDetailPane(twoPanes = false, firstJob = "A", opened = opened)
        assertEquals(listOf(FeedRoute, JobDetailRoute("A")), stack)
    }

    @Test
    fun `the job that opened by itself, then tapped in the list, stays on one pane`() {
        val stack = mutableListOf<NavKey>(FeedRoute)
        var opened = stack.fillDetailPane(twoPanes = true, firstJob = "A", opened = null)
        // An equal route replaces the top, so only openJob can tell the pane the user chose it.
        opened = stack.openJob("A")
        opened = stack.fillDetailPane(twoPanes = true, firstJob = "A", opened = opened)
        stack.fillDetailPane(twoPanes = false, firstJob = "A", opened = opened)
        assertEquals(listOf(FeedRoute, JobDetailRoute("A")), stack)
    }
}
