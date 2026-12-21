package me.dthuy.jobflow.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.theme.Spacing

/**
 * The app's snackbar: a dark glass pill with [icon] in a white disc, the message, then [actionLabel] as a quiet text
 * button or, without one, a close button when [onDismiss] is set. Put it in a `SnackbarHost`, whose live region lets
 * screen readers announce it.
 */
@Composable
fun JobFlowSnackbar(
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Filled.Check,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    onDismiss: (() -> Unit)? = null,
) {
    val ink = MaterialTheme.colorScheme.inverseSurface
    val onInk = MaterialTheme.colorScheme.inverseOnSurface
    // A pill at one line; at 22 dp corners a two-line error stays a soft card instead of a stadium.
    val shape = RoundedCornerShape(MIN_HEIGHT / 2)
    val hasTrailing = actionLabel != null || onDismiss != null
    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(Spacing.ms, shape, ambientColor = ink, spotColor = ink)
            // Opaque: Compose cannot blur what is behind, so see-through would let text show through. A lighter top
            // edge gives the glass look instead.
            .background(Brush.verticalGradient(listOf(lerp(ink, onInk, 0.14f), ink)), shape)
            .border(1.dp, onInk.copy(alpha = 0.12f), shape)
            .heightIn(min = MIN_HEIGHT)
            .padding(start = Spacing.sm + Spacing.xs, end = if (hasTrailing) Spacing.xs else Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm + Spacing.xs / 2),
    ) {
        Box(Modifier.size(DISC).background(onInk, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(GLYPH), tint = ink)
        }
        Text(
            text = message,
            modifier = Modifier.weight(1f).padding(vertical = Spacing.sm),
            style = MaterialTheme.typography.bodySmall,
            color = onInk,
        )
        when {
            actionLabel != null -> TextButton(onClick = onAction, modifier = Modifier.heightIn(min = TOUCH_TARGET)) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium, color = onInk.copy(alpha = 0.72f))
            }
            onDismiss != null -> IconButton(onClick = onDismiss, modifier = Modifier.size(TOUCH_TARGET)) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.snackbar_dismiss),
                    modifier = Modifier.size(GLYPH),
                    tint = onInk.copy(alpha = 0.72f),
                )
            }
        }
    }
}

/** Draws what a `SnackbarHostState` shows: `SnackbarHost(state) { JobFlowSnackbar(it) }`. */
@Composable
fun JobFlowSnackbar(data: SnackbarData, modifier: Modifier = Modifier, icon: ImageVector = Icons.Filled.Check) {
    JobFlowSnackbar(
        message = data.visuals.message,
        modifier = modifier,
        icon = icon,
        actionLabel = data.visuals.actionLabel,
        onAction = data::performAction,
        onDismiss = if (data.visuals.withDismissAction) data::dismiss else null,
    )
}

private val TOUCH_TARGET = 48.dp
private val MIN_HEIGHT = 44.dp
private val DISC = 20.dp
private val GLYPH = 14.dp
