package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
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
 * A grouped block of content, a Material card: radius 20, padding 16, 12 between rows. On the gradient it keeps the
 * default translucent panel, lifted by a faint violet shadow.
 */
@Composable
fun JobFlowPanel(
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
            modifier = Modifier.padding(Spacing.md),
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
fun JobFlowRowCard(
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

@Composable
fun JobFlowSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text = text, modifier = modifier, style = MaterialTheme.typography.titleMedium)
}
