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

    // "New" means new since the user's previous visit. The first successful sync of this visit marks the feed seen and
    // reports that count; after it the server (and so the cache) counts only what arrived during this visit.
    private var markedSeen = false
    private var newSinceLastSeen = 0

    init {
        viewModelScope.launch {
            repository.observeFeed().collect { cached ->
                cached.fold(
                    onLeft = { error -> snapshot = snapshot.copy(error = error.toUiError()) },
                    onRight = { page ->
                        if (page != null) {
                            // A cache update keeps a failed sync's banner; only a sync clears it.
                            snapshot = page.toSnapshot(newWhileOpen = page.overview?.newCount ?: 0)
                                .copy(error = snapshot.error)
                            // New preferences saved elsewhere start matching again: poll as on open. The first sync
                            // of the visit has to finish first, so opening the tab does not start two.
                            if (page.isMatching && markedSeen && loadJob?.isActive != true) load()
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
                val markSeen = !markedSeen
                val result = if (markSeen) repository.syncAndMarkSeen() else repository.sync()
                result.fold(
                    onLeft = { error -> snapshot = snapshot.copy(error = error.toUiError()) },
                    onRight = { page ->
                        val count = page.overview?.newCount ?: 0
                        if (markSeen) {
                            markedSeen = true
                            newSinceLastSeen = count
                        }
                        snapshot = page.toSnapshot(newWhileOpen = if (markSeen) 0 else count)
                    },
                )
                publish()
                if (snapshot.phase != FeedPhase.Matching || snapshot.error != null) return@launch
                delay(MATCHING_POLL_MILLIS)
            }
        }
    }

    private fun publish() = setState { snapshot.toUiState(clock.instant()) }

    private fun FeedPage.toSnapshot(newWhileOpen: Int) = FeedSnapshot(
        phase = if (isMatching) FeedPhase.Matching else FeedPhase.Ready,
        jobs = items.map { it.toFeedJob(it.score()) },
        newCount = newSinceLastSeen + newWhileOpen,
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
