package me.dthuy.jobflow.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.collections.immutable.persistentListOf
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.auth.AuthKind
import me.dthuy.jobflow.ui.auth.AuthState
import me.dthuy.jobflow.ui.auth.toUiError
import me.dthuy.jobflow.ui.catalog.CatalogScreen
import me.dthuy.jobflow.ui.components.JobFlowSheetSurface
import me.dthuy.jobflow.ui.jobdetail.JobDetailContent
import me.dthuy.jobflow.ui.jobdetail.StatusOptions
import me.dthuy.jobflow.ui.jobdetail.sampleJobDetail
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.tracker.TrackerContent
import me.dthuy.jobflow.ui.tracker.TrackerUiState
import me.dthuy.jobflow.ui.tracker.sampleTracker
import me.dthuy.jobflow.ui.welcome.WelcomeContent
import me.dthuy.jobflow.ui.welcome.rememberWelcomeState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshot baselines of stateless screens, in `app/src/test/screenshots/`. After an intended UI change,
 * `./gradlew recordRoborazziDevDebug` rewrites them; `verifyRoborazziDevDebug` fails on any difference.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class ScreenshotTest {
    @Test
    fun design_system() = snap("design_system") { CatalogScreen() }

    @Test
    fun tracker() = snap("tracker") { TrackerContent(sampleTracker, PaddingValues(), {}, {}) }

    @Test
    fun tracker_all() = snap("tracker_all") {
        TrackerContent(sampleTracker.copy(showAll = true), PaddingValues(), {}, {})
    }

    @Test
    fun tracker_closed_only() = snap("tracker_closed_only") {
        TrackerContent(sampleTracker.copy(jobs = sampleTracker.jobs.subList(2, 4)), PaddingValues(), {}, {})
    }

    @Test
    fun tracker_filtered() = snap("tracker_filtered") {
        TrackerContent(
            sampleTracker.copy(showAll = true, filter = TrackerStatus.APPLIED, jobs = sampleTracker.jobs.subList(1, 2)),
            PaddingValues(),
            {},
            {},
        )
    }

    @Test
    fun tracker_empty() = snap("tracker_empty") {
        TrackerContent(TrackerUiState(loading = false), PaddingValues(), {}, {})
    }

    @Test
    fun tracker_empty_filter() = snap("tracker_empty_filter") {
        TrackerContent(
            sampleTracker.copy(
                showAll = true,
                filter = TrackerStatus.REJECTED,
                jobs = persistentListOf(),
            ),
            PaddingValues(),
            {
            },
            {},
        )
    }

    @Test
    fun job_detail_marked() = snap("job_detail_marked") {
        JobDetailContent(
            sampleJobDetail.copy(status = TrackerStatus.APPLIED),
            PaddingValues(),
            onBack = {},
            onOpenPosting = {},
            onRetry = {},
            onOpenStatus = {},
            onDismissStatus = {},
            onMark = {},
            onErrorShown = {},
        )
    }

    // A Robolectric screenshot does not draw the sheet's dialog, so this draws its card as the sheet does.
    @Test
    fun job_detail_status_sheet() = snap("job_detail_status_sheet") {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim), Alignment.BottomCenter) {
            JobFlowSheetSurface(title = "Status") { StatusOptions(TrackerStatus.APPLIED, {}, {}) }
        }
    }

    @Test
    fun welcome() = snap("welcome") { Welcome(newInstall, expanded = false) }

    @Test
    fun welcome_open() = snap("welcome_open") { Welcome(newInstall, expanded = true) }

    @Test
    fun welcome_open_google_only_error() = snap("welcome_open_google_only_error") {
        Welcome(newInstall.copy(canContinueAsGuest = false, error = AuthError.Network.toUiError()), expanded = true)
    }

    // With a guest button the Google one is lifted while drawing; the snackbar must still clear it.
    @Test
    fun welcome_open_error() = snap("welcome_open_error") {
        Welcome(newInstall.copy(error = AuthError.Network.toUiError()), expanded = true)
    }

    @Test
    @Config(qualifiers = RobolectricDeviceQualifiers.MediumTablet)
    fun welcome_open_tablet() = snap("welcome_open_tablet") { Welcome(newInstall, expanded = true) }

    // A small phone with the system font at 130%: what the IDE preview does not show. Robolectric draws no system
    // bars, so the height is a 740 dp screen less its status and navigation bars.
    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 1.3f)
    fun welcome_small_large_font() = snap("welcome_small_large_font") { Welcome(newInstall, expanded = false) }

    private val newInstall = AuthState(kind = AuthKind.SIGNED_OUT, canSignIn = true, canContinueAsGuest = true)

    @Composable
    private fun Welcome(state: AuthState, expanded: Boolean) =
        WelcomeContent(state, {}, {}, welcome = rememberWelcomeState(expanded = expanded, autoAdvance = false))

    private fun snap(name: String, content: @Composable () -> Unit) =
        captureRoboImage("src/test/screenshots/$name.png") {
            JobFlowTheme {
                // Screens draw on the app's background, which the scaffold provides in the app.
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
            }
        }
}
