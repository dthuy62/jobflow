package me.dthuy.jobflow.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val VividColorScheme =
    lightColorScheme(
        primary = Ink,
        onPrimary = Color.White,
        primaryContainer = VividTokens.ai.container,
        onPrimaryContainer = VividTokens.ai.content,
        secondary = Ink,
        onSecondary = Color.White,
        secondaryContainer = Field,
        onSecondaryContainer = Ink,
        background = Background,
        onBackground = Ink,
        surface = Surface,
        onSurface = Ink,
        surfaceVariant = Field,
        onSurfaceVariant = InkVariant,
        surfaceContainerLowest = Surface,
        surfaceContainerLow = Background,
        surfaceContainer = SheetContainer,
        surfaceContainerHigh = Field,
        surfaceContainerHighest = Outline,
        outline = Muted,
        outlineVariant = Outline,
        error = Error,
        onError = Color.White,
        errorContainer = VividTokens.rejected.container,
        onErrorContainer = VividTokens.rejected.content,
        inverseSurface = Ink,
        inverseOnSurface = Color.White,
        scrim = Ink,
    )

// Material 3's shape scale: chips 8 (small), cards 12 (medium), sheets 28 (extraLarge); controls are full.
private val VividShapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        largeIncreased = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

/** The Vivid theme: Material 3 Expressive with JobFlow's colors, Google Sans Flex and extra tokens. Light only. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun JobFlowTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalJobFlowTokens provides VividTokens) {
        MaterialExpressiveTheme(
            colorScheme = VividColorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = VividShapes,
            typography = Typography,
            content = content,
        )
    }
}

/** Reads the tokens `MaterialTheme` has no slot for, the same way `MaterialTheme.colorScheme` reads colors. */
object JobFlowTheme {
    val tokens: JobFlowTokens
        @Composable @ReadOnlyComposable
        get() = LocalJobFlowTokens.current
}
