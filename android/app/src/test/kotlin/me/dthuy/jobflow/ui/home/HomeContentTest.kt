package me.dthuy.jobflow.ui.home

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Navigation starts in the UI (ADR 18), so it is tested here rather than in the ViewModel. */
@RunWith(RobolectricTestRunner::class)
class HomeContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `open inputs calls the navigation callback without an intent`() {
        var opened = 0
        val intents = mutableListOf<HomeIntent>()
        compose.setContent {
            JobFlowTheme {
                HomeContent(
                    state = HomeState(),
                    contentPadding = PaddingValues(),
                    onIntent = { intents += it },
                    onOpenSettings = {},
                    onOpenInputs = { opened++ },
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.home_open_inputs)).performScrollTo().performClick()

        assertEquals(1, opened)
        assertEquals(emptyList<HomeIntent>(), intents)
    }
}
