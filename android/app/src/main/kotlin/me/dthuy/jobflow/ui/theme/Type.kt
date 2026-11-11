package me.dthuy.jobflow.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import me.dthuy.jobflow.R

/**
 * One Google Sans Flex variable file serves every style: each style sets its weight and an optical size equal to its
 * font size, so large titles get the tighter display cut and small text the more open one.
 */
private fun style(size: Int, line: Int, weight: FontWeight, tracking: Float = 0f): TextStyle {
    val family =
        FontFamily(
            Font(
                R.font.google_sans_flex,
                weight,
                variationSettings =
                FontVariation.Settings(FontVariation.weight(weight.weight), FontVariation.opticalSizing(size.sp)),
            ),
        )
    return TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = tracking.em,
    )
}

// Sizes match the "Token" board of the design system canvas; unused roles still get the family.
val Typography =
    Typography(
        displayLarge = style(57, 64, FontWeight.Bold, -0.035f),
        displayMedium = style(45, 52, FontWeight.Bold, -0.035f),
        displaySmall = style(36, 44, FontWeight.Bold, -0.035f),
        headlineLarge = style(32, 40, FontWeight.Bold, -0.03f),
        headlineMedium = style(28, 36, FontWeight.Bold, -0.03f),
        headlineSmall = style(24, 32, FontWeight.SemiBold, -0.02f),
        titleLarge = style(22, 28, FontWeight.Bold, -0.02f),
        titleMedium = style(16, 24, FontWeight.SemiBold),
        titleSmall = style(14, 20, FontWeight.SemiBold),
        bodyLarge = style(16, 24, FontWeight.Normal),
        bodyMedium = style(14, 20, FontWeight.Normal),
        bodySmall = style(12, 16, FontWeight.Normal),
        labelLarge = style(14, 20, FontWeight.SemiBold),
        labelMedium = style(12, 16, FontWeight.SemiBold),
        labelSmall = style(11, 16, FontWeight.SemiBold),
    )
