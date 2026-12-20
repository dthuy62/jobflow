package me.dthuy.jobflow.screenshots

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import me.dthuy.jobflow.domain.preferences.PartKind
import me.dthuy.jobflow.ui.getstarted.GetStartedContent
import me.dthuy.jobflow.ui.getstarted.GetStartedState
import me.dthuy.jobflow.ui.getstarted.rememberSentenceState
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Get Started has a ring that turns forever beside a sendable sentence, so the screen never goes idle: these shots run
 * on a test clock moved by hand past every finite animation, then captured.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class GetStartedScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun get_started() = snap("get_started")

    @Test
    fun get_started_typing() = snap("get_started_typing", "Senior Android in Ho Chi Minh City, remote", PartKind.SALARY)

    @Test
    fun get_started_sending() = snap(
        "get_started_sending",
        "Nurse in Hanoi, no night shifts",
        state = GetStartedState(sending = true, considered = 1240, matched = 12),
    )

    // A small phone, less its system bars, with the system font at 130%: what the IDE preview does not show.
    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 1.3f)
    fun get_started_small_large_font() = snap("get_started_small_large_font")

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 1.3f)
    fun get_started_typing_small_large_font() =
        snap("get_started_typing_small_large_font", "Senior Android in Ho Chi Minh City, remote, from 40 million")

    private fun snap(
        name: String,
        text: String = "",
        options: PartKind? = null,
        state: GetStartedState = GetStartedState(),
    ) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            JobFlowTheme {
                val sentence = rememberSentenceState(text).also { it.showOptions(options) }
                GetStartedContent(state, {}, {}, {}, sentence = sentence)
            }
        }
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS)
        // The sentence's tint is drawn from the previous frame's text layout; a few more frames let it land.
        repeat(SETTLE_FRAMES) { compose.mainClock.advanceTimeByFrame() }
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    private companion object {
        const val SETTLE_MILLIS = 2_000L
        const val SETTLE_FRAMES = 3
    }
}
