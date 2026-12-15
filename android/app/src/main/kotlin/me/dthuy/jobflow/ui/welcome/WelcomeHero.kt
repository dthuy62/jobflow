package me.dthuy.jobflow.ui.welcome

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowRowCard
import me.dthuy.jobflow.ui.components.JobFlowStatusTag
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.bloomBackground

private data class Slide(@param:StringRes val title: Int, @param:StringRes val body: Int)

private val Slides = listOf(
    Slide(R.string.welcome_slide_1_title, R.string.welcome_slide_1_body),
    Slide(R.string.welcome_slide_2_title, R.string.welcome_slide_2_body),
    Slide(R.string.welcome_slide_3_title, R.string.welcome_slide_3_body),
)

/**
 * The large card: brand, the slide's words, and a stack of cards that previews the product. The stack takes only the
 * room the words leave: it never covers them, and on a short screen or with large text it shrinks (see [ScaleToFit]).
 */
@Composable
internal fun WelcomeHero(slide: Int, modifier: Modifier = Modifier) {
    val tokens = JobFlowTheme.tokens
    Column(
        modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .bloomBackground(SolidColor(tokens.heroBase), tokens.heroBlooms)
            .padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg + Spacing.xs, bottom = Spacing.lg),
    ) {
        Brand()
        Spacer(Modifier.height(Spacing.ml))
        SlideWords(slide)
        // Decoration: TalkBack reads the slide's words, not sample job cards.
        PreviewStack(
            Modifier
                .weight(1f)
                .padding(top = Spacing.lg)
                .clearAndSetSemantics {},
        )
    }
}

/**
 * Every slide is laid out at once, stacked, and only the current one shows. The block is as tall as the longest slide,
 * so changing slides never moves the cards below. Alpha and offset are read while drawing only.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SlideWords(slide: Int) {
    val rise = with(LocalDensity.current) { SLIDE_RISE.toPx() }
    Box {
        Slides.forEachIndexed { index, words ->
            val shown = animateFloatAsState(
                targetValue = if (index == slide) 1f else 0f,
                animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
                label = "slide$index",
            )
            Column(
                Modifier
                    .graphicsLayer {
                        alpha = shown.value
                        translationY = rise * (1f - shown.value)
                    }.then(if (index == slide) Modifier else Modifier.clearAndSetSemantics {}),
            ) {
                Text(
                    text = stringResource(words.title),
                    modifier = Modifier.widthIn(max = 300.dp),
                    style = MaterialTheme.typography.displaySmall,
                )
                Spacer(Modifier.height(Spacing.ms))
                Text(
                    text = stringResource(words.body),
                    modifier = Modifier.widthIn(max = 280.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Brand() {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Canvas(Modifier.size(20.dp)) {
            // A four-point spark, the mark of the mockup.
            val w = size.width
            val c = w / 2
            val path = Path().apply {
                moveTo(c, 0f)
                quadraticTo(c + w * SPARK_PULL, c - w * SPARK_PULL, w, c)
                quadraticTo(c + w * SPARK_PULL, c + w * SPARK_PULL, c, w)
                quadraticTo(c - w * SPARK_PULL, c + w * SPARK_PULL, 0f, c)
                quadraticTo(c - w * SPARK_PULL, c - w * SPARK_PULL, c, 0f)
                close()
            }
            drawPath(path, ink)
        }
        Text(
            stringResource(R.string.brand_name),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun PreviewStack(modifier: Modifier = Modifier) {
    val tokens = JobFlowTheme.tokens
    // Capped: wide tilted cards would overlap on a tablet.
    ScaleToFit(modifier) {
        Column(Modifier.widthIn(max = STACK_MAX_WIDTH), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            JobFlowRowCard(Modifier.tilted(start = 4.dp, end = 20.dp, degrees = -5f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.ms),
                ) {
                    Box(
                        Modifier.size(44.dp).background(tokens.role.container, MaterialTheme.shapes.small),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("L", color = tokens.role.content, style = MaterialTheme.typography.titleMedium)
                    }
                    Column(Modifier.weight(1f)) {
                        OneLine(stringResource(R.string.welcome_preview_role), MaterialTheme.typography.titleMedium)
                        OneLine(
                            stringResource(R.string.welcome_preview_company),
                            MaterialTheme.typography.bodySmall,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = stringResource(R.string.welcome_preview_score),
                        modifier = Modifier
                            .background(tokens.score, CircleShape)
                            .padding(horizontal = Spacing.ms, vertical = Spacing.xs),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            JobFlowRowCard(Modifier.tilted(start = 32.dp, end = 0.dp, degrees = 4f)) {
                OneLine(
                    stringResource(R.string.welcome_preview_reasons),
                    MaterialTheme.typography.bodySmall,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // One row: chips that do not fit are left out, so a narrow card keeps the design's height.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), maxLines = 1) {
                    JobFlowStatusTag(stringResource(R.string.welcome_preview_reason_role), tokens.role)
                    JobFlowStatusTag(stringResource(R.string.welcome_preview_reason_remote), tokens.mode)
                    JobFlowStatusTag(stringResource(R.string.welcome_preview_reason_salary), tokens.salary)
                }
            }
            JobFlowRowCard(Modifier.tilted(start = 12.dp, end = 48.dp, degrees = -2f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.ms),
                ) {
                    Orb(tokens.orbColors, Modifier.size(36.dp))
                    OneLine(stringResource(R.string.welcome_preview_ai), MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

/** Sample text in an illustration: one line, so large fonts do not make the cards balloon. */
@Composable
private fun OneLine(text: String, style: TextStyle, color: Color = Color.Unspecified) {
    Text(text, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * Lays its one child out at full size, then, if it is taller than the room it has, draws it scaled down around its
 * bottom center so it fits exactly. All three cards always show; the scale is set on the child's layer while placing,
 * so it costs no recomposition.
 */
@Composable
private fun ScaleToFit(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val child = measurables.single().measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else child.height
        val scale = if (child.height > height) height.toFloat() / child.height else 1f
        layout(constraints.maxWidth, height) {
            child.placeWithLayer(0, height - child.height) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 1f)
            }
        }
    }
}

/** Static: the rotation is set once per layer, so it costs nothing per frame. */
private fun Modifier.tilted(start: Dp, end: Dp, degrees: Float) =
    padding(start = start, end = end).graphicsLayer { rotationZ = degrees }

/** The AI orb, drawn only: colors from [colors] around a soft white highlight. */
@Composable
private fun Orb(colors: List<Color>, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(CircleShape).drawBehind {
            drawRect(Brush.sweepGradient(colors + colors.first()))
            drawRect(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = ORB_HIGHLIGHT), Color.Transparent),
                    center = Offset(size.width * ORB_LIGHT_X, size.height * ORB_LIGHT_Y),
                    radius = size.minDimension / 2,
                ),
            )
        },
    )
}

private val STACK_MAX_WIDTH = 400.dp
private val SLIDE_RISE = 12.dp
private const val SPARK_PULL = 0.04f
private const val ORB_HIGHLIGHT = 0.9f
private const val ORB_LIGHT_X = 0.32f
private const val ORB_LIGHT_Y = 0.28f
