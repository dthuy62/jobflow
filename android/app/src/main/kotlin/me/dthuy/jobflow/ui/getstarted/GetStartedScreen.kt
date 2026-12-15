package me.dthuy.jobflow.ui.getstarted

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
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

    // The keyboard only shrinks the room above the bottom block; everything there is laid out from that room each
    // frame, so it follows the keyboard instead of springing after a target that moves every frame.
    Column(
        modifier
            .fillMaxSize()
            .screenBackground(JobFlowTheme.tokens)
            .safeDrawingPadding(),
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            OrbAndTitle(transition)
            transition.AnimatedVisibility(visible = {
                it == Stage.TYPING
            }, enter = fadeIn(effects), exit = fadeOut(effects)) {
                Understanding(parsed, state, onAdd = { kind ->
                    if (kind == PartKind.ROLE) focus.requestFocus() else sentence.showOptions(kind)
                })
            }
            val sending = sendingSpot(maxHeight)
            transition.AnimatedVisibility(
                visible = { it == Stage.SENDING },
                enter = fadeIn(effects),
                exit = fadeOut(effects),
                modifier = Modifier.padding(top = sending.top + sending.size + Spacing.lg),
            ) {
                Progress(state)
            }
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
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    // One slot above the composer: the shortcuts while idle, a gap's options while typing. Its height never follows
    // the keyboard, so the keyboard is the only thing moving the composer; a change of suggestions fades through and
    // resizes on Material's spatial spring.
    val gap = sentence.gap
    val suggestions = when {
        stage == Stage.IDLE -> Suggestions.Shortcuts
        stage == Stage.TYPING && gap != null -> Suggestions.Options(gap)
        else -> Suggestions.None
    }
    Column(modifier.fillMaxWidth().padding(bottom = Spacing.md)) {
        AnimatedContent(
            targetState = suggestions,
            transitionSpec = {
                (fadeIn(effects) togetherWith fadeOut(effects)).using(SizeTransform(clip = false) { _, _ -> spatial })
            },
            contentAlignment = Alignment.BottomStart,
            label = "suggestions",
        ) { shown ->
            when (shown) {
                Suggestions.Shortcuts -> Shortcuts(onUploadCv, onSample = sentence::replace)
                is Suggestions.Options -> Options(shown.gap, onPick = sentence::append)
                Suggestions.None -> Spacer(Modifier.fillMaxWidth())
            }
        }
        transition.AnimatedVisibility(
            visible = { it != Stage.SENDING },
            enter = fadeIn(effects) + expandVertically(spatial),
            exit = fadeOut(effects) + shrinkVertically(spatial),
        ) {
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

private sealed interface Suggestions {
    data object Shortcuts : Suggestions
    data class Options(val gap: PartKind) : Suggestions
    data object None : Suggestions
}

private data class OrbSpot(val top: Dp, val size: Dp)

private fun sendingSpot(room: Dp) = OrbSpot(top = room * SENDING_TOP, size = min(ORB_SENDING, room * SENDING_SIZE))

/**
 * One orb for the whole screen and, while idle, the title under it. Idle, the pair is centred in the room above the
 * bottom block and the orb shrinks when that room is short (the keyboard is up); typing, the orb sits small at the top
 * left; sending, it grows again. Each place is worked out from the room on every layout pass and the stage change is
 * one 0..1 progress, so a moving keyboard moves them in step and a stage change still glides. No recomposition.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OrbAndTitle(transition: Transition<Stage>) {
    val spatial = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val typing = transition.animateFloat({ spatial }, label = "toTyping") { if (it == Stage.TYPING) 1f else 0f }
    val sending = transition.animateFloat({ spatial }, label = "toSending") { if (it == Stage.SENDING) 1f else 0f }
    val title = transition.animateFloat({ effects }, label = "title") { if (it == Stage.IDLE) 1f else 0f }
    Layout(
        content = {
            JobFlowOrb(Modifier.clearAndSetSemantics {})
            Text(
                stringResource(R.string.get_started_title),
                Modifier.padding(horizontal = Spacing.lg).graphicsLayer { alpha = title.value },
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
        },
        modifier = Modifier.fillMaxSize(),
    ) { (orb, text), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val titlePlaceable = text.measure(Constraints(maxWidth = width))
        val gap = Spacing.lg.roundToPx()
        // Idle: the orb takes what is left after the title, up to its full size, and the pair is centred.
        val idleSize = (height - titlePlaceable.height - gap * 2).coerceIn(0, ORB_IDLE.roundToPx())
        val idleTop = ((height - idleSize - gap - titlePlaceable.height) / 2).coerceAtLeast(0)
        val margin = Spacing.md.roundToPx()
        val sendingSpot = sendingSpot(height.toDp())
        var size = lerp(idleSize.toFloat(), ORB_TYPING.toPx(), typing.value)
        var top = lerp(idleTop.toFloat(), margin.toFloat(), typing.value)
        var left = lerp((width - idleSize) / 2f, margin.toFloat(), typing.value)
        size = lerp(size, sendingSpot.size.toPx(), sending.value)
        top = lerp(top, sendingSpot.top.toPx(), sending.value)
        left = lerp(left, (width - size) / 2f, sending.value)
        // Measured once at its largest and scaled on its layer: a size that changes every frame (the keyboard moving)
        // then only transforms the recorded drawing instead of measuring, clipping and drawing it again.
        val base = ORB_SENDING.roundToPx()
        val orbPlaceable = orb.measure(Constraints.fixed(base, base))
        layout(width, height) {
            orbPlaceable.placeWithLayer(left.roundToInt(), top.roundToInt()) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = size / base
                scaleY = size / base
            }
            titlePlaceable.place((width - titlePlaceable.width) / 2, idleTop + idleSize + gap)
        }
    }
}

private val ORB_IDLE = 120.dp
internal val ORB_TYPING = 40.dp
private val ORB_SENDING = 160.dp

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
