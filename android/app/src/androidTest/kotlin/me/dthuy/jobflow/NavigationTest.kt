package me.dthuy.jobflow

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Rule
import org.junit.Test

/** End to end on a device: the real Activity, Hilt graph and Navigation 3 back stack. */
@HiltAndroidTest
class NavigationTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    @Test
    fun bottom_bar_switches_between_tracker_and_settings() {
        composeRule.onNodeWithContentDescription(string(R.string.nav_settings)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_title)).assertExists()

        composeRule.onNodeWithContentDescription(string(R.string.nav_tracker)).performClick()
        composeRule.onNodeWithText(string(R.string.tracker_title)).assertExists()
    }
}
