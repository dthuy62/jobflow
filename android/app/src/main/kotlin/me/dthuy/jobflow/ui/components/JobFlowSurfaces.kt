package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.PanelShadow
import me.dthuy.jobflow.ui.theme.Spacing

private val PanelContactShadow =
    Shadow(radius = 2.dp, color = PanelShadow, offset = DpOffset(0.dp, 1.dp), alpha = 0.04f)
private val PanelAmbientShadow =
    Shadow(radius = 24.dp, color = PanelShadow, offset = DpOffset(0.dp, 8.dp), alpha = 0.06f)

/**
 * The composer's glass: the translucent field color, a hairline of white light and the panel's shadow. Not the
 * navigation's real backdrop blur, which is kept for the bar (UX spec, Glass navigation).
 */
fun Modifier.jobFlowGlass(shape: Shape, color: Color): Modifier = this
    .dropShadow(shape, PanelAmbientShadow)
    .background(color, shape)
    .border(1.dp, Color.White.copy(alpha = GLASS_EDGE), shape)

private const val GLASS_EDGE = 0.85f

/**
 * A grouped block of content, a Material card: radius 20, padding 12 (the adaptive design's density), 12 between
 * rows. On the gradient it keeps the
 * default translucent panel, lifted by a faint violet shadow.
 */
@Composable
fun JobFlowCard(
    modifier: Modifier = Modifier,
    containerColor: Color = JobFlowTheme.tokens.panel,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.largeIncreased
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .dropShadow(shape, PanelContactShadow)
            .dropShadow(shape, PanelAmbientShadow),
        shape = shape,
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.ms),
            verticalArrangement = Arrangement.spacedBy(Spacing.ms),
            content = content,
        )
    }
}

/**
 * One row-sized card: radius 16, padding 12, the panel's shadow. Inside it, nested shapes use 16 − 12 = 4. With
 * [onClick] the whole card is one button and its ripple keeps the card's shape.
 */
@Composable
fun JobFlowCompactCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentPadding: PaddingValues = PaddingValues(Spacing.ms),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    val cardModifier = modifier
        .fillMaxWidth()
        .dropShadow(shape, PanelContactShadow)
        .dropShadow(shape, PanelAmbientShadow)
    val body = @Composable {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            content = content,
        )
    }
    if (onClick == null) {
        Surface(modifier = cardModifier, shape = shape, color = containerColor, content = body)
    } else {
        Surface(onClick = onClick, modifier = cardModifier, shape = shape, color = containerColor, content = body)
    }
}

/** A quiet section label: small, Medium, upper case, in the secondary ink, so it orders the page without shouting. */
@Composable
fun JobFlowSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.labelLarge.copy(letterSpacing = SECTION_TRACKING),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Where a row sits in its group, which decides its rounded corners and whether a divider runs above it. */
enum class JobFlowListPosition {
    Only,
    First,
    Middle,
    Last,
    ;

    companion object {
        fun of(index: Int, count: Int): JobFlowListPosition = when {
            count == 1 -> Only
            index == 0 -> First
            index == count - 1 -> Last
            else -> Middle
        }
    }
}

/**
 * One row of an inset grouped list: rows of a group touch, share one radius-20 outline and are split by a hairline
 * that starts at [dividerInset], so a list reads as one block instead of a stack of cards. Each row is its own item,
 * so a lazy list keeps recycling them. Flat by design: a shadow per row would draw seams between them.
 */
@Composable
fun JobFlowListItem(
    position: JobFlowListPosition,
    modifier: Modifier = Modifier,
    dividerInset: Dp = 0.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val radius = GROUP_RADIUS
    val top = if (position == JobFlowListPosition.Only || position == JobFlowListPosition.First) radius else 0.dp
    val bottom = if (position == JobFlowListPosition.Only || position == JobFlowListPosition.Last) radius else 0.dp
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    val divider = JobFlowTheme.tokens.hairline
    val hasDivider = position == JobFlowListPosition.Middle || position == JobFlowListPosition.Last
    val body = @Composable {
        Row(
            modifier = Modifier
                .drawBehind {
                    if (hasDivider) {
                        val start = if (layoutDirection == LayoutDirection.Ltr) dividerInset.toPx() else 0f
                        val end = size.width - if (layoutDirection == LayoutDirection.Ltr) 0f else dividerInset.toPx()
                        drawRect(divider, Offset(start, 0f), Size(end - start, HAIRLINE.toPx()))
                    }
                }
                .heightIn(min = GROUP_ROW_HEIGHT)
                .padding(horizontal = Spacing.md, vertical = Spacing.ms),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.ms),
            content = content,
        )
    }
    val color = MaterialTheme.colorScheme.surface
    if (onClick == null) {
        Surface(modifier = modifier.fillMaxWidth(), shape = shape, color = color, content = body)
    } else {
        Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, color = color, content = body)
    }
}

private val SECTION_TRACKING = 0.04.em
private val GROUP_RADIUS = 20.dp
private val GROUP_ROW_HEIGHT = 64.dp
private val HAIRLINE = 1.dp
