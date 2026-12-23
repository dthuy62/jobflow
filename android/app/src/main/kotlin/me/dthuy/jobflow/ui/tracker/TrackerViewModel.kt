package me.dthuy.jobflow.ui.tracker

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.mvi.MviViewModel
import me.dthuy.jobflow.domain.model.TrackerSort
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.domain.repository.TrackerRepository
import me.dthuy.jobflow.ui.components.toUiError

/**
 * MVI: the open list, its filter and sort, and Room all change what the tab shows. The first three live in
 * [SavedStateHandle], so they survive rotation and process death and reset on a new launch; Room answers each choice
 * with a live list, so a mark made on the job detail shows here at once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TrackerViewModel @Inject constructor(
    private val repository: TrackerRepository,
    private val savedState: SavedStateHandle,
    private val clock: Clock,
) : MviViewModel<TrackerUiState, TrackerIntent>(
    // The restored view from the first frame, not the overview until Room answers.
    TrackerUiState(
        showAll = savedState[SHOW_ALL] ?: false,
        filter = savedState[FILTER],
        sort = savedState[SORT] ?: TrackerSort.NEWEST_FIRST,
    ),
) {
    init {
        val showAll = savedState.getStateFlow(SHOW_ALL, false)
        val filter = savedState.getStateFlow<TrackerStatus?>(FILTER, null)
        val sort = savedState.getStateFlow(SORT, TrackerSort.NEWEST_FIRST)
        viewModelScope.launch {
            combine(showAll, filter, sort, ::Triple)
                .flatMapLatest { choice ->
                    val (all, status, order) = choice
                    // The overview has no filter or sort control, so the list's choices do not reach it.
                    val marks = if (all) {
                        repository.observeTracked(status, order)
                    } else {
                        repository.observeTracked(null, TrackerSort.NEWEST_FIRST)
                    }
                    marks.map { choice to it }
                }
                .collect { (choice, result) ->
                    // Shown together with its jobs: the overview over the old filter's jobs would claim "No marks yet".
                    val (all, status, order) = choice
                    val chosen: TrackerUiState.() -> TrackerUiState = {
                        copy(showAll = all, filter = status, sort = order, loading = false)
                    }
                    result.fold(
                        onLeft = { error ->
                            setState { chosen().copy(error = error.toUiError(), jobs = persistentListOf()) }
                        },
                        onRight = { marks ->
                            val jobs = marks.map { it.toUi() }.toImmutableList()
                            // shortcut: "2 hours ago" is dated when the list changes, not ticked each minute as the
                            // feed is; add a tick if it reads stale.
                            setState { chosen().copy(error = null, jobs = jobs, now = clock.instant()) }
                        },
                    )
                }
        }
    }

    override fun handleIntent(intent: TrackerIntent) {
        when (intent) {
            TrackerIntent.ShowAll -> savedState[SHOW_ALL] = true
            TrackerIntent.CloseAll -> {
                savedState[FILTER] = null
                savedState[SHOW_ALL] = false
            }
            is TrackerIntent.SelectFilter -> savedState[FILTER] = intent.status
            TrackerIntent.OpenSort -> setState { copy(sortSheetOpen = true) }
            is TrackerIntent.SelectSort -> {
                savedState[SORT] = intent.sort
                setState { copy(sortSheetOpen = false) }
            }
            TrackerIntent.DismissSort -> setState { copy(sortSheetOpen = false) }
        }
    }

    private companion object {
        const val SHOW_ALL = "showAll"
        const val FILTER = "filter"
        const val SORT = "sort"
    }
}
