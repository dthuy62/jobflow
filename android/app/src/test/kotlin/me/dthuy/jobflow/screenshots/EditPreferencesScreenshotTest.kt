package me.dthuy.jobflow.screenshots

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import me.dthuy.jobflow.ui.getstarted.EditPreferencesContent
import me.dthuy.jobflow.ui.getstarted.EditPreferencesState
import me.dthuy.jobflow.ui.getstarted.EditPreferencesStatus
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Kept apart from Get Started's shots: sharing their class nudged their text rendering by a sub-pixel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class EditPreferencesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    // The editor: the same composer, filled with last time's sentence, under a close button.
    @Test
    fun edit_preferences() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            JobFlowTheme {
                EditPreferencesContent(
                    state = EditPreferencesState(
                        EditPreferencesStatus.Ready("Senior Android in Ho Chi Minh City, remote"),
                    ),
                    onSave = {},
                    onRetry = {},
                    onClose = {},
                )
            }
        }
        compose.mainClock.advanceTimeBy(2_000L)
        // The sentence's tint is drawn from the previous frame's text layout; a few more frames let it land.
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.onRoot().captureRoboImage("src/test/screenshots/edit_preferences.png")
    }
}
