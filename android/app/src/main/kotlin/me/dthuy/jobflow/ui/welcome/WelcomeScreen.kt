package me.dthuy.jobflow.ui.welcome

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.auth.AuthIntent
import me.dthuy.jobflow.ui.auth.AuthKind
import me.dthuy.jobflow.ui.auth.AuthState
import me.dthuy.jobflow.ui.auth.AuthViewModel
import me.dthuy.jobflow.ui.auth.requestGoogleIdToken
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowSnackbar
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.components.text
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.adaptiveContentWidth

/** The only part that knows the ViewModel and Google's sheet. */
@Composable
fun WelcomeScreen(modifier: Modifier = Modifier, viewModel: AuthViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val webClientId = stringResource(R.string.default_web_client_id)
    WelcomeContent(
        state = state,
        onSignInWithGoogle = {
            viewModel.onIntent(AuthIntent.SignInWithGoogle { requestGoogleIdToken(context, webClientId) })
        },
        onContinueAsGuest = { viewModel.onIntent(AuthIntent.ContinueAsGuest) },
        onErrorShown = { viewModel.onIntent(AuthIntent.ErrorShown) },
        modifier = modifier,
    )
}

/**
 * One screen, two states (UX spec, Welcome and sign-in). Stateless toward data: it reads [state] and calls back.
 * Every per-frame value is read inside `graphicsLayer`, so the sheet animates in the draw phase only.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WelcomeContent(
    state: AuthState,
    onSignInWithGoogle: () -> Unit,
    onContinueAsGuest: () -> Unit,
    modifier: Modifier = Modifier,
    onErrorShown: () -> Unit = {},
    // Opens on the sheet when there is something to say, such as why the session ended.
    welcome: WelcomeState = rememberWelcomeState(expanded = state.error != null),
) {
    LaunchedEffect(welcome) { welcome.followSheet() }
    LaunchedEffect(welcome) { welcome.runSlides() }
    SheetBackHandler(welcome)
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbar(state.error?.text(), snackbar, onErrorShown)
    var actionsHeight by remember { mutableIntStateOf(0) }

    val transition = rememberTransition(welcome.sheet, label = "welcome")
    val spatial = transition.animateFloat({ MaterialTheme.motionScheme.defaultSpatialSpec() }, "spatial") { open ->
        if (open) 1f else 0f
    }
    val effects = transition.animateFloat({ MaterialTheme.motionScheme.defaultEffectsSpec() }, "effects") { open ->
        if (open) 1f else 0f
    }
    Box(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .adaptiveContentWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = Spacing.md, end = Spacing.md, top = Spacing.lg, bottom = Spacing.lg),
        ) {
            HeroAndHeader(state, welcome, spatial, effects, Modifier.weight(1f).fillMaxWidth())
            SlideProgress(
                slide = welcome.slide,
                progress = { welcome.slideProgress.value },
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(vertical = Spacing.md)
                    .graphicsLayer { alpha = 1f - effects.value }
                    .hiddenUnless(!welcome.expanded),
            )
            Actions(
                state,
                welcome,
                spatial,
                effects,
                onSignInWithGoogle,
                onContinueAsGuest,
                Modifier.onSizeChanged { actionsHeight = it.height },
            )
        }
        // Above the buttons, so the error never covers the one the user taps again. The Google button is lifted by
        // RISE in the draw phase, which the measured height does not include.
        val lift = if (welcome.expanded && state.canContinueAsGuest) RISE else 0.dp
        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .adaptiveContentWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = Spacing.md)
                .padding(bottom = Spacing.lg + Spacing.sm + lift + with(LocalDensity.current) { actionsHeight.toDp() }),
        ) { JobFlowSnackbar(it, icon = Icons.Filled.Warning) }
    }
}

/** The card slides up just enough to make room for the header, which rises in above the buttons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroAndHeader(
    state: AuthState,
    welcome: WelcomeState,
    spatial: State<Float>,
    effects: State<Float>,
    modifier: Modifier = Modifier,
) {
    var headerHeight by remember { mutableIntStateOf(0) }
    // The error line changes the header's height; easing it keeps the card from jumping.
    val header =
        animateFloatAsState(headerHeight.toFloat(), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "header")
    val density = LocalDensity.current
    val sheetDrop = with(density) { SHEET_DROP.toPx() }
    val headerGap = with(density) { (HEADER_BOTTOM + Spacing.lg).toPx() }
    Box(modifier) {
        WelcomeHero(
            slide = welcome.slide,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationY = -(header.value + headerGap) * spatial.value
                alpha = lerp(1f, HERO_DIM, effects.value)
            },
        )
        SheetHeader(
            state = state,
            onCollapse = welcome::collapse,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = HEADER_BOTTOM)
                .onSizeChanged { headerHeight = it.height }
                .graphicsLayer {
                    alpha = effects.value
                    translationY = sheetDrop * (1f - spatial.value)
                }.hiddenUnless(welcome.expanded),
        )
    }
}

/**
 * Google rises from behind the bottom pill, whose label cross-fades to the guest action. Without a guest, Google fades
 * in over the pill instead, so the button that takes taps is always the one on top.
 */
@Composable
private fun Actions(
    state: AuthState,
    welcome: WelcomeState,
    spatial: State<Float>,
    effects: State<Float>,
    onSignInWithGoogle: () -> Unit,
    onContinueAsGuest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rise = with(LocalDensity.current) { RISE.toPx() }
    val open = welcome.expanded
    val guest = state.canContinueAsGuest
    val googleOnTop = open && !guest
    Box(modifier.fillMaxWidth()) {
        JobFlowButton(
            text = stringResource(R.string.welcome_google),
            onClick = {
                if (open) {
                    welcome.pending = WelcomeAction.GOOGLE
                    onSignInWithGoogle()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(if (googleOnTop) 1f else 0f)
                .graphicsLayer {
                    alpha = effects.value
                    translationY = if (guest) -rise * spatial.value else 0f
                }.hiddenUnless(open),
            size = JobFlowButtonSize.Medium,
            loading = state.isBusy && welcome.pending == WelcomeAction.GOOGLE,
        )
        JobFlowTonalButton(
            text = stringResource(if (open && guest) R.string.welcome_guest else R.string.welcome_open),
            onClick = {
                when {
                    !open -> welcome.expand()
                    guest -> {
                        welcome.pending = WelcomeAction.GUEST
                        onContinueAsGuest()
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(if (googleOnTop) 0f else 1f)
                .graphicsLayer { if (!guest) alpha = 1f - effects.value }
                .hiddenUnless(!googleOnTop),
            loading = state.isBusy && welcome.pending == WelcomeAction.GUEST,
            size = JobFlowButtonSize.Medium,
        )
    }
}

/** Back closes the sheet, following the gesture: the sheet scrubs with the finger and settles where it is let go. */
@Composable
private fun SheetBackHandler(welcome: WelcomeState) {
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled = welcome.expanded) { events ->
        events
            .onCompletion { cause ->
                // Finished: the gesture was committed. Cancelled: the user let go back toward the sheet.
                if (cause == null) welcome.collapse() else scope.launch { welcome.sheet.animateTo(true) }
            }.collect { event -> welcome.sheet.seekTo(event.progress, targetState = false) }
    }
}

@Composable
private fun SheetHeader(state: AuthState, onCollapse: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.ms)) {
            Text(
                text = stringResource(R.string.welcome_sheet_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.headlineMedium,
            )
            FilledTonalIconButton(
                onClick = onCollapse,
                modifier = Modifier.size(TOUCH_TARGET),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = JobFlowTheme.tokens.field,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.welcome_collapse))
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = stringResource(
                if (state.canContinueAsGuest) R.string.welcome_sheet_body_guest else R.string.welcome_sheet_body,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Story-style segments. The fill is read while drawing, so a running slide never recomposes. */
@Composable
private fun SlideProgress(slide: Int, progress: () -> Float, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val description = stringResource(R.string.welcome_slides, slide + 1, WelcomeState.SLIDE_COUNT)
    Row(
        modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        repeat(WelcomeState.SLIDE_COUNT) { index ->
            Box(
                Modifier.size(SEGMENT_WIDTH, SEGMENT_HEIGHT).clip(CircleShape).drawBehind {
                    drawRect(ink.copy(alpha = TRACK_ALPHA))
                    val fill = when {
                        index < slide -> 1f
                        index == slide -> progress()
                        else -> 0f
                    }
                    drawRect(ink, size = Size(size.width * fill, size.height))
                },
            )
        }
    }
}

/** Hidden parts stay laid out for the animation, but TalkBack and taps through semantics must not reach them. */
private fun Modifier.hiddenUnless(visible: Boolean): Modifier = if (visible) this else clearAndSetSemantics {}

private val TOUCH_TARGET = 48.dp
private val SEGMENT_WIDTH = 32.dp
private val SEGMENT_HEIGHT = 4.dp
private const val TRACK_ALPHA = 0.18f
private const val HERO_DIM = 0.55f

/** One button and the gap above it: how far Google rises. */
private val RISE = JobFlowButtonSize.Medium.height + Spacing.ms

/** The progress row (4 dp plus 16 above and below) gives way to the risen button, plus a gap. */
private val HEADER_BOTTOM = RISE - (SEGMENT_HEIGHT + Spacing.md * 2) + Spacing.lg
private val SHEET_DROP = 48.dp

// The default preview is tall with a 100% font, so it hides crowding: also check a common phone at 130%.
@Preview
@Preview(name = "360 x 740, font 130%", widthDp = 360, heightDp = 740, fontScale = 1.3f)
@Composable
private fun WelcomeCollapsedPreview() {
    JobFlowTheme {
        WelcomeContent(
            state = AuthState(kind = AuthKind.SIGNED_OUT, canSignIn = true, canContinueAsGuest = true),
            onSignInWithGoogle = {},
            onContinueAsGuest = {},
            welcome = rememberWelcomeState(autoAdvance = false),
        )
    }
}

@Preview
@Composable
private fun WelcomeExpandedPreview() {
    JobFlowTheme {
        WelcomeContent(
            state = AuthState(kind = AuthKind.SIGNED_OUT, canSignIn = true, canContinueAsGuest = true),
            onSignInWithGoogle = {},
            onContinueAsGuest = {},
            welcome = rememberWelcomeState(expanded = true, autoAdvance = false),
        )
    }
}

/**
 * Shows each error once, then [onShown] clears it, so the next failure shows even when it is the same one. A new
 * attempt clears the error too, which cancels this and hides the snackbar without calling [onShown].
 */
@Composable
private fun ErrorSnackbar(message: String?, host: SnackbarHostState, onShown: () -> Unit) {
    LaunchedEffect(message) {
        message ?: return@LaunchedEffect
        host.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Long)
        onShown()
    }
}
