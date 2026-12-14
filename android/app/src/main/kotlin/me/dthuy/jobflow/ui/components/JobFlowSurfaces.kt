package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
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
 * A grouped block of content: radius 28, padding 16. On the gradient it keeps the default translucent panel, lifted by
 * a faint violet shadow.
 */
@Composable
fun JobFlowPanel(
    modifier: Modifier = Modifier,
    containerColor: Color = JobFlowTheme.tokens.panel,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.extraLarge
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

@Composable
fun JobFlowSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text = text, modifier = modifier, style = MaterialTheme.typography.titleMedium)
}
