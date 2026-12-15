package me.dthuy.jobflow.ui.getstarted

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.preferences.PartKind
import me.dthuy.jobflow.domain.preferences.SentenceParser
import me.dthuy.jobflow.ui.components.JobFlowOrb
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.screenBackground

private enum class Stage { IDLE, TYPING, SENDING }

/**
 * Get Started: one sentence says what the user wants (UX spec, Get Started). Stateless apart from the sentence being
 * written, which [sentence] holds: wiring a ViewModel later only fills [state] and the callbacks. [onSend] gets the
 * sentence as written; turning it into preferences is the caller's, with [SentenceParser].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GetStartedContent(
    state: GetStartedState,
    onSend: (String) -> Unit,
    onUploadCv: () -> Unit,
    onSpeak: () -> Unit,
    modifier: Modifier = Modifier,
    sentence: SentenceState = rememberSentenceState(),
) {
    val parsed = sentence.parsed
    val stage = when {
        state.sending -> Stage.SENDING
        parsed.text.isBlank() -> Stage.IDLE
        else -> Stage.TYPING
    }
    val transition = updateTransition(stage, label = "stage")
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .screenBackground(JobFlowTheme.tokens)
            .safeDrawingPadding(),
    ) {
        // Sized from the room the screen has, so a small phone keeps the orb and the shortcuts apart.
        val idle = OrbSpot(top = maxHeight * IDLE_TOP, size = min(ORB_IDLE, maxHeight * IDLE_SIZE))
        val sending = OrbSpot(top = maxHeight * SENDING_TOP, size = min(ORB_SENDING, maxHeight * SENDING_SIZE))
        MovingOrb(transition, idle, sending)

        transition.AnimatedVisibility(
            visible = { it == Stage.IDLE },
            enter = fadeIn(effects),
            exit = fadeOut(effects),
            modifier = Modifier.padding(top = idle.top + idle.size + Spacing.lg, start = Spacing.lg, end = Spacing.lg),
        ) { Title() }
        transition.AnimatedVisibility(visible = {
            it == Stage.TYPING
        }, enter = fadeIn(effects), exit = fadeOut(effects)) {
            Understanding(parsed, state, onAdd = { kind ->
                if (kind == PartKind.ROLE) focus.requestFocus() else sentence.showOptions(kind)
            })
        }
        transition.AnimatedVisibility(
            visible = { it == Stage.SENDING },
            enter = fadeIn(effects),
            exit = fadeOut(effects),
            modifier = Modifier.padding(top = sending.top + sending.size + Spacing.lg),
        ) {
            Progress(state)
        }

        Bottom(
            stage = stage,
            transition = transition,
            sentence = sentence,
            canSend = parsed.hasRole && !state.sending,
            onSend = {
                keyboard?.hide()
                onSend(parsed.text.trim())
            },
            onUploadCv = onUploadCv,
            onSpeak = onSpeak,
            focus = focus,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/** Shortcuts while idle, a gap's options while typing, and the composer, stacked above the keyboard. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
@Suppress("LongParameterList") // The screen's callbacks, passed through unchanged.
private fun Bottom(
    stage: Stage,
    transition: Transition<Stage>,
    sentence: SentenceState,
    canSend: Boolean,
    onSend: () -> Unit,
    onUploadCv: () -> Unit,
    onSpeak: () -> Unit,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    Column(modifier.fillMaxWidth().padding(bottom = Spacing.md)) {
        transition.AnimatedVisibility(visible = {
            it == Stage.IDLE
        }, enter = fadeIn(effects), exit = fadeOut(effects)) {
            Shortcuts(onUploadCv, onSample = sentence::replace)
        }
        AnimatedContent(
            targetState = sentence.gap.takeIf { stage == Stage.TYPING },
            transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
            label = "options",
        ) { gap -> if (gap != null) Options(gap, onPick = sentence::append) }
        transition.AnimatedVisibility(visible = {
            it != Stage.SENDING
        }, enter = fadeIn(effects), exit = fadeOut(effects)) {
            Composer(
                text = sentence.text,
                canSend = canSend,
                onSend = onSend,
                onAttach = onUploadCv,
                onSpeak = onSpeak,
                focusRequester = focus,
            )
        }
    }
}

@Composable
private fun Title() = Text(
    stringResource(R.string.get_started_title),
    Modifier.fillMaxWidth(),
    style = MaterialTheme.typography.headlineMedium,
    textAlign = TextAlign.Center,
)

private data class OrbSpot(val top: Dp, val size: Dp)

/**
 * One orb for the whole screen: large and centred while idle, small at the top left while typing, larger again while
 * sending. Its size and place are read while laying out, so the move costs no recomposition.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MovingOrb(transition: Transition<Stage>, idle: OrbSpot, sending: OrbSpot) {
    val spatial = MaterialTheme.motionScheme.slowSpatialSpec<Dp>()
    val size = transition.animateDp({ spatial }, label = "orbSize") {
        when (it) {
            Stage.IDLE -> idle.size
            Stage.TYPING -> ORB_TYPING
            Stage.SENDING -> sending.size
        }
    }
    val top = transition.animateDp({ spatial }, label = "orbTop") {
        when (it) {
            Stage.IDLE -> idle.top
            Stage.TYPING -> Spacing.md
            Stage.SENDING -> sending.top
        }
    }
    val centred = transition.animateFloat({ MaterialTheme.motionScheme.slowSpatialSpec() }, label = "orbX") {
        if (it == Stage.TYPING) 0f else 1f
    }
    JobFlowOrb(
        Modifier
            .clearAndSetSemantics {}
            .layout { measurable, constraints ->
                val side = size.value.roundToPx()
                val placeable = measurable.measure(Constraints.fixed(side, side))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val left = lerp(Spacing.md.toPx(), (constraints.maxWidth - side) / 2f, centred.value)
                    placeable.place(left.toInt(), top.value.roundToPx())
                }
            },
    )
}

private val ORB_IDLE = 120.dp
internal val ORB_TYPING = 48.dp
private val ORB_SENDING = 160.dp

private const val IDLE_TOP = 0.12f
private const val IDLE_SIZE = 0.24f
private const val SENDING_TOP = 0.2f
private const val SENDING_SIZE = 0.3f

@Preview
@Preview(name = "360 x 640, font 130%", widthDp = 360, heightDp = 640, fontScale = 1.3f)
@Composable
private fun GetStartedIdlePreview() {
    JobFlowTheme { GetStartedContent(GetStartedState(), {}, {}, {}) }
}

@Preview
@Composable
private fun GetStartedTypingPreview() {
    JobFlowTheme {
        // Setting the gap again on each recomposition is harmless: it is the same value.
        val sentence = rememberSentenceState("Senior Android in Ho Chi Minh City, remote").also {
            it.showOptions(PartKind.SALARY)
        }
        GetStartedContent(GetStartedState(), {}, {}, {}, sentence = sentence)
    }
}

@Preview
@Composable
private fun GetStartedSendingPreview() {
    JobFlowTheme {
        GetStartedContent(
            GetStartedState(sending = true, considered = 1240, matched = 12),
            {},
            {},
            {},
            sentence = rememberSentenceState("Nurse in Hanoi, no night shifts"),
        )
    }
}
