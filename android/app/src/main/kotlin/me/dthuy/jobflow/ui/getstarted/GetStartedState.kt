package me.dthuy.jobflow.ui.getstarted

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.domain.preferences.PartKind
import me.dthuy.jobflow.domain.preferences.SentenceParser

/**
 * What the screen gets from outside: the send and its progress. A ViewModel fills it when the screen is wired;
 * until then
 * previews and tests do. Counts stay null until the backend reports them, and the screen never makes one up.
 */
@Immutable
data class GetStartedState(
    val sending: Boolean = false,
    val considered: Int? = null,
    val matched: Int? = null,
    val error: UiError? = null,
)

/**
 * The sentence being written, which belongs to the screen alone: the text, the part whose options show, and what the
 * parser reads in it. The text survives rotation and process death through [TextFieldState]'s own saver.
 */
@Stable
class SentenceState(val text: TextFieldState) {
    /** Recomputed only when the text changes, however often the screen recomposes. */
    val parsed by derivedStateOf { SentenceParser.parse(text.text.toString()) }

    /** The missing part whose options show above the composer. */
    var gap by mutableStateOf<PartKind?>(null)
        private set

    fun showOptions(kind: PartKind?) {
        gap = kind
    }

    /** One tap on an option adds it to the end of the sentence. */
    fun append(option: String) {
        val base = text.text.toString().trimEnd().trimEnd(',').trimEnd()
        text.setTextAndPlaceCursorAtEnd(if (base.isEmpty()) option else "$base, $option")
        gap = null
    }

    fun replace(sentence: String) {
        text.setTextAndPlaceCursorAtEnd(sentence)
        gap = null
    }
}

@Composable
fun rememberSentenceState(initial: String = ""): SentenceState {
    val text = rememberTextFieldState(initial)
    return remember(text) { SentenceState(text) }
}
