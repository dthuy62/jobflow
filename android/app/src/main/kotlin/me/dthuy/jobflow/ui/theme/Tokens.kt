package me.dthuy.jobflow.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale

/** A background and the text or icon color that reads on it. */
@Immutable
data class JobFlowTone(val container: Color, val content: Color)

/** A soft elliptical glow on the screen background. [center] and [radius] are fractions of the screen's size. */
@Immutable
data class JobFlowBloom(val color: Color, val center: Offset, val radius: Size)

/** A small card's gradient: [blooms] on [base]. */
@Immutable
data class JobFlowBloomFill(val base: Color, val blooms: List<JobFlowBloom>)

/** What the design needs and `MaterialTheme` has no slot for. Read it through `JobFlowTheme.tokens`. */
@Immutable
data class JobFlowTokens(
    val screenGradient: Brush,
    val screenBlooms: List<JobFlowBloom>,
    /** The Welcome card: the screen's blooms, stronger, on a warm base. */
    val heroBase: Color,
    val heroBlooms: List<JobFlowBloom>,
    /** The Tracker's job cards take these in turn, so neighbours never match. They carry no meaning. */
    val jobCards: List<JobFlowBloomFill>,
    /** The fill of a score pill. */
    val score: Brush,
    val panel: Color,
    val field: Color,
    /** The divider between rows of a grouped list: ink at 7%. */
    val hairline: Color,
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

/** One colour from the top end, one from the start, one from the bottom end, as on the Welcome card. */
private fun cardFill(base: Long, top: Long, start: Long, bottom: Long) = JobFlowBloomFill(
    base = Color(base),
    blooms = listOf(
        JobFlowBloom(Color(top), Offset(1f, 0f), Size(0.9f, 0.75f)),
        JobFlowBloom(Color(start).copy(alpha = 0.6f), Offset(0f, 0.45f), Size(0.85f, 0.65f)),
        JobFlowBloom(Color(bottom).copy(alpha = 0.8f), Offset(1f, 1f), Size(1f, 0.7f)),
    ),
)

internal val VividTokens =
    JobFlowTokens(
        // Light and airy (owner, 2026-12-14): near white, warm blooms at the top, cool at the bottom.
        screenGradient =
        Brush.verticalGradient(
            0.0f to Color(0xFFFFFFFF),
            0.4f to Color(0xFFFFFBF7),
            1.0f to Color(0xFFF8F5FF),
        ),
        screenBlooms =
        listOf(
            JobFlowBloom(Color(0x8CFFC98C), Offset(1.00f, 0.08f), Size(0.90f, 0.38f)), // peach
            JobFlowBloom(Color(0x6BFFB3D1), Offset(0.00f, 0.46f), Size(0.80f, 0.34f)), // rose
            JobFlowBloom(Color(0x7AB8A4FF), Offset(1.00f, 0.82f), Size(0.90f, 0.40f)), // lilac
            JobFlowBloom(Color(0x668CD6FF), Offset(0.00f, 1.00f), Size(0.70f, 0.30f)), // sky
        ),
        heroBase = Color(0xFFFFF9F4),
        heroBlooms =
        listOf(
            JobFlowBloom(Color(0xBFFFBE78), Offset(1.00f, 0.00f), Size(0.90f, 0.45f)), // peach
            JobFlowBloom(Color(0x8CFFA0C8), Offset(0.00f, 0.45f), Size(0.80f, 0.40f)), // rose
            JobFlowBloom(Color(0xA6A78BFA), Offset(1.00f, 0.85f), Size(1.00f, 0.45f)), // lilac
            JobFlowBloom(Color(0x8C7DD3FC), Offset(0.00f, 1.00f), Size(0.80f, 0.35f)), // sky
        ),
        jobCards =
        listOf(
            cardFill(base = 0xFFFFF3E6, top = 0xFFFFBE78, start = 0xFFFFA0C8, bottom = 0xFFA78BFA),
            cardFill(base = 0xFFEAF6FF, top = 0xFF7DD3FC, start = 0xFFA78BFA, bottom = 0xFFFFB3D1),
            cardFill(base = 0xFFF3EEFF, top = 0xFFB8A4FF, start = 0xFF7DD3FC, bottom = 0xFFFFC98C),
            cardFill(base = 0xFFFFF0F5, top = 0xFFFFA0C8, start = 0xFFFFC98C, bottom = 0xFFB8A4FF),
            cardFill(base = 0xFFEFFAFF, top = 0xFF8CD6FF, start = 0xFF86EFAC, bottom = 0xFFB8A4FF),
        ),
        score = Brush.horizontalGradient(listOf(Color(0xFFFFD978), Color(0xFFFFA8CB))),
        panel = Panel,
        field = Field,
        hairline = Color(0x1215161A),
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

/** Paints the screen background: the gradient, then each bloom fading out at 70% of its radius. */
fun Modifier.screenBackground(tokens: JobFlowTokens): Modifier =
    bloomBackground(tokens.screenGradient, tokens.screenBlooms)

/** Paints [base], then each bloom fading out at 70% of its radius. Drawn only, so it never recomposes or relayouts. */
fun Modifier.bloomBackground(base: Brush, blooms: List<JobFlowBloom>): Modifier = clipToBounds().drawBehind {
    drawRect(base)
    blooms.forEach { bloom ->
        val center = Offset(size.width * bloom.center.x, size.height * bloom.center.y)
        val radiusX = size.width * bloom.radius.width
        val radiusY = size.height * bloom.radius.height
        // A radial brush is a circle; stretching it on x gives the design's ellipse.
        scale(scaleX = radiusX / radiusY, scaleY = 1f, pivot = center) {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to bloom.color,
                    BLOOM_FADE to Color.Transparent,
                    center = center,
                    radius = radiusY,
                ),
                radius = radiusY,
                center = center,
            )
        }
    }
}

private const val BLOOM_FADE = 0.7f

internal val LocalJobFlowTokens = staticCompositionLocalOf { VividTokens }
