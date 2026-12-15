package me.dthuy.jobflow.ui.getstarted

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.preferences.PartKind
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Behaviour of the stateless screen and its sentence. The send ring turns forever, so the clock is moved by hand. */
@RunWith(RobolectricTestRunner::class)
class GetStartedContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val sent = mutableListOf<String>()
    private var uploads = 0
    private lateinit var sentence: SentenceState

    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun show(initial: String = "", state: GetStartedState = GetStartedState()) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            JobFlowTheme {
                sentence = rememberSentenceState(initial)
                GetStartedContent(state, onSend = {
                    sent += it
                }, onUploadCv = { uploads++ }, onSpeak = {}, sentence = sentence)
            }
        }
        settle()
    }

    private fun settle() = compose.mainClock.advanceTimeBy(SETTLE_MILLIS)

    @Test
    fun `send stays off until the sentence names a role`() {
        show("in Hanoi, remote")

        compose.onNodeWithContentDescription(text(R.string.get_started_send)).assertIsNotEnabled()
    }

    @Test
    fun `sending hands over the sentence as written`() {
        show()
        compose.onNodeWithContentDescription(text(R.string.get_started_field)).performTextInput("Nurse in Hanoi ")
        settle()

        compose.onNodeWithContentDescription(text(R.string.get_started_send)).assertIsEnabled().performClick()

        assertEquals(listOf("Nurse in Hanoi"), sent)
    }

    @Test
    fun `a sample fills the sentence`() {
        show()
        val sample = context.resources.getStringArray(R.array.get_started_samples).last()

        compose.onNodeWithText(text(R.string.get_started_sample, sample)).performClick()

        assertEquals(sample, sentence.text.text.toString())
    }

    @Test
    fun `a missing part offers options that one tap appends`() {
        show("Nurse in Hanoi")
        val salary = text(R.string.get_started_part_salary)

        compose.onNodeWithContentDescription(text(R.string.get_started_add_part_label, salary)).performClick()
        settle()
        compose.onNodeWithText("from 30 million").performClick()
        settle()

        assertEquals("Nurse in Hanoi, from 30 million", sentence.text.text.toString())
        assertEquals("from 30 million", sentence.parsed.valueOf(PartKind.SALARY))
    }

    @Test
    fun `uploading a CV is one tap from the empty screen`() {
        show()

        compose.onNodeWithText(text(R.string.get_started_upload_cv)).performClick()

        assertEquals(1, uploads)
    }

    private companion object {
        const val SETTLE_MILLIS = 2_000L
    }
}
