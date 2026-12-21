package me.dthuy.jobflow.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.ui.feed.FeedContent
import me.dthuy.jobflow.ui.feed.FeedPhase
import me.dthuy.jobflow.ui.feed.FeedUiState
import me.dthuy.jobflow.ui.feed.sampleFeed
import me.dthuy.jobflow.ui.feed.sampleNow
import me.dthuy.jobflow.ui.feed.sampleSnapshot
import me.dthuy.jobflow.ui.feed.toFeedError
import me.dthuy.jobflow.ui.feed.toUiState
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Job feed in each state. A row that is being scored turns its orb forever, so the feed never goes idle: these
 * shots run on a test clock moved by hand, then captured.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class FeedScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun feed() = snap("feed", sampleFeed)

    @Test
    @Config(qualifiers = RobolectricDeviceQualifiers.MediumTablet)
    fun feed_tablet() = snap("feed_tablet", sampleFeed)

    // A small phone, less its system bars, with the system font at 130%: what the IDE preview does not show.
    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 1.3f)
    fun feed_small_large_font() = snap("feed_small_large_font", sampleFeed)

    @Test
    fun feed_offline() = snap("feed_offline", sampleSnapshot.copy(error = offline).toUiState(sampleNow))

    @Test
    fun feed_alerts_offer() = snap(
        "feed_alerts_offer",
        sampleSnapshot.copy(offerAlerts = true).toUiState(sampleNow),
        canAskAlerts = true,
    )

    @Test
    fun feed_updating() = snap("feed_updating", sampleSnapshot.copy(phase = FeedPhase.Matching).toUiState(sampleNow))

    @Test
    fun feed_loading() = snap("feed_loading", FeedUiState.Loading)

    @Test
    fun feed_matching() = snap("feed_matching", FeedUiState.Matching)

    @Test
    fun feed_empty() = snap("feed_empty", FeedUiState.Empty)

    @Test
    fun feed_error() = snap("feed_error", FeedUiState.Failed(offline.toFeedError()))

    private val offline = UiError(R.string.error_unreachable, ErrorAction.Retry)

    private fun snap(name: String, state: FeedUiState, canAskAlerts: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            JobFlowTheme {
                // Screens draw on the app's background, which the scaffold provides in the app.
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    FeedContent(state, PaddingValues(), {}, {}, {}, onEnableAlerts = if (canAskAlerts) ({}) else null)
                }
            }
        }
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS)
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    private companion object {
        const val SETTLE_MILLIS = 2_000L
    }
}
