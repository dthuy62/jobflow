package me.dthuy.jobflow.screenshots

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.navigation.TabShell
import me.dthuy.jobflow.navigation.TopLevelTab
import me.dthuy.jobflow.navigation.jobsPaneDirective
import me.dthuy.jobflow.ui.auth.AuthState
import me.dthuy.jobflow.ui.feed.FeedContent
import me.dthuy.jobflow.ui.feed.FeedRoute
import me.dthuy.jobflow.ui.feed.sampleFeed
import me.dthuy.jobflow.ui.inputs.InputsContent
import me.dthuy.jobflow.ui.inputs.sampleCv
import me.dthuy.jobflow.ui.jobdetail.JobDetailContent
import me.dthuy.jobflow.ui.jobdetail.JobDetailRoute
import me.dthuy.jobflow.ui.jobdetail.sampleJobDetail
import me.dthuy.jobflow.ui.settings.SettingsContent
import me.dthuy.jobflow.ui.settings.SettingsUiState
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.tracker.TrackerContent
import me.dthuy.jobflow.ui.tracker.sampleTracker
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every tab, with its tab bar, at the window sizes the adaptive UI design checks
 * (`docs/superpowers/specs/2026-12-20-android-adaptive-ui-design.md`). Robolectric draws no system bars, so a size is
 * the window the app gets. Images go to `src/test/screenshots/sizes/<size>_<tab>.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WindowSizesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    /** The stress case: a small phone less its system bars. */
    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun phone_small() = snapTabs("phone_small")

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 2.0f)
    fun phone_small_font_200() = snapTabs("phone_small_font_200")

    /** Pixel 8. */
    @Test
    @Config(qualifiers = "w412dp-h915dp-420dpi")
    fun phone() = snapTabs("phone")

    /** A phone in landscape: compact height, where the Jobs hero becomes a row. */
    @Test
    @Config(qualifiers = "w800dp-h360dp-420dpi")
    fun phone_landscape() = snapTabs("phone_landscape")

    /** An open foldable, 1:1. */
    @Test
    @Config(qualifiers = "w802dp-h802dp-420dpi")
    fun foldable_open() = snapTabs("foldable_open")

    /** An open foldable at 4:3, or a small tablet in landscape. */
    @Test
    @Config(qualifiers = "w1024dp-h768dp-xhdpi")
    fun foldable_landscape() = snapTabs("foldable_landscape")

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_landscape() = snapTabs("tablet_landscape")

    private fun snapTabs(size: String) {
        var tab by mutableStateOf(TopLevelTab.JOBS)
        // A row being scored animates forever, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            JobFlowTheme {
                TabShell(selectedTab = tab, showTabBar = true, onSelectTab = {}) { padding, layer ->
                    when (tab) {
                        TopLevelTab.JOBS -> FeedContent(sampleFeed, padding, {}, {}, {}, modifier = layer)
                        TopLevelTab.TRACKER -> TrackerContent(sampleTracker, padding, {}, {}, modifier = layer)
                        TopLevelTab.INPUTS -> InputsContent(sampleCv, padding, {}, {}, {}, {}, modifier = layer)
                        TopLevelTab.SETTINGS -> SettingsContent(
                            state = SettingsUiState(),
                            auth = AuthState(),
                            contentPadding = padding,
                            onEditPreferences = {},
                            onCheckAgain = {},
                            onAuthIntent = {},
                            requestGoogleToken = { Either.Right(null) },
                            modifier = layer,
                        )
                    }
                }
            }
        }
        TopLevelTab.entries.forEach {
            tab = it
            // With the clock held, a state write from the test thread reaches the composition only once applied
            // and a frame runs; without both, the previous tab would be captured again.
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(SETTLE_MILLIS)
            compose.onRoot().captureRoboImage(
                "src/test/screenshots/sizes/${size}_${it.name.lowercase()}.png",
                ACROSS_MACHINES,
            )
        }
    }

    /** The job detail alone, as a phone shows it, and beside the Jobs list, as a window from 600 dp wide does. */
    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun phone_small_job_detail() = snapJobDetail("phone_small", beside = false)

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 2.0f)
    fun phone_small_font_200_job_detail() = snapJobDetail("phone_small_font_200", beside = false)

    @Test
    @Config(qualifiers = "w412dp-h915dp-420dpi")
    fun phone_job_detail() = snapJobDetail("phone", beside = false)

    @Test
    @Config(qualifiers = "w802dp-h802dp-420dpi")
    fun foldable_open_job_detail() = snapJobDetail("foldable_open", beside = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_landscape_job_detail() = snapJobDetail("tablet_landscape", beside = true)

    @OptIn(ExperimentalMaterial3AdaptiveApi::class)
    private fun snapJobDetail(size: String, beside: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            JobFlowTheme {
                TabShell(selectedTab = TopLevelTab.JOBS, showTabBar = beside, onSelectTab = {}) { padding, layer ->
                    NavDisplay(
                        backStack = listOf<NavKey>(FeedRoute, JobDetailRoute("1")),
                        modifier = layer,
                        onBack = {},
                        sceneStrategies = listOf(rememberListDetailSceneStrategy(directive = jobsPaneDirective())),
                        entryProvider = entryProvider {
                            entry<FeedRoute>(metadata = ListDetailSceneStrategy.listPane()) {
                                FeedContent(sampleFeed, padding, {}, {}, {})
                            }
                            entry<JobDetailRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                                JobDetailContent(
                                    state = sampleJobDetail,
                                    contentPadding = if (beside) PaddingValues() else padding,
                                    onBack = if (beside) null else ({}),
                                    onOpenPosting = {},
                                    onRetry = {},
                                    onOpenStatus = {},
                                    onDismissStatus = {},
                                    onMark = {},
                                    onErrorShown = {},
                                )
                            }
                        },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS)
        compose.onRoot().captureRoboImage("src/test/screenshots/sizes/${size}_job_detail.png", ACROSS_MACHINES)
    }

    private companion object {
        const val SETTLE_MILLIS = 2_000L

        /**
         * Baselines are recorded on macOS and checked on Linux in CI, where the edge of the tab bar's shadow can come
         * out a shade different: one pixel in 4.4 million failed a run. This lets 1 pixel in 100,000 differ, far fewer
         * than a moved, missing or reworded element changes.
         */
        val ACROSS_MACHINES = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.00001f),
        )
    }
}
