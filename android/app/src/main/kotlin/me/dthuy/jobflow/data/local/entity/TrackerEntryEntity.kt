package me.dthuy.jobflow.data.local.entity

import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Relation
import java.time.Instant

/**
 * One user's mark on one job: the optimistic local copy and the outbox in one. [dirty] means the server has not
 * confirmed it yet. A null [status] is a removal waiting to be sent.
 */
@Entity(tableName = "tracker_entries", primaryKeys = ["ownerUserId", "jobId"], indices = [Index("jobId")])
data class TrackerEntryEntity(
    val ownerUserId: String,
    val jobId: String,
    val status: String?,
    val updatedAt: Instant,
    val dirty: Boolean,
)

data class TrackerEntryWithJob(
    @Embedded val entry: TrackerEntryEntity,
    @Relation(parentColumns = ["jobId"], entityColumns = ["jobId"]) val job: JobEntity,
)
