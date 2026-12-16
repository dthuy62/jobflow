package me.dthuy.jobflow.data.local

import androidx.room3.ColumnTypeConverter
import java.time.Instant

/** Stores instants as epoch milliseconds, so SQL can still sort and compare them. */
class InstantConverter {
    @ColumnTypeConverter
    fun toEpochMillis(instant: Instant?): Long? = instant?.toEpochMilli()

    @ColumnTypeConverter
    fun fromEpochMillis(epochMillis: Long?): Instant? = epochMillis?.let(Instant::ofEpochMilli)
}
