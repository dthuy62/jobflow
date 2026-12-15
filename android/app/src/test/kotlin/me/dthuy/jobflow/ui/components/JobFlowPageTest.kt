package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The large title scrolls with the content: a page that fits stays put, a long one scrolls title and all. */
@RunWith(RobolectricTestRunner::class)
class JobFlowPageTest {
    @get:Rule
    val compose = createComposeRule()

    private fun page(contentHeight: Int) = compose.setContent {
        JobFlowTheme {
            JobFlowPage(title = "Title", contentPadding = PaddingValues(0.dp), modifier = Modifier.testTag(PAGE)) {
                Text("First", Modifier.testTag(FIRST))
                Text("Body", Modifier.height(contentHeight.dp))
            }
        }
    }

    private fun firstTop() = compose.onNodeWithTag(FIRST).getBoundsInRoot().top

    private fun swipeUp() {
        compose.onNodeWithTag(PAGE).performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    @Test
    fun `a page that fits stays put when swiped up`() {
        page(contentHeight = 40)
        val before = firstTop()

        swipeUp()

        assertEquals(before, firstTop())
    }

    @Test
    fun `a long page scrolls its title away with the content`() {
        page(contentHeight = 3000)
        val before = firstTop()

        swipeUp()

        assertTrue(firstTop() < before)
    }

    private companion object {
        const val PAGE = "page"
        const val FIRST = "first"
    }
}
