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
 * MVI: the cache, the sync, the matching poll, retries and the clock all change what the Job tab shows. The ViewModel
 * keeps a [FeedSnapshot] and publishes `snapshot.toUiState(now)`, so the screen only renders. It shows the cached feed
 * at once and syncs on open; the background sync (`FeedSyncWorker`) keeps that cache recent between visits.
 */
@HiltViewModel
class FeedViewModel @Inject constructor(private val repository: FeedRepository, private val clock: Clock) :
    MviViewModel<FeedUiState, FeedIntent>(FeedUiState.Loading) {
    private var snapshot = FeedSnapshot()
    private var loadJob: Job? = null

    // The unseen count this visit shows: what background syncs left, then everything the opening sync reports. The
    // cache itself drops to zero once the screen has synced, so it is not read again.
    private var shownNewCount: Int? = null

    init {
        viewModelScope.launch {
            repository.cachedFeed().collect { cached ->
                cached.fold(
                    onLeft = { error -> snapshot = snapshot.copy(error = error.toUiError()) },
                    onRight = { page ->
                        if (page != null) {
                            if (shownNewCount == null) shownNewCount = page.overview?.newCount ?: 0
                            // A cache update keeps a failed sync's banner; only a sync clears it.
                            snapshot = page.toSnapshot().copy(error = snapshot.error)
                        }
                    },
                )
                publish()
            }
        }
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
                repository.sync(seen = true).fold(
                    onLeft = { error -> snapshot = snapshot.copy(error = error.toUiError()) },
                    onRight = { page ->
                        shownNewCount = page.overview?.newCount ?: 0
                        snapshot = page.toSnapshot()
                    },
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
        newCount = shownNewCount ?: overview?.newCount ?: 0,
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
