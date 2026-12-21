package me.dthuy.jobflow.data.local

import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase
import me.dthuy.jobflow.data.local.dao.FeedDao
import me.dthuy.jobflow.data.local.entity.FeedMatchEntity
import me.dthuy.jobflow.data.local.entity.FeedOverviewEntity
import me.dthuy.jobflow.data.local.entity.JobEntity

/** A cache the API can always rebuild, not a source of truth, so a destructive migration is acceptable. */
@Database(entities = [JobEntity::class, FeedMatchEntity::class, FeedOverviewEntity::class], version = 4)
@ColumnTypeConverters(StringListConverter::class, InstantConverter::class)
abstract class JobFlowDatabase : RoomDatabase() {
    abstract fun feedDao(): FeedDao
}
