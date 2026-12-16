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

// The canvas's dense scale: Regular by default, Medium for names and labels, SemiBold for titles, no Bold. Google Sans
// Flex runs large, so weight, not size, carries the hierarchy, and negative tracking is kept for 22 sp and up.
val Typography =
    Typography(
        displayLarge = style(57, 64, FontWeight.SemiBold, -0.03f),
        displayMedium = style(45, 52, FontWeight.SemiBold, -0.03f),
        displaySmall = style(36, 44, FontWeight.SemiBold, -0.025f),
        headlineLarge = style(32, 40, FontWeight.SemiBold, -0.02f),
        headlineMedium = style(28, 36, FontWeight.SemiBold, -0.02f),
        headlineSmall = style(22, 30, FontWeight.SemiBold, -0.015f),
        titleLarge = style(18, 24, FontWeight.SemiBold),
        titleMedium = style(15, 22, FontWeight.Medium),
        titleSmall = style(14, 20, FontWeight.Medium),
        bodyLarge = style(16, 24, FontWeight.Normal),
        bodyMedium = style(14, 20, FontWeight.Normal),
        bodySmall = style(13, 18, FontWeight.Normal),
        labelLarge = style(14, 20, FontWeight.Medium),
        labelMedium = style(12, 16, FontWeight.Medium),
        labelSmall = style(11, 16, FontWeight.Medium),
    )
