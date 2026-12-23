package me.dthuy.jobflow.ui.jobdetail

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.components.JobFlowSheetSurface
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The sheet's options, apart from the dialog a Robolectric test cannot show. */
@RunWith(RobolectricTestRunner::class)
class StatusSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val marked = mutableListOf<TrackerStatus?>()
    private var dismissed = 0

    private fun show(current: TrackerStatus?) = compose.setContent {
        JobFlowTheme { JobFlowSheetSurface("Status") { StatusOptions(current, { marked += it }, { dismissed++ }) } }
    }

    private val isRadio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun `each status is a radio button and the current one is selected`() {
        show(TrackerStatus.INTERVIEW)
        compose.onAllNodes(isRadio).assertCountEquals(4)
        compose.onNodeWithText("Interview").assertIsSelected()
    }

    @Test
    fun `a tap marks that status`() {
        show(null)
        compose.onNodeWithText("Rejected").performClick()
        assertEquals(listOf<TrackerStatus?>(TrackerStatus.REJECTED), marked)
    }

    @Test
    fun `a tap on the current status only dismisses`() {
        show(TrackerStatus.APPLIED)
        compose.onNodeWithText("Applied").performClick()
        assertEquals(emptyList<TrackerStatus?>(), marked)
        assertEquals(1, dismissed)
    }

    @Test
    fun `remove is offered only when marked`() {
        show(null)
        compose.onNodeWithText("Remove mark").assertDoesNotExist()
    }

    @Test
    fun `remove clears the mark`() {
        show(TrackerStatus.APPLIED)
        compose.onNodeWithText("Remove mark").performClick()
        assertEquals(listOf<TrackerStatus?>(null), marked)
    }
}
