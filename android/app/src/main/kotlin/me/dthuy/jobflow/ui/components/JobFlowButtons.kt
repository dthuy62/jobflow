// One file per component group, named after the group on the design system canvas, not after its one enum.
@file:Suppress("MatchingDeclarationName")

package me.dthuy.jobflow.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTone
import me.dthuy.jobflow.ui.theme.Spacing

/**
 * Vivid button sizes. ExtraSmall (28) is a row's own action, so a 64 row keeps its height; Small (40, Material 3
 * Expressive small) is the default for actions in cards; Medium (48, one step under M3E medium to keep Vivid
 * compact) is for a screen's one main call to action. Every size keeps a 48 dp touch target.
 */
enum class JobFlowButtonSize(val height: Dp, val horizontalPadding: Dp, val iconSize: Dp) {
    ExtraSmall(28.dp, 10.dp, 14.dp),
    Small(40.dp, Spacing.md, 20.dp),
    Medium(48.dp, Spacing.lg, 20.dp),
}

/** Material's filled button: the main action on a screen, an ink pill. */
@Composable
fun JobFlowButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: JobFlowButtonSize = JobFlowButtonSize.Small,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    ButtonBase(
        onClick = onClick,
        modifier = modifier,
        size = size,
        enabled = enabled,
        loading = loading,
        label = { ButtonLabel(text, icon, size) },
        colors =
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.outlineVariant,
            disabledContentColor = JobFlowTheme.tokens.disabled,
        ),
    )
}

/**
 * Material's filled tonal button: a second action next to a filled one, or a row's own action. Field-colored by
 * default; a [tone] colors it, like the AI's violet on "Score".
 */
// Material's own buttons take as many; splitting them into a holder would only hide the call's shape.
@Suppress("LongParameterList")
@Composable
fun JobFlowTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: JobFlowButtonSize = JobFlowButtonSize.Small,
    icon: ImageVector? = null,
    tone: JobFlowTone? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    ButtonBase(
        onClick = onClick,
        modifier = modifier,
        size = size,
        enabled = enabled,
        loading = loading,
        label = { ButtonLabel(text, icon, size) },
        colors =
        ButtonDefaults.buttonColors(
            containerColor = tone?.container ?: JobFlowTheme.tokens.field,
            contentColor = tone?.content ?: MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = JobFlowTheme.tokens.field,
            disabledContentColor = JobFlowTheme.tokens.disabled,
        ),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ButtonBase(
    onClick: () -> Unit,
    modifier: Modifier,
    size: JobFlowButtonSize,
    enabled: Boolean,
    loading: Boolean,
    colors: ButtonColors,
    label: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) PRESSED_SCALE else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "press",
    )
    val loadingLabel = stringResource(R.string.loading)
    Button(
        // A loading button stays enabled-looking but ignores taps, so it keeps its width and color.
        onClick = { if (!loading) onClick() },
        modifier =
        modifier
            .height(size.height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }.focusRing(focused, MaterialTheme.colorScheme.primary)
            .semantics { if (loading) stateDescription = loadingLabel },
        enabled = enabled,
        shape = CircleShape,
        colors = colors,
        contentPadding = PaddingValues(horizontal = size.horizontalPadding),
        interactionSource = interactions,
    ) {
        Box(contentAlignment = Alignment.Center) {
            // The label stays laid out but invisible while loading, so the button keeps its width.
            Box(modifier = Modifier.alpha(if (loading) 0f else 1f)) { label() }
            if (loading) {
                LoadingIndicator(
                    modifier = Modifier.size(size.iconSize + Spacing.xs),
                    color = LocalContentColor.current,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ButtonLabel(text: String, icon: ImageVector?, size: JobFlowButtonSize) {
    val small = size == JobFlowButtonSize.ExtraSmall
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (small) Spacing.xs else Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(size.iconSize))
        // A new label cross-fades in, so a button that changes its action does not snap.
        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        AnimatedContent(
            targetState = text,
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            label = "label",
        ) { label ->
            Text(
                text = label,
                style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** A 2 dp ring drawn 2 dp outside a pill, so focus shows on white and on the gradient alike. */
private fun Modifier.focusRing(focused: Boolean, color: Color): Modifier = drawBehind {
    if (!focused) return@drawBehind
    val gap = 3.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(-gap, -gap),
        size = Size(size.width + gap * 2, size.height + gap * 2),
        cornerRadius = CornerRadius(size.height / 2 + gap),
        style = Stroke(width = 2.dp.toPx()),
    )
}

private const val PRESSED_SCALE = 0.97f

@Preview(showBackground = true)
@Composable
private fun JobFlowButtonsPreview() {
    JobFlowTheme {
        Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            JobFlowButton(text = "Tiếp tục", onClick = {}, size = JobFlowButtonSize.Medium)
            JobFlowButton(text = "Đánh giá", onClick = {
            }, icon = Icons.Default.Add)
            JobFlowButton(text = "Tiếp tục", onClick = {}, loading = true)
            JobFlowButton(text = "Tiếp tục", onClick = {}, enabled = false)
            JobFlowTonalButton(text = "Để sau", onClick = {})
        }
    }
}
