package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTone
import me.dthuy.jobflow.ui.theme.Spacing

/**
 * A match score in a pill. [highlighted] puts it on the score gradient, for the one job that leads a screen; otherwise
 * it sits quietly on the field color at the end of a row. [description] is what a screen reader says instead of [text].
 */
@Composable
fun JobFlowScoreBadge(text: String, description: String, modifier: Modifier = Modifier, highlighted: Boolean = false) {
    val fill = if (highlighted) {
        Modifier.background(JobFlowTheme.tokens.score, CircleShape)
    } else {
        Modifier.background(JobFlowTheme.tokens.field, CircleShape)
    }
    Text(
        text = text,
        modifier = modifier
            .semantics { contentDescription = description }
            .then(fill)
            .padding(horizontal = if (highlighted) Spacing.ms else Spacing.sm, vertical = Spacing.xs),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * A 40 tile with a name's first letter, on a tone picked from the name, so a company keeps its color on every screen
 * and every run. Decorative: the row around it says the name.
 */
@Composable
fun JobFlowLogoTile(name: String, modifier: Modifier = Modifier) {
    val tokens = JobFlowTheme.tokens
    val tones = listOf(tokens.place, tokens.level, tokens.salary, tokens.mode, tokens.role)
    val tone: JobFlowTone = tones[Math.floorMod(name.hashCode(), tones.size)]
    Box(
        modifier = modifier
            .size(LOGO_TILE)
            .clip(MaterialTheme.shapes.small)
            .background(tone.container),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = tone.content,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** The tile's size, for placeholders that keep its shape. */
val LOGO_TILE = 40.dp
