package me.dthuy.jobflow.ui.tracker

import androidx.compose.runtime.Immutable
import java.time.Instant
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.core.mvi.UiIntent
import me.dthuy.jobflow.core.mvi.UiState
import me.dthuy.jobflow.domain.model.TrackedJob
import me.dthuy.jobflow.domain.model.TrackerSort
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.components.JobPlace
import me.dthuy.jobflow.ui.components.place

/** The Tracker tab: the marked jobs for [filter] (null is all) in [sort] order. [now] dates the rows' "2 hours ago". */
@Immutable
data class TrackerUiState(
    val filter: TrackerStatus? = null,
    val sort: TrackerSort = TrackerSort.NEWEST_FIRST,
    val sortSheetOpen: Boolean = false,
    val jobs: ImmutableList<TrackedJobUi> = persistentListOf(),
    /** Until Room first answers, so an empty state never flashes before the list. */
    val loading: Boolean = true,
    val error: UiError? = null,
    val now: Instant = Instant.EPOCH,
) : UiState

/** One marked job, shaped for its row. */
@Immutable
data class TrackedJobUi(
    val id: String,
    val title: String,
    val company: String,
    val place: JobPlace?,
    val status: TrackerStatus,
    val updatedAt: Instant,
)

fun TrackedJob.toUi() = TrackedJobUi(
    id = job.jobId,
    title = job.title,
    company = job.company,
    place = job.place(),
    status = status,
    updatedAt = updatedAt,
)

sealed interface TrackerIntent : UiIntent {
    /** null is "All". */
    data class SelectFilter(val status: TrackerStatus?) : TrackerIntent

    data object OpenSort : TrackerIntent

    /** Applies the sort and closes the sheet. */
    data class SelectSort(val sort: TrackerSort) : TrackerIntent

    data object DismissSort : TrackerIntent
}
