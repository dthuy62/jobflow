package me.dthuy.jobflow.ui.feed

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.mvi.MviViewModel
import me.dthuy.jobflow.domain.model.EvaluationStage
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.notifications.AlertsOffer
import me.dthuy.jobflow.domain.repository.FeedRepository
import me.dthuy.jobflow.ui.components.toUiError

/**
 * MVI: the cache, the sync, retries and the clock all change what the Job tab shows. The ViewModel keeps a
 * [FeedSnapshot] and publishes `snapshot.toUiState(now)`, so the screen only renders. It shows the cached feed at once
 * and syncs each time the tab is shown. It does not poll: after a save the server pushes `feed_ready`, and the sync
 * that push starts (`FeedSyncWorker`) writes the cache this ViewModel follows. A late push is the user's to cover, with
 * a pull to refresh.
 */
@HiltViewModel
class FeedViewModel @Inject constructor(
    private val repository: FeedRepository,
    private val clock: Clock,
    private val alertsOffer: AlertsOffer,
) : MviViewModel<FeedUiState, FeedIntent>(FeedUiState.Loading) {
    private var snapshot = FeedSnapshot()
    private var loadJob: Job? = null

    // "New" means new since the user's previous visit. Each show of the tab but a rotation is a visit: its first
    // successful sync marks the feed seen and reports that count; after it the server, and so the cache, counts only
    // what arrived since. Moving the server's marker on every visit keeps a new-jobs alert's count equal to the tab's.
    private var markedSeen = false
    private var newSinceLastSeen = 0
    private var rotating = false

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
                        }
                    },
                )
                publish()
            }
        }
        viewModelScope.launch {
            alertsOffer.isOpen.collect { open ->
                snapshot = snapshot.copy(offerAlerts = open)
                publish()
            }
        }
    }

    override fun handleIntent(intent: FeedIntent) {
        when (intent) {
            FeedIntent.Retry -> {
                // With no jobs on screen the retry shows skeletons again; with jobs, they stay under the banner.
                if (snapshot.jobs.isEmpty()) snapshot = snapshot.copy(phase = FeedPhase.Loading, error = null)
                publish()
                load()
            }
            FeedIntent.Refresh -> if (snapshot.jobs.isEmpty()) {
                handleIntent(FeedIntent.Retry)
            } else if (!snapshot.refreshing) {
                snapshot = snapshot.copy(refreshing = true)
                publish()
                // A sync already running answers this pull: cancelling the visit's first would lose its new count.
                if (loadJob?.isActive != true) load()
            }
            is FeedIntent.Hidden -> rotating = intent.changingConfiguration
            FeedIntent.Shown -> {
                // A rotation keeps this visit's count; marking seen again would answer 0 and lose it.
                if (rotating) {
                    rotating = false
                } else {
                    markedSeen = false
                    load()
                }
            }
            FeedIntent.Tick -> publish()
            FeedIntent.AlertsAnswered -> viewModelScope.launch { alertsOffer.close() }
            // shortcut: no evaluations API or in-feed sign-in yet (phase 3); the rows offer neither until then.
            FeedIntent.SignIn, is FeedIntent.Evaluate -> Unit
        }
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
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
            snapshot = snapshot.copy(refreshing = false)
            publish()
        }
    }

    private fun publish() = setState { snapshot.toUiState(clock.instant()) }

    private fun FeedPage.toSnapshot(newWhileOpen: Int) = FeedSnapshot(
        phase = if (isMatching) FeedPhase.Matching else FeedPhase.Ready,
        jobs = items.map { it.toFeedJob(it.score()) },
        newCount = newSinceLastSeen + newWhileOpen,
        totalCount = overview?.totalCount ?: items.size,
        updatedAt = overview?.lastScanAt,
        offerAlerts = snapshot.offerAlerts,
        refreshing = snapshot.refreshing,
    )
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
