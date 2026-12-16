package me.dthuy.jobflow.ui.feed

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.mvi.MviViewModel
import me.dthuy.jobflow.domain.model.EvaluationStage
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.repository.FeedRepository
import me.dthuy.jobflow.ui.components.toUiError

/**
 * MVI: loading, the matching poll, retries and the clock all change what the Job tab shows. The ViewModel keeps a
 * [FeedSnapshot] and publishes `snapshot.toUiState(now)`, so the screen only renders.
 */
@HiltViewModel
class FeedViewModel @Inject constructor(private val repository: FeedRepository, private val clock: Clock) :
    MviViewModel<FeedUiState, FeedIntent>(FeedUiState.Loading) {
    private var snapshot = FeedSnapshot()
    private var loadJob: Job? = null

    init {
        load()
    }

    override fun handleIntent(intent: FeedIntent) {
        when (intent) {
            FeedIntent.Retry -> {
                // With no jobs on screen the retry shows skeletons again; with jobs, they stay under the banner.
                if (snapshot.jobs.isEmpty()) snapshot = snapshot.copy(phase = FeedPhase.Loading, error = null)
                publish()
                load()
            }
            FeedIntent.Tick -> publish()
            // shortcut: no evaluations API or in-feed sign-in yet (phase 3); the rows offer neither until then.
            FeedIntent.SignIn, is FeedIntent.Evaluate -> Unit
        }
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // The server matches new preferences within a minute; ask again until it says the feed is ready.
            repeat(MATCHING_POLLS) {
                repository.firstPage().fold(
                    onLeft = { error -> snapshot = snapshot.copy(error = error.toUiError()) },
                    onRight = { page -> snapshot = page.toSnapshot() },
                )
                publish()
                if (snapshot.phase != FeedPhase.Matching || snapshot.error != null) return@launch
                delay(MATCHING_POLL_MILLIS)
            }
        }
    }

    private fun publish() = setState { snapshot.toUiState(clock.instant()) }

    private fun FeedPage.toSnapshot() = FeedSnapshot(
        phase = if (matching) FeedPhase.Matching else FeedPhase.Ready,
        jobs = items.map { it.toFeedJob(it.score()) },
        newCount = overview?.newCount ?: 0,
        totalCount = overview?.totalCount ?: items.size,
        updatedAt = overview?.lastScanAt,
    )

    private companion object {
        const val MATCHING_POLL_MILLIS = 10_000L

        // Five minutes; a match still running after that shows as matching until the next retry or visit.
        const val MATCHING_POLLS = 30
    }
}

/** The AI score a row shows. Before any evaluation there is nothing to show and, until phase 3, nothing to ask for. */
internal fun FeedItem.score(): JobScore {
    val evaluation = evaluation ?: return JobScore.Unavailable
    return when (evaluation.stage) {
        EvaluationStage.DONE -> evaluation.score?.let(JobScore::Scored) ?: JobScore.Unavailable
        EvaluationStage.FAILED, EvaluationStage.UNKNOWN -> JobScore.Unavailable
        else -> JobScore.Evaluating
    }
}
