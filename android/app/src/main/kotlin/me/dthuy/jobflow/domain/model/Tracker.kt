package me.dthuy.jobflow.domain.model

import java.time.Instant

/** A job the user marked, with the mark's status and when it was made. */
data class TrackedJob(val job: Job, val status: TrackerStatus, val updatedAt: Instant)

enum class TrackerSort { NEWEST_FIRST, OLDEST_FIRST }
