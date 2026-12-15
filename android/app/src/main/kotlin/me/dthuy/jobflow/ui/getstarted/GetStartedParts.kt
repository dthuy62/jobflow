package me.dthuy.jobflow.ui.getstarted

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.preferences.ParsedSentence
import me.dthuy.jobflow.domain.preferences.PartKind
import me.dthuy.jobflow.ui.components.jobFlowGlass
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTokens
import me.dthuy.jobflow.ui.theme.JobFlowTone
import me.dthuy.jobflow.ui.theme.Spacing

/** The sentence, large, with each understood part tinted as it is typed, and a chip per part below it. */
@Composable
internal fun Understanding(parsed: ParsedSentence, state: GetStartedState, onAdd: (PartKind) -> Unit) {
    val tokens = JobFlowTheme.tokens
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = Spacing.md + ORB_TYPING + Spacing.md, bottom = BOTTOM_ROOM)
            .padding(horizontal = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(tinted(parsed, tokens), style = MaterialTheme.typography.headlineMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            PartKind.entries.forEach { kind ->
                // The words as typed; a guessed role asks rather than asserts.
                val value = parsed.textOf(kind)?.let { if (parsed.isGuessed(kind)) "$it?" else it }
                // Keyed by what it shows, so a chip that fills in pops in again.
                androidx.compose.runtime.key(kind, value != null) {
                    when {
                        value != null -> PopIn { FilledChip(kind, value, tokens.tone(kind)) }
                        // Nothing to suggest for what to leave out: it is only ever typed.
                        kind != PartKind.EXCLUDE -> GapChip(kind, tokens.tone(kind), onClick = { onAdd(kind) })
                    }
                }
            }
        }
        state.error?.let {
            Text(
                stringResource(it.message),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun tinted(parsed: ParsedSentence, tokens: JobFlowTokens): AnnotatedString = buildAnnotatedString {
    append(parsed.text)
    parsed.parts.forEach { part ->
        val tone = tokens.tone(part.kind)
        addStyle(SpanStyle(color = tone.content, background = tone.container), part.start, part.end)
    }
}

@Composable
private fun FilledChip(kind: PartKind, value: String, tone: JobFlowTone) {
    val label = stringResource(kind.label)
    Text(
        value,
        Modifier
            .semantics(mergeDescendants = true) { contentDescription = "$label: $value" }
            .background(tone.container, CircleShape)
            .heightIn(min = CHIP)
            .padding(horizontal = Spacing.ms, vertical = Spacing.xs),
        color = tone.content,
        style = MaterialTheme.typography.labelLarge,
    )
}

/** A dashed "+ Salary" for a part not said yet. 32 tall to the eye, 48 to the finger. */
@Composable
private fun GapChip(kind: PartKind, tone: JobFlowTone, onClick: () -> Unit) {
    val label = stringResource(kind.label)
    val description = stringResource(R.string.get_started_add_part_label, label)
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .heightIn(min = CHIP)
            .drawBehind {
                drawRoundRect(
                    tone.content,
                    cornerRadius = CornerRadius(size.height / 2),
                    style = Stroke(
                        DASH_WIDTH.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH.toPx(), GAP.toPx())),
                    ),
                )
            }
            .padding(horizontal = Spacing.ms, vertical = Spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.get_started_add_part, label), style = MaterialTheme.typography.labelLarge)
    }
}

/** Pops in from 60% with a slight overshoot, once, when it enters. */
@Composable
private fun PopIn(content: @Composable () -> Unit) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, spring(POP_BOUNCE, Spring.StiffnessMedium)) }
    Box(
        Modifier.graphicsLayer {
            alpha = shown.value.coerceIn(0f, 1f)
            val scale = lerp(POP_FROM, 1f, shown.value)
            scaleX = scale
            scaleY = scale
        },
    ) { content() }
}

@Composable
internal fun Shortcuts(onUploadCv: () -> Unit, onSample: (String) -> Unit) {
    Column(
        Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Shortcut(
            stringResource(R.string.get_started_upload_cv),
            onUploadCv,
            Modifier.fillMaxWidth(),
            icon = R.drawable.ic_upload,
        )
        stringArrayResource(R.array.get_started_samples).forEach { sample ->
            Shortcut(stringResource(R.string.get_started_sample, sample), { onSample(sample) }, Modifier.fillMaxWidth())
        }
    }
}

/** One tap adds the option to the sentence. "+ Role" has none: it focuses the field instead. */
@Composable
internal fun Options(gap: PartKind, onPick: (String) -> Unit) {
    val options = gap.options?.let { stringArrayResource(it) } ?: return
    FlowRow(
        Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        options.forEach { option -> Shortcut(option, { onPick(option) }) }
    }
}

@Composable
private fun Shortcut(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Int? = null) {
    Row(
        modifier
            .heightIn(min = SHORTCUT)
            .jobFlowGlass(CircleShape, JobFlowTheme.tokens.panel)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        icon?.let { Icon(painterResource(it), contentDescription = null, Modifier.size(ICON)) }
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** While sending: what the backend has reported, and nothing it has not. */
@Composable
internal fun Progress(state: GetStartedState) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.lg).semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            state.considered?.let { pluralStringResource(R.plurals.get_started_considered, it, it) }
                ?: stringResource(R.string.get_started_finding),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.matched?.let {
            Text(
                pluralStringResource(R.plurals.get_started_matched, it, it),
                style = MaterialTheme.typography.displaySmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal fun JobFlowTokens.tone(kind: PartKind): JobFlowTone = when (kind) {
    PartKind.ROLE -> role
    PartKind.LEVEL -> level
    PartKind.PLACE -> place
    PartKind.MODE -> mode
    PartKind.SALARY -> salary
    PartKind.EXCLUDE -> exclude
}

@get:StringRes
private val PartKind.label: Int
    get() = when (this) {
        PartKind.ROLE -> R.string.get_started_part_role
        PartKind.LEVEL -> R.string.get_started_part_level
        PartKind.PLACE -> R.string.get_started_part_place
        PartKind.MODE -> R.string.get_started_part_mode
        PartKind.SALARY -> R.string.get_started_part_salary
        PartKind.EXCLUDE -> R.string.get_started_part_exclude
    }

@get:ArrayRes
private val PartKind.options: Int?
    get() = when (this) {
        PartKind.LEVEL -> R.array.get_started_options_level
        PartKind.PLACE -> R.array.get_started_options_place
        PartKind.MODE -> R.array.get_started_options_mode
        PartKind.SALARY -> R.array.get_started_options_salary
        PartKind.ROLE, PartKind.EXCLUDE -> null
    }

private val CHIP = 32.dp
private val SHORTCUT = 48.dp
private val ICON = 20.dp
private val DASH_WIDTH = 1.5.dp
private val DASH = 6.dp
private val GAP = 4.dp

// Room kept under the sentence for the options and the composer, so its end can scroll above them.
private val BOTTOM_ROOM = 160.dp
private const val POP_FROM = 0.6f
private const val POP_BOUNCE = 0.55f
