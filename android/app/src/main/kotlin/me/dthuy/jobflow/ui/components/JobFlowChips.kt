package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.ui.theme.JobFlowTone
import me.dthuy.jobflow.ui.theme.Spacing

/** A small status label: height 24, a full pill like every control, colored by its [tone]. */
@Composable
fun JobFlowStatusTag(text: String, tone: JobFlowTone, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tone.container,
        contentColor = tone.content,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = Spacing.ms, vertical = Spacing.xs),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/**
 * A Material 3 chip: 32 tall, radius 8, its label centred with 16 at the sides (8 before an 18 dp [icon]).
 * A [dashed] chip is only an outline, for something still missing. With [onClick] it keeps a 48 dp touch target, as
 * Material chips do.
 */
@Composable
fun JobFlowChip(
    text: String,
    tone: JobFlowTone,
    modifier: Modifier = Modifier,
    dashed: Boolean = false,
    icon: Painter? = null,
    onClick: (() -> Unit)? = null,
) {
    val shape = MaterialTheme.shapes.small
    Row(
        modifier = modifier
            .then(if (onClick != null) Modifier.minimumInteractiveComponentSize() else Modifier)
            .height(CHIP_HEIGHT)
            .clip(shape)
            .then(if (dashed) Modifier.dashedOutline(tone.content) else Modifier.background(tone.container))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(start = if (icon != null) Spacing.sm else Spacing.md, end = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, Modifier.size(CHIP_ICON), tint = tone.content)
        Text(
            text = text,
            color = if (dashed) MaterialTheme.colorScheme.onSurface else tone.content,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun Modifier.dashedOutline(color: Color) = drawBehind {
    val width = DASH_WIDTH.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(width / 2, width / 2),
        size = Size(size.width - width, size.height - width),
        cornerRadius = CornerRadius(CHIP_RADIUS.toPx()),
        style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH.toPx(), DASH_GAP.toPx()))),
    )
}

private val CHIP_HEIGHT = 32.dp
private val CHIP_ICON = 18.dp
private val CHIP_RADIUS = 8.dp
private val DASH_WIDTH = 1.5.dp
private val DASH = 6.dp
private val DASH_GAP = 4.dp
