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

/** Navigation starts in the UI (ADR 18); Home has no ViewModel, so this is all there is to test. */
@RunWith(RobolectricTestRunner::class)
class HomeContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `open inputs calls the navigation callback`() {
        var opened = 0
        compose.setContent {
            JobFlowTheme { HomeContent(contentPadding = PaddingValues(), onOpenInputs = { opened++ }) }
        }

        compose.onNodeWithText(context.getString(R.string.home_open_inputs)).performScrollTo().performClick()

        assertEquals(1, opened)
    }
}
