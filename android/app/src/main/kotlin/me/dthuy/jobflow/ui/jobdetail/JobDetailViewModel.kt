package me.dthuy.jobflow.ui.jobdetail

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.common.getOrNull
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.domain.repository.FeedRepository
import me.dthuy.jobflow.domain.repository.TrackerRepository
import me.dthuy.jobflow.ui.components.toUiError

/** The posting's text: it comes from the server after the rest is on screen. */
@Immutable
sealed interface JobDescription {
    data object Loading : JobDescription

    data class Ready(val text: String) : JobDescription

    data class Failed(val error: UiError) : JobDescription
}

/**
 * [job] is null only until the cache or the server answers; [reasons] are the feed's, empty for a job not in it.
 * [status] is the user's mark, [markError] a mark that could not be saved.
 */
@Immutable
data class JobDetailUiState(
    val job: Job? = null,
    val reasons: List<String> = emptyList(),
    val description: JobDescription = JobDescription.Loading,
    val status: TrackerStatus? = null,
    val statusSheetOpen: Boolean = false,
    val markError: UiError? = null,
)

/**
 * MVVM-lite: one state, a few actions (retry, marking the job). It shows at once what the cached feed holds for
 * the job, then the server's copy with the description. A job never in the cached feed shows no match reasons.
 */
@HiltViewModel(assistedFactory = JobDetailViewModel.Factory::class)
class JobDetailViewModel @AssistedInject constructor(
    @Assisted private val jobId: String,
    private val repository: FeedRepository,
    private val tracker: TrackerRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(JobDetailUiState())
    val uiState: StateFlow<JobDetailUiState> = _uiState.asStateFlow()

    // The feed's last reasons for this job, and whether the cached feed still holds it.
    private var feedReasons = emptyList<String>()
    private var inFeed = false

    init {
        viewModelScope.launch {
            repository.observeFeed().collect { cached ->
                // A failed read keeps what is shown.
                val page = cached.getOrNull() ?: return@collect
                val item = page.items.firstOrNull { it.job.jobId == jobId }
                inFeed = item != null
                if (item != null) feedReasons = item.reasons
                // The server's copy is newer than the cache: once it is here, the cache only gives the reasons.
                _uiState.update {
                    val job = if (it.description is JobDescription.Ready) it.job else item?.job ?: it.job
                    it.copy(job = job, reasons = reasonsFor(it.status))
                }
            }
        }
        viewModelScope.launch {
            tracker.observeStatus(jobId).collect { status ->
                _uiState.update { it.copy(status = status, reasons = reasonsFor(status)) }
            }
        }
        load()
    }

    /** The feed leaves out a skipped job, so its detail keeps why it matched; a job gone for other reasons does not. */
    private fun reasonsFor(status: TrackerStatus?) =
        if (inFeed || status == TrackerStatus.SKIPPED) feedReasons else emptyList()

    fun onOpenStatus() = _uiState.update { it.copy(statusSheetOpen = true) }

    fun onDismissStatus() = _uiState.update { it.copy(statusSheetOpen = false) }

    fun onErrorShown() = _uiState.update { it.copy(markError = null) }

    /** Null removes the mark. The shown status follows Room, so a failed save leaves the old one in place. */
    fun onMark(status: TrackerStatus?) {
        val job = _uiState.value.job ?: return
        _uiState.update { it.copy(statusSheetOpen = false) }
        viewModelScope.launch {
            tracker.mark(job, status).fold(
                onLeft = { error -> _uiState.update { it.copy(markError = error.toUiError()) } },
                onRight = {},
            )
        }
    }

    fun onRetry() {
        if (_uiState.value.description is JobDescription.Failed) load()
    }

    private fun load() {
        _uiState.update { it.copy(description = JobDescription.Loading) }
        viewModelScope.launch {
            repository.job(jobId).fold(
                onLeft = { error ->
                    _uiState.update { it.copy(description = JobDescription.Failed(error.toUiError())) }
                },
                onRight = { posting ->
                    _uiState.update {
                        it.copy(job = posting.job, description = JobDescription.Ready(posting.description))
                    }
                },
            )
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(jobId: String): JobDetailViewModel
    }
}
