package me.dthuy.jobflow.navigation

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class TabShellTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var selected: TopLevelTab? = null

    private fun show(showTabBar: Boolean = true) = compose.setContent {
        JobFlowTheme {
            TabShell(selectedTab = TopLevelTab.JOBS, showTabBar = showTabBar, onSelectTab = {
                selected = it
            }) { _, layer ->
                Box(Modifier.fillMaxSize().then(layer))
            }
        }
    }

    private fun tab(tab: TopLevelTab) = compose.onNodeWithContentDescription(context.getString(tab.label))

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `below 600 dp wide the tabs sit in a row at the bottom`() {
        show()
        val jobs = tab(TopLevelTab.JOBS).getUnclippedBoundsInRoot()
        val settings = tab(TopLevelTab.SETTINGS).getUnclippedBoundsInRoot()
        assertEquals(jobs.top, settings.top)
        assertTrue(jobs.left < settings.left)
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp")
    fun `from 600 dp wide the tabs stand in a column on the start edge`() {
        show()
        val jobs = tab(TopLevelTab.JOBS).getUnclippedBoundsInRoot()
        val settings = tab(TopLevelTab.SETTINGS).getUnclippedBoundsInRoot()
        assertEquals(jobs.left, settings.left)
        assertTrue(jobs.top < settings.top)
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp")
    fun `tapping a rail tab selects it`() {
        show()
        // On the start edge, so this is the rail's tab and not a bottom bar's.
        assertTrue(tab(TopLevelTab.SETTINGS).getUnclippedBoundsInRoot().left < NavigationRailSpace)
        tab(TopLevelTab.SETTINGS).performClick()
        assertEquals(TopLevelTab.SETTINGS, selected)
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp")
    fun `the rail hides under a full-screen task, like the bar`() {
        show(showTabBar = false)
        compose.mainClock.advanceTimeBy(1_000)
        tab(TopLevelTab.SETTINGS).assertDoesNotExist()
    }
}
