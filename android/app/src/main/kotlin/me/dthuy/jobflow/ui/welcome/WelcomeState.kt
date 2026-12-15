package me.dthuy.jobflow.ui.welcome

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest

/** Which Welcome button was tapped, so only that one shows progress. */
enum class WelcomeAction { GOOGLE, GUEST }

/**
 * What only the Welcome screen cares about: whether the sheet is open, the slide, and their animations. The ViewModel
 * never sees it, so wiring data in does not touch it (state hoisting: UI element state stays in the UI).
 */
@Stable
class WelcomeState(expanded: Boolean, slide: Int, private val autoAdvance: Boolean) {
    var expanded by mutableStateOf(expanded)
        private set

    var slide by mutableIntStateOf(slide)
        private set

    var pending by mutableStateOf<WelcomeAction?>(null)

    /** Seekable, so predictive back can scrub the sheet closed under the user's finger. */
    val sheet = SeekableTransitionState(expanded)

    /** The current slide's share of its time, read only while drawing. */
    val slideProgress = Animatable(0f)

    fun expand() {
        expanded = true
    }

    fun collapse() {
        expanded = false
    }

    /** Plays the sheet toward [expanded], also from wherever a cancelled or finished back gesture left it. */
    suspend fun followSheet() {
        snapshotFlow { expanded }.collectLatest { sheet.animateTo(it) }
    }

    /** Slides advance while the sheet is closed; opening it pauses them, closing restarts the current one. */
    suspend fun runSlides() {
        if (!autoAdvance) return
        snapshotFlow { expanded }.collectLatest { open ->
            while (!open) {
                slideProgress.snapTo(0f)
                slideProgress.animateTo(1f, tween(SLIDE_MILLIS, easing = LinearEasing))
                slide = (slide + 1) % SLIDE_COUNT
            }
        }
    }

    companion object {
        const val SLIDE_COUNT = 3
        private const val SLIDE_MILLIS = 4_000

        fun saver(autoAdvance: Boolean) = listSaver<WelcomeState, Any>(
            save = { listOf(it.expanded, it.slide) },
            restore = { WelcomeState(it[0] as Boolean, it[1] as Int, autoAdvance) },
        )
    }
}

/** [autoAdvance] off keeps previews and screenshots still; the app always advances. */
@Composable
fun rememberWelcomeState(expanded: Boolean = false, autoAdvance: Boolean = true): WelcomeState =
    rememberSaveable(saver = WelcomeState.saver(autoAdvance)) { WelcomeState(expanded, 0, autoAdvance) }
