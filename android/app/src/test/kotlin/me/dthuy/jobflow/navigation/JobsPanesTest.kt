package me.dthuy.jobflow.navigation

import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.LocalListDetailSceneScope
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import me.dthuy.jobflow.ui.feed.FeedRoute
import me.dthuy.jobflow.ui.jobdetail.JobDetailRoute
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Jobs tab's pane rule ([jobsPaneDirective]) with the routes' pane roles, over stand-in screens. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@RunWith(RobolectricTestRunner::class)
class JobsPanesTest {
    @get:Rule
    val compose = createComposeRule()

    private val backStack = mutableStateListOf<NavKey>(FeedRoute, JobDetailRoute("7"))
    private var twoPanes: Boolean? = null

    private fun show() = compose.setContent {
        JobFlowTheme {
            val directive = jobsPaneDirective()
            twoPanes = directive.showsTwoPanes
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeLastOrNull() },
                sceneStrategies = listOf(rememberListDetailSceneStrategy(directive = directive)),
                entryProvider = entryProvider {
                    entry<FeedRoute>(
                        metadata = ListDetailSceneStrategy.listPane(detailPlaceholder = {
                            Text("nothing chosen")
                        }),
                    ) {
                        Text("the list")
                    }
                    entry<JobDetailRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        Text(
                            if (LocalListDetailSceneScope.current !=
                                null
                            ) {
                                "job ${it.jobId} beside"
                            } else {
                                "job ${it.jobId} alone"
                            },
                        )
                    }
                },
            )
        }
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun `on a phone the detail covers the list and back returns to it`() {
        show()
        assertEquals(false, twoPanes)
        compose.onNodeWithText("job 7 alone").assertIsDisplayed()
        compose.onNodeWithText("the list").assertDoesNotExist()
        compose.runOnUiThread { backStack.removeLastOrNull() }
        compose.onNodeWithText("the list").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w802dp-h802dp")
    fun `from 600 dp wide the detail sits beside the list, and the placeholder when no job is chosen`() {
        show()
        assertEquals(true, twoPanes)
        compose.onNodeWithText("the list").assertIsDisplayed()
        compose.onNodeWithText("job 7 beside").assertIsDisplayed()
        compose.runOnUiThread { backStack.removeLastOrNull() }
        compose.onNodeWithText("the list").assertIsDisplayed()
        compose.onNodeWithText("nothing chosen").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w600dp-h900dp")
    fun `two panes start at exactly 600 dp`() {
        show()
        assertEquals(true, twoPanes)
        compose.onNodeWithText("job 7 beside").assertIsDisplayed()
    }
}
