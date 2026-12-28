package me.dthuy.jobflow.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.LocalListDetailSceneScope
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.dthuy.jobflow.ui.auth.AuthKind
import me.dthuy.jobflow.ui.auth.AuthState
import me.dthuy.jobflow.ui.auth.AuthViewModel
import me.dthuy.jobflow.ui.components.LocalPageHeight
import me.dthuy.jobflow.ui.components.PageHeight
import me.dthuy.jobflow.ui.feed.FeedRoute
import me.dthuy.jobflow.ui.feed.FeedScreen
import me.dthuy.jobflow.ui.getstarted.EditPreferencesRoute
import me.dthuy.jobflow.ui.getstarted.EditPreferencesScreen
import me.dthuy.jobflow.ui.getstarted.OnboardingGate
import me.dthuy.jobflow.ui.inputs.CvReviewRoute
import me.dthuy.jobflow.ui.inputs.CvReviewScreen
import me.dthuy.jobflow.ui.inputs.InputsRoute
import me.dthuy.jobflow.ui.inputs.InputsScreen
import me.dthuy.jobflow.ui.jobdetail.JobDetailPlaceholder
import me.dthuy.jobflow.ui.jobdetail.JobDetailRoute
import me.dthuy.jobflow.ui.jobdetail.JobDetailScreen
import me.dthuy.jobflow.ui.settings.SettingsRoute
import me.dthuy.jobflow.ui.settings.SettingsScreen
import me.dthuy.jobflow.ui.tracker.TrackerRoute
import me.dthuy.jobflow.ui.tracker.TrackerScreen
import me.dthuy.jobflow.ui.welcome.WelcomeScreen

private enum class Root { LOADING, WELCOME, MAIN }

/**
 * The session picks the root, so signing in lands on Get Started or the tabs and signing out returns to Welcome with
 * no back stack to
 * clear and no navigation event (ADR 18). [AuthState.kind] keeps its value while a sign-in runs, so this never
 * flickers.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppNavigation(openJobs: Int = 0, authViewModel: AuthViewModel = hiltViewModel()) {
    val auth by authViewModel.state.collectAsStateWithLifecycle()
    val root = when (auth.kind) {
        AuthKind.LOADING -> Root.LOADING
        AuthKind.SIGNED_OUT -> Root.WELCOME
        AuthKind.GUEST, AuthKind.MEMBER -> Root.MAIN
    }
    // The user is part of the target: a new user, even a guest who signs in with Google, fades to new screens, and the
    // old screens' ViewModels are cleared with them.
    val target = root to auth.userId
    Crossfade(
        target,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "root",
    ) { (shown, userId) ->
        when (shown) {
            // Reading the session takes a moment; a plain background is calmer than a flash of Welcome.
            Root.LOADING -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            Root.WELCOME -> WelcomeScreen(viewModel = authViewModel)
            Root.MAIN -> OnboardingGate(userId?.value) { MainTabs(openJobs) }
        }
    }
}

/**
 * The only place that knows about every feature. Features expose a Route and a Screen;
 * they never reference each other, they only receive callbacks like `onOpenSettings`.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun MainTabs(openJobs: Int) {
    val backStack = rememberNavBackStack(FeedRoute)
    val directive = jobsPaneDirective()
    var firstJob by rememberSaveable { mutableStateOf<String?>(null) }
    val openJob = rememberDetailPane(backStack, directive.showsTwoPanes, firstJob)
    val selectTab: (TopLevelTab) -> Unit = { tab ->
        backStack.clear()
        backStack.addAll(topLevelStack(tab.route))
    }
    // A tapped new-jobs notification: the Job tab, wherever the user was.
    LaunchedEffect(openJobs) {
        if (openJobs > 0) selectTab(TopLevelTab.JOBS)
    }
    TabShell(
        selectedTab = TopLevelTab.of(backStack),
        showTabBar = TopLevelTab.isTabOnTop(backStack, detailBeside = directive.showsTwoPanes),
        onSelectTab = selectTab,
    ) { innerPadding, layer ->
        NavDisplay(
            backStack = backStack,
            modifier = layer,
            onBack = { backStack.removeLastOrNull() },
            // Places a list (Jobs or Tracker) and a job's detail: one pane, or side by side when the window has room.
            sceneStrategies = listOf(rememberListDetailSceneStrategy(directive = directive)),
            // Order matters: saved-state holder first, then the ViewModel store. Without the second one,
            // hiltViewModel() inside an entry would be scoped to the Activity and never cleared on pop.
            entryDecorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider =
            entryProvider {
                entry<FeedRoute>(
                    metadata = ListDetailSceneStrategy.listPane(detailPlaceholder = { JobDetailPlaceholder() }),
                ) {
                    FeedScreen(
                        contentPadding = innerPadding,
                        onOpenJob = openJob,
                        onFirstJob = { firstJob = it },
                        onEditPreferences = { backStack.add(EditPreferencesRoute) },
                    )
                }
                entry<JobDetailRoute>(metadata = ListDetailSceneStrategy.detailPane()) { route ->
                    JobDetailPane(route.jobId, innerPadding, onBack = { backStack.removeLastOrNull() })
                }
                // Opens a job beside its list on wide windows, as the Jobs tab does; nothing opens by itself here.
                entry<TrackerRoute>(
                    metadata = ListDetailSceneStrategy.listPane(detailPlaceholder = { JobDetailPlaceholder() }),
                ) { TrackerScreen(contentPadding = innerPadding, onOpenJob = openJob) }
                entry<InputsRoute> { InputsScreen(innerPadding, onReviewCv = { backStack.add(CvReviewRoute) }) }
                entry<CvReviewRoute> { CvReviewScreen(onClose = { backStack.removeLastOrNull() }) }
                entry<SettingsRoute> {
                    SettingsScreen(
                        contentPadding = innerPadding,
                        onEditPreferences = { backStack.add(EditPreferencesRoute) },
                    )
                }
                entry<EditPreferencesRoute> { EditPreferencesScreen(onClose = { backStack.removeLastOrNull() }) }
            },
        )
    }
}

/**
 * The frame around the tabs: the tab bar over the pages, which scroll under real frosted glass. [content] gets the
 * padding that clears the bar and the modifier that draws it into the glass layer. Stateless, so screenshots show the
 * whole frame at every window size.
 */
@Composable
internal fun TabShell(
    selectedTab: TopLevelTab,
    showTabBar: Boolean,
    onSelectTab: (TopLevelTab) -> Unit,
    content: @Composable (contentPadding: PaddingValues, layer: Modifier) -> Unit,
) {
    // The bar blurs whatever is drawn into this layer.
    val background = MaterialTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(background)
        drawContent()
    }
    // The window's own size (split screen and freeform included), not the screen's.
    val window = LocalWindowInfo.current.containerSize
    val (windowWidth, windowHeight) = with(LocalDensity.current) { window.width.toDp() to window.height.toDp() }
    // Material's medium width: from here the tabs move to a rail on the start edge.
    val rail = windowWidth >= RAIL_MIN_WIDTH
    val layoutDirection = LocalLayoutDirection.current
    CompositionLocalProvider(LocalPageHeight provides PageHeight.of(windowHeight)) {
        Scaffold(
            containerColor = background,
            bottomBar = { if (!rail) TabBar(selectedTab, showTabBar, onSelectTab, backdrop) },
        ) { innerPadding ->
            Box {
                // Content pads beside the rail only while it shows; a full-screen task gets the whole width.
                val padding = if (rail && showTabBar) {
                    PaddingValues(
                        start = innerPadding.calculateStartPadding(layoutDirection) + NavigationRailSpace,
                        top = innerPadding.calculateTopPadding(),
                        end = innerPadding.calculateEndPadding(layoutDirection),
                        bottom = innerPadding.calculateBottomPadding(),
                    )
                } else {
                    innerPadding
                }
                content(padding, Modifier.fillMaxSize().layerBackdrop(backdrop))
                if (rail) {
                    // Hidden under full-screen tasks like the bar (ADR 21): leaving one through a tab would lose it.
                    AnimatedVisibility(
                        visible = showTabBar,
                        modifier = Modifier.align(Alignment.CenterStart),
                        enter = slideInHorizontally { -it },
                        exit = slideOutHorizontally { -it },
                    ) {
                        JobFlowNavigationRail(selectedTab = selectedTab, onSelectTab = onSelectTab, backdrop = backdrop)
                    }
                }
            }
        }
    }
}

private val RAIL_MIN_WIDTH = 600.dp

/** A job's detail, alone or beside the list it was opened from. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun JobDetailPane(jobId: String, innerPadding: PaddingValues, onBack: () -> Unit) {
    // Inside the list-detail scene the list is beside it: no back button, and the rail's space is the list's.
    val beside = LocalListDetailSceneScope.current != null
    JobDetailScreen(
        jobId = jobId,
        contentPadding = if (beside) innerPadding.withoutStart() else innerPadding,
        onBack = onBack.takeUnless { beside },
    )
}

/**
 * Beside the list, another job replaces the one shown instead of stacking on it. Answers the auto-open marker of
 * [fillDetailPane], always null: the user chose this job, even when it is equal to the one that opened by itself.
 */
internal fun MutableList<NavKey>.openJob(jobId: String): String? {
    if (lastOrNull() is JobDetailRoute) removeLastOrNull()
    add(JobDetailRoute(jobId))
    return null
}

/**
 * With two panes the feed's first job opens by itself whenever the list has nothing beside it, so half the window is
 * never empty. When the window drops to one pane, that job leaves again: a job nobody chose must not cover the list.
 * Answers how a list opens a job.
 */
@Composable
private fun rememberDetailPane(backStack: MutableList<NavKey>, twoPanes: Boolean, firstJob: String?): (String) -> Unit {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(twoPanes, firstJob, backStack.lastOrNull()) {
        opened = backStack.fillDetailPane(twoPanes, firstJob, opened)
    }
    // Opening a job is the user's choice: it clears the marker even when the route equals the auto-opened one.
    return remember(backStack) { { jobId: String -> opened = backStack.openJob(jobId) } }
}

/** One step of [rememberDetailPane]: [opened] is the job it opened by itself; the answer is that job afterwards. */
internal fun MutableList<NavKey>.fillDetailPane(twoPanes: Boolean, firstJob: String?, opened: String?): String? {
    val top = lastOrNull()
    return when {
        twoPanes && top == FeedRoute && firstJob != null -> {
            add(JobDetailRoute(firstJob))
            firstJob
        }
        !twoPanes && opened != null && top == JobDetailRoute(opened) -> {
            removeLastOrNull()
            null
        }
        // Once anything else is on top the opened job is gone: the same job opened again later was chosen.
        else -> opened?.takeIf { top == JobDetailRoute(it) }
    }
}

/**
 * How many panes the Jobs tab may show: two from medium width (600 dp), where the default waits for 840 dp, with no
 * gap between them.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun jobsPaneDirective(): PaneScaffoldDirective =
    calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth(currentWindowAdaptiveInfoV2())
        .copy(horizontalPartitionSpacerSize = 0.dp)

// Side by side only: the directive also allows two rows on any tall phone, which the list and detail never use.
internal val PaneScaffoldDirective.showsTwoPanes: Boolean
    get() = maxHorizontalPartitions > 1

@Composable
private fun PaddingValues.withoutStart(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        top = calculateTopPadding(),
        end = calculateEndPadding(direction),
        bottom = calculateBottomPadding(),
    )
}

/** The bottom bar. Hidden under full-screen flows opened from a tab; it slides, so the change reads as one motion. */
@Composable
private fun TabBar(selectedTab: TopLevelTab, visible: Boolean, onSelectTab: (TopLevelTab) -> Unit, backdrop: Backdrop) {
    AnimatedVisibility(visible = visible, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
        JobFlowBottomNavigation(selectedTab = selectedTab, onSelectTab = onSelectTab, backdrop = backdrop)
    }
}
