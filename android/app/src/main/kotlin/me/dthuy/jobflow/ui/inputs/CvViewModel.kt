package me.dthuy.jobflow.ui.inputs

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.domain.auth.AuthenticationService
import me.dthuy.jobflow.domain.repository.CvRepository

/**
 * [importError]: why the last picked file could not be used. The next pick clears it. [openReview]: a PDF was just
 * read; the screen opens the review once and answers with [CvViewModel.onReviewOpened].
 */
@Immutable
data class CvUiState(
    val content: CvContent = CvContent.Loading,
    val importError: DataSourceError? = null,
    val openReview: Boolean = false,
)

/** What the CV card shows. It never holds the CV's text: a summary is enough for the card, and state gets logged. */
sealed interface CvContent {
    data object Loading : CvContent

    /** The saved CV could not be loaded. */
    data class Unavailable(val error: DataSourceError) : CvContent

    data object Empty : CvContent

    /** A picked PDF is being read. */
    data object Reading : CvContent

    /** Text on this device that the server does not have yet: read from a PDF, or edited. */
    data class Draft(val words: Int) : CvContent

    data class Saved(val words: Int, val updatedAt: Instant) : CvContent
}

/**
 * MVVM-lite: one UiState and plain functions. The card shows, in this order: a read in progress, the draft on this
 * device, what the server holds.
 */
@HiltViewModel
class CvViewModel @Inject constructor(
    private val repository: CvRepository,
    private val authentication: AuthenticationService,
) : ViewModel() {
    private val saved = MutableStateFlow<CvContent>(CvContent.Loading)
    private val pick = MutableStateFlow(Pick())
    private var loading: Job? = null
    private var reading: Job? = null

    // The last picked file, to send again when the failure was not the file's.
    private var lastPicked: String? = null

    val uiState: StateFlow<CvUiState> = combine(saved, repository.draft, pick) { saved, draft, pick ->
        val content = when {
            pick.reading -> CvContent.Reading
            draft != null -> CvContent.Draft(draft.wordCount())
            else -> saved
        }
        CvUiState(content, pick.error, pick.openReview)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, CvUiState())

    init {
        // This ViewModel can outlive a session: another user must never see the last one's CV, or its read.
        viewModelScope.launch {
            authentication.session.map { it.userId }.distinctUntilChanged().collect {
                reading?.cancel()
                lastPicked = null
                pick.value = Pick()
                load()
            }
        }
        // A draft that goes was saved or discarded on the review screen, so the server's copy is what shows again.
        // A draft that appears is text only this device has: the last pick's error and file are forgotten, so no
        // "Try again" left on the card can read that file over it.
        viewModelScope.launch {
            repository.draft.map { it == null }.distinctUntilChanged().drop(1).collect { gone ->
                if (gone) {
                    load()
                } else {
                    lastPicked = null
                    pick.update { it.copy(error = null) }
                }
            }
        }
    }

    fun onRetry() = load()

    fun onPdfPicked(uri: String) {
        lastPicked = uri
        read(uri)
    }

    /** Sends the last picked file again: for a failure that was the network's or the server's, not the file's. */
    fun onRetryPick() {
        lastPicked?.let(::read)
    }

    private fun read(uri: String) {
        reading?.cancel()
        reading = viewModelScope.launch {
            pick.value = Pick(reading = true)
            pick.value = repository.importPdf(uri).fold(
                onLeft = { Pick(error = it) },
                onRight = { Pick(openReview = true) },
            )
        }
    }

    fun onReviewOpened() = pick.update { it.copy(openReview = false) }

    private fun load() {
        loading?.cancel()
        loading = viewModelScope.launch {
            saved.value = CvContent.Loading
            // Signed out, the app shows Welcome instead, and a request would only fail.
            if (authentication.session.value.userId == null) return@launch
            saved.value = repository.get().fold(
                onLeft = { CvContent.Unavailable(it) },
                onRight = { it?.run { CvContent.Saved(markdown.wordCount(), updatedAt) } ?: CvContent.Empty },
            )
        }
    }

    /** The last picked file: being read, refused with [error], or read. */
    private data class Pick(
        val reading: Boolean = false,
        val error: DataSourceError? = null,
        val openReview: Boolean = false,
    )
}

private val WHITESPACE = Regex("\\s+")

private fun String.wordCount(): Int = split(WHITESPACE).count(String::isNotEmpty)
