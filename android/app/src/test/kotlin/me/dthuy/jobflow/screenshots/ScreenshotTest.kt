package me.dthuy.jobflow.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.ui.auth.AuthKind
import me.dthuy.jobflow.ui.auth.AuthState
import me.dthuy.jobflow.ui.auth.toUiError
import me.dthuy.jobflow.ui.catalog.CatalogScreen
import me.dthuy.jobflow.ui.health.HealthUiKind
import me.dthuy.jobflow.ui.health.HealthUiState
import me.dthuy.jobflow.ui.home.HomeContent
import me.dthuy.jobflow.ui.home.HomeState
import me.dthuy.jobflow.ui.theme.JobFlowTheme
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
    private val ready = HomeState(health = HealthUiState(kind = HealthUiKind.READY, databaseStatus = "ok"))

    @Test
    fun design_system() = snap("design_system") { CatalogScreen() }

    @Test
    fun home_ready() = snap("home_ready") { HomeContent(ready, PaddingValues(), {}, {}, {}) }

    @Test
    @Config(qualifiers = RobolectricDeviceQualifiers.MediumTablet)
    fun home_ready_tablet() = snap("home_ready_tablet") { HomeContent(ready, PaddingValues(), {}, {}, {}) }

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
