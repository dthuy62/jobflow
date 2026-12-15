package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import me.dthuy.jobflow.ui.theme.JobFlowTheme

/** The AI orb, drawn only: the orb colors around a soft white highlight. Decorative; label it where it means work. */
@Composable
fun JobFlowOrb(modifier: Modifier = Modifier) {
    val colors = JobFlowTheme.tokens.orbColors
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

private const val ORB_HIGHLIGHT = 0.9f
private const val ORB_LIGHT_X = 0.32f
private const val ORB_LIGHT_Y = 0.28f
