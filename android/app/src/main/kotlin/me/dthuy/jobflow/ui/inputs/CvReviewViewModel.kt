package me.dthuy.jobflow.ui.inputs

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.common.map
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.repository.CvRepository

/** [unsaved]: this device holds text the server does not have yet. */
@Immutable
data class CvReviewUiState(val status: CvReviewStatus = CvReviewStatus.Loading, val unsaved: Boolean = false)

sealed interface CvReviewStatus {
    data object Loading : CvReviewStatus

    data class LoadFailed(val error: DataSourceError) : CvReviewStatus

    /** The text is on screen. [saveError]: why the last save failed; the text is still the draft. */
    data class Ready(val saving: Boolean = false, val saveError: DataSourceError? = null) : CvReviewStatus

    /** The server has the text: the screen closes. */
    data object Saved : CvReviewStatus

    /** The draft is gone: the screen closes, and the card shows the saved CV again or none. */
    data object Discarded : CvReviewStatus
}

/** MVVM-lite: one UiState, the text field's own state, and plain functions. */
@HiltViewModel
class CvReviewViewModel @Inject constructor(private val repository: CvRepository) : ViewModel() {
    /**
     * The CV's text. It lives here and in the draft, never in [uiState] or the saved instance state: state gets
     * logged, and a long CV is more than the system keeps for a restore. After process death it comes back from
     * the draft.
     */
    val text = TextFieldState()

    private val _uiState = MutableStateFlow(CvReviewUiState())
    val uiState: StateFlow<CvReviewUiState> = _uiState.asStateFlow()
    private var edits: Job? = null

    init {
        load()
        viewModelScope.launch {
            repository.draft.collect { draft -> _uiState.update { it.copy(unsaved = draft != null) } }
        }
    }

    fun onRetry() = load()

    fun onSave() {
        val ready = _uiState.value.status as? CvReviewStatus.Ready ?: return
        if (ready.saving || text.text.isBlank()) return
        viewModelScope.launch {
            show(CvReviewStatus.Ready(saving = true))
            val next = repository.save(text.text.toString()).fold(
                onLeft = { CvReviewStatus.Ready(saveError = it) },
                onRight = { CvReviewStatus.Saved },
            )
            show(next)
        }
    }

    fun onDiscard() {
        val ready = _uiState.value.status as? CvReviewStatus.Ready ?: return
        if (ready.saving) return
        viewModelScope.launch {
            // A draft write still on its way would bring the row back after the delete.
            edits?.cancelAndJoin()
            repository.discardDraft().fold(
                onLeft = {
                    watchEdits()
                    show(CvReviewStatus.Ready(saveError = it))
                },
                onRight = { show(CvReviewStatus.Discarded) },
            )
        }
    }

    private fun load() {
        viewModelScope.launch {
            show(CvReviewStatus.Loading)
            // The draft is newer than what the server holds, so it comes first.
            val draft = repository.draft.first()
            val loaded = draft?.right() ?: repository.get().map { it?.markdown.orEmpty() }
            loaded.fold(onLeft = { show(CvReviewStatus.LoadFailed(it)) }, onRight = ::edit)
        }
    }

    private fun edit(markdown: String) {
        // The cursor at the start: a review reads from the top.
        text.edit {
            replace(0, length, markdown)
            placeCursorBeforeCharAt(0)
        }
        show(CvReviewStatus.Ready())
        watchEdits()
    }

    private fun watchEdits() {
        edits?.cancel()
        edits = viewModelScope.launch {
            // Every edit goes to the draft at once; while one write runs, only the newest text waits. The first
            // value is the text already on screen, which is no edit. A write that fails costs only the safety net:
            // the text is still on screen and Save still sends it.
            snapshotFlow { text.text.toString() }.drop(1).conflate().collect { repository.saveDraft(it) }
        }
    }

    private fun show(status: CvReviewStatus) = _uiState.update { it.copy(status = status) }
}
