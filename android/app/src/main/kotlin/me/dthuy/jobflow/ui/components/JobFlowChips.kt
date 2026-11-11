package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.ui.theme.JobFlowTone
import me.dthuy.jobflow.ui.theme.Spacing

/** A small status label: height 24, radius 8, colored by its [tone]. */
@Composable
fun JobFlowStatusTag(text: String, tone: JobFlowTone, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = tone.container,
        contentColor = tone.content,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
