package me.dthuy.jobflow.ui.getstarted

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.jobFlowGlass
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing

/**
 * `(attach) [field] (mic)` that morphs on the first character, the way Telegram's does (UX spec, Get Started): the mic
 * slides out, shrinks, blurs and fades; the field grows into its place with a slight overshoot; the send button grows
 * inside the field's end. Clearing the text plays it backwards. One [updateTransition] drives it with two values, a
 * quick
 * fade and an overshooting spring, both read only in the layout and draw phases, so typing never recomposes for them.
 */
@Composable
internal fun Composer(
    text: TextFieldState,
    canSend: Boolean,
    onSend: () -> Unit,
    onAttach: () -> Unit,
    onSpeak: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val typed = text.text.isNotEmpty()
    val morph = updateTransition(typed, label = "composer")
    val fade = morph.animateFloat({ tween(FADE_MILLIS) }, label = "fade") { if (it) 1f else 0f }
    val grow = morph.animateFloat({
        spring(OVERSHOOT, Spring.StiffnessMediumLow)
    }, label = "grow") { if (it) 1f else 0f }
    val glass = JobFlowTheme.tokens.panel

    Box(modifier.fillMaxWidth().height(CONTROL).padding(horizontal = Spacing.md)) {
        IconButton(
            onClick = onAttach,
            modifier = Modifier.align(Alignment.CenterStart).size(CONTROL).jobFlowGlass(CircleShape, glass),
        ) {
            Icon(painterResource(R.drawable.ic_attach), stringResource(R.string.get_started_attach))
        }
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(start = CONTROL + Spacing.md)
                // The field gives the mic its room back as [grow] rises, overshooting a little past the edge.
                .endInset { lerp(CONTROL + Spacing.md, 0.dp, grow.value) }
                .jobFlowGlass(CircleShape, glass)
                .padding(start = Spacing.md, end = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Field(text, focusRequester, Modifier.weight(1f))
            SendButton(canSend, onSend, fade, grow)
        }
        IconButton(
            onClick = onSpeak,
            enabled = !typed,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(CONTROL)
                .graphicsLayer {
                    alpha = 1f - fade.value
                    translationX = MIC_TRAVEL.toPx() * grow.value
                    val scale = lerp(1f, MIC_SCALE, grow.value)
                    scaleX = scale
                    scaleY = scale
                    renderEffect = blur(BLUR.toPx() * fade.value)
                }
                .jobFlowGlass(CircleShape, glass)
                .then(if (typed) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.get_started_speak))
        }
    }
}

@Composable
private fun Field(text: TextFieldState, focusRequester: FocusRequester, modifier: Modifier) {
    val label = stringResource(R.string.get_started_field)
    BasicTextField(
        state = text,
        modifier = modifier.focusRequester(focusRequester).semantics { contentDescription = label },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        decorator = { field ->
            Box(contentAlignment = Alignment.CenterStart) {
                // The placeholder goes at once on the first character, not with the morph.
                if (text.text.isEmpty()) {
                    Text(
                        stringResource(R.string.get_started_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                field()
            }
        },
    )
}

/**
 * Grows from nothing inside the field's end. Grey and disabled until the sentence has a role; then ink, inside a
 * spinning ring of the orb's colors.
 */
@Composable
private fun SendButton(canSend: Boolean, onSend: () -> Unit, fade: State<Float>, grow: State<Float>) {
    Box(
        modifier = Modifier
            .layout { measurable, constraints ->
                val width = (SEND.toPx() * grow.value.coerceAtLeast(0f)).toInt()
                val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = SEND.roundToPx()))
                layout(width, placeable.height) { placeable.place((width - placeable.width) / 2, 0) }
            }
            .size(SEND)
            .graphicsLayer {
                alpha = fade.value
                val scale = lerp(SEND_START_SCALE, 1f, grow.value)
                scaleX = scale
                scaleY = scale
                renderEffect = blur(BLUR.toPx() * (1f - fade.value))
            },
        contentAlignment = Alignment.Center,
    ) {
        if (canSend) Ring()
        // A plain circle, not IconButton, which would pad itself to 48 and spill out of the 48-tall field.
        val label = stringResource(R.string.get_started_send)
        Box(
            modifier = Modifier
                .size(SEND - RING * 2)
                .clip(CircleShape)
                .background(
                    if (canSend) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceVariant,
                )
                .clickable(enabled = canSend, role = Role.Button, onClick = onSend)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_send),
                contentDescription = null,
                Modifier.size(SEND_ICON),
                tint = if (canSend) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The orb's colors turning around the send button. It runs only while shown, so a disabled button costs nothing. */
@Composable
private fun Ring() {
    val colors = JobFlowTheme.tokens.orbColors
    val spin = rememberInfiniteTransition(label = "ring").animateFloat(
        0f,
        FULL_TURN,
        infiniteRepeatable(tween(RING_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    )
    Box(
        Modifier
            .size(SEND)
            .graphicsLayer { rotationZ = spin.value }
            .clip(CircleShape)
            .drawBehind { drawRect(Brush.sweepGradient(colors + colors.first())) },
    )
}

/** Takes [inset] off the end, read while measuring: the field relayouts each frame of the morph, never recomposes. */
private fun Modifier.endInset(inset: () -> Dp) = layout { measurable, constraints ->
    val width = (constraints.maxWidth - inset().roundToPx()).coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(0, 0) }
}

// Blur needs Android 12; below it the morph is fade only.
private fun blur(radius: Float) =
    if (radius > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BlurEffect(radius, radius) else null

private val CONTROL = 48.dp
private val SEND = 40.dp
private val RING = 2.dp
private val SEND_ICON = 18.dp
private val MIC_TRAVEL = 40.dp
private val BLUR = 6.dp
private const val MIC_SCALE = 0.6f
private const val SEND_START_SCALE = 0.4f
private const val OVERSHOOT = 0.6f
private const val FADE_MILLIS = 220
private const val RING_MILLIS = 1600
private const val FULL_TURN = 360f
