package me.dthuy.jobflow.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How much height a page has, from the window: a short page starts with its title already in the pinned bar, and a
 * very short one (a phone in landscape) also trades large cards for rows. Provided by the app's tab frame; previews and
 * tests get [Tall] unless they provide another.
 */
enum class PageHeight {
    Tall,
    Short,
    VeryShort,
    ;

    companion object {
        fun of(windowHeight: Dp): PageHeight = when {
            // Not measured yet (the first frame): the regular layout, rather than a flash of the compact one.
            windowHeight <= 0.dp -> Tall
            // Material's compact height class.
            windowHeight < 480.dp -> VeryShort
            // Below this a large title and a summary line take a quarter of the screen before any content.
            windowHeight < 700.dp -> Short
            else -> Tall
        }
    }
}

val LocalPageHeight = staticCompositionLocalOf { PageHeight.Tall }
