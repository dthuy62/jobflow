package me.dthuy.jobflow.ui.inputs

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.domain.model.CV_MARKDOWN_MAX_CHARS
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the CV card and the review screen offer in the states where text could be lost or the user be stuck. */
@RunWith(RobolectricTestRunner::class)
class CvContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val unavailable = CvContent.Unavailable(DataSourceError.ApiRejected(ApiErrorCode.UNAVAILABLE))

    @Test
    fun `an unsaved draft offers no Replace, which would overwrite it without asking`() {
        card(CvUiState(CvContent.Draft(words = 3)))

        compose.onNodeWithText("Review and save").assertExists()
        compose.onNodeWithText("Replace").assertDoesNotExist()
    }

    @Test
    fun `a CV that cannot be loaded can still be replaced`() {
        var picks = 0
        card(CvUiState(unavailable), onChoosePdf = { picks++ })

        compose.onNodeWithText("Choose a PDF").performClick()

        assertEquals(1, picks)
    }

    @Test
    fun `a pick that failed while the CV could not be loaded says why`() {
        card(CvUiState(unavailable, importError = DataSourceError.ApiRejected(ApiErrorCode.CV_UNREADABLE)))

        compose.onNodeWithText("Use a text PDF. A scan or a photo has no text to read.").assertExists()
    }

    @Test
    fun `discarding asks first, and only a yes discards`() {
        var discards = 0
        review(TextFieldState("Edited"), unsaved = true, onDiscard = { discards++ })

        compose.onNodeWithText("Discard changes").performClick()
        assertEquals(0, discards)
        compose.onNodeWithText("Keep editing").performClick()
        assertEquals(0, discards)

        compose.onNodeWithText("Discard changes").performClick()
        compose.onNodeWithText("Discard").performClick()
        assertEquals(1, discards)
    }

    @Test
    fun `text with nothing to discard offers no discard`() {
        review(TextFieldState("Saved text"), unsaved = false)

        compose.onNodeWithText("Discard changes").assertDoesNotExist()
    }

    @Test
    fun `the text cannot grow past the contract's limit`() {
        // Lines, as a CV has: one paragraph this long would take the test's time to lay out.
        val text = TextFieldState("x".repeat(99).plus("\n").repeat(CV_MARKDOWN_MAX_CHARS / 100))
        review(text, unsaved = true)
        assertEquals(CV_MARKDOWN_MAX_CHARS, text.text.length)

        compose.onNodeWithContentDescription("CV text").performTextInput("y")

        assertEquals(CV_MARKDOWN_MAX_CHARS, text.text.length)
    }

    private fun card(state: CvUiState, onChoosePdf: () -> Unit = {}) =
        compose.setContent { JobFlowTheme { CvCard(state, onChoosePdf, {}, {}, {}) } }

    private fun review(text: TextFieldState, unsaved: Boolean, onDiscard: () -> Unit = {}) = compose.setContent {
        JobFlowTheme {
            CvReviewContent(CvReviewUiState(CvReviewStatus.Ready(), unsaved), text, {}, onDiscard, {}, {})
        }
    }
}
