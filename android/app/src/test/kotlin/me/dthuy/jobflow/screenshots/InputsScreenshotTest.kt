package me.dthuy.jobflow.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.ui.inputs.CvCard
import me.dthuy.jobflow.ui.inputs.CvContent
import me.dthuy.jobflow.ui.inputs.CvReviewContent
import me.dthuy.jobflow.ui.inputs.CvReviewStatus
import me.dthuy.jobflow.ui.inputs.CvReviewUiState
import me.dthuy.jobflow.ui.inputs.CvUiState
import me.dthuy.jobflow.ui.inputs.InputsContent
import me.dthuy.jobflow.ui.inputs.SAMPLE_CV_TEXT
import me.dthuy.jobflow.ui.inputs.sampleCv
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The CV card's states. The saved one is in every `sizes/<size>_inputs.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class InputsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun inputs_cv_empty() = snap("inputs_cv_empty") {
        InputsContent(CvUiState(CvContent.Empty), PaddingValues(), {}, {}, {}, {})
    }

    @Test
    fun inputs_cv_states() = snap("inputs_cv_states") {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val scan = DataSourceError.ApiRejected(ApiErrorCode.CV_UNREADABLE)
            CvCard(CvUiState(CvContent.Empty, importError = scan), {}, {}, {}, {})
            CvCard(CvUiState(CvContent.Reading), {}, {}, {}, {})
            CvCard(CvUiState(CvContent.Draft(words = 412)), {}, {}, {}, {})
            CvCard(CvUiState(CvContent.Unavailable(DataSourceError.NetworkUnavailable)), {}, {}, {}, {})
        }
    }

    /** A failure that was not the file's offers the same file again; the scan above does not. */
    @Test
    fun inputs_cv_retry() = snap("inputs_cv_retry") {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val busy = DataSourceError.ApiRejected(ApiErrorCode.RATE_LIMITED)
            CvCard(CvUiState(CvContent.Empty, importError = DataSourceError.NetworkUnavailable), {}, {}, {}, {})
            CvCard(CvUiState(sampleCv.content, importError = busy), {}, {}, {}, {})
        }
    }

    @Test
    fun inputs_cv_review() = snap("inputs_cv_review") {
        val offline = CvReviewStatus.Ready(saveError = DataSourceError.NetworkUnavailable)
        CvReviewContent(CvReviewUiState(offline, unsaved = true), TextFieldState(SAMPLE_CV_TEXT), {}, {}, {}, {})
    }

    private fun snap(name: String, content: @Composable () -> Unit) {
        // The orb turns forever while a PDF is read, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            JobFlowTheme {
                // Screens draw on the app's background, which the scaffold provides in the app.
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
            }
        }
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS)
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    private companion object {
        const val SETTLE_MILLIS = 2_000L
    }
}
