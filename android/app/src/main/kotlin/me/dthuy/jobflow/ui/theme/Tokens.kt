package me.dthuy.jobflow.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** A background and the text or icon color that reads on it. */
@Immutable
data class JobFlowTone(val container: Color, val content: Color)

/** What the design needs and `MaterialTheme` has no slot for. Read it through `JobFlowTheme.tokens`. */
@Immutable
data class JobFlowTokens(
    val screenGradient: Brush,
    val panel: Color,
    val field: Color,
    val quiet: Color,
    val disabled: Color,
    val orbColors: List<Color>,
    val role: JobFlowTone,
    val level: JobFlowTone,
    val place: JobFlowTone,
    val mode: JobFlowTone,
    val salary: JobFlowTone,
    val exclude: JobFlowTone,
    val applied: JobFlowTone,
    val interview: JobFlowTone,
    val rejected: JobFlowTone,
    val skipped: JobFlowTone,
    val ai: JobFlowTone,
    val warning: JobFlowTone,
)

private val Blue = JobFlowTone(Color(0xFFDBEAFE), Color(0xFF1E40AF))
private val Violet = JobFlowTone(Color(0xFFF3E8FF), Color(0xFF5B21B6))
private val Green = JobFlowTone(Color(0xFFDCFCE7), Color(0xFF166534))
private val Rose = JobFlowTone(Color(0xFFFFE4E6), Color(0xFF9F1239))
private val Amber = JobFlowTone(Color(0xFFFEF3C7), Color(0xFF92400E))

internal val VividTokens =
    JobFlowTokens(
        screenGradient =
        Brush.verticalGradient(
            0.00f to Color(0xFFFFFFFF),
            0.12f to Color(0xFFFFF8C9),
            0.32f to Color(0xFFFFE24A),
            0.56f to Color(0xFFFFB02E),
            0.80f to Color(0xFFFF5C8A),
            1.00f to Color(0xFFB23CE6),
        ),
        panel = Panel,
        field = Field,
        quiet = Quiet,
        disabled = Disabled,
        orbColors = OrbColors,
        role = Blue,
        level = Violet,
        place = Green,
        mode = JobFlowTone(Color(0xFFCFFAFE), Color(0xFF155E75)),
        salary = Amber,
        exclude = Rose,
        applied = Blue,
        interview = Green,
        rejected = Rose,
        skipped = JobFlowTone(Field, InkVariant),
        ai = Violet,
        warning = Amber,
    )

internal val LocalJobFlowTokens = staticCompositionLocalOf { VividTokens }
