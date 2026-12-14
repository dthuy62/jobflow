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
import me.dthuy.jobflow.ui.catalog.CatalogScreen
import me.dthuy.jobflow.ui.health.HealthUiKind
import me.dthuy.jobflow.ui.health.HealthUiState
import me.dthuy.jobflow.ui.home.HomeContent
import me.dthuy.jobflow.ui.home.HomeState
import me.dthuy.jobflow.ui.theme.JobFlowTheme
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

    private fun snap(name: String, content: @Composable () -> Unit) =
        captureRoboImage("src/test/screenshots/$name.png") {
            JobFlowTheme {
                // Screens draw on the app's background, which the scaffold provides in the app.
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
            }
        }
}
