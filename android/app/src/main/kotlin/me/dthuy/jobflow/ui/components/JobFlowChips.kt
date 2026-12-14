package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
