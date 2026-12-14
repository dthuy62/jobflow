package me.dthuy.jobflow.data.local

import android.database.SQLException
import android.database.sqlite.SQLiteFullException
import kotlinx.coroutines.CancellationException
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.unexpected
import timber.log.Timber

/**
 * The local database's error mapper. On Android every failure SQLite reports is a [SQLException]:
 * `androidx.sqlite.SQLiteException` is an alias of it, and the framework's disk-full and corrupt errors extend it.
 * Running out of memory for a cursor is not, and stays with [unexpected].
 */
fun Throwable.toLocalError(): DataSourceError = when (this) {
    is CancellationException -> throw this
    is SQLiteFullException -> {
        Timber.w(this, "Local database is full")
        DataSourceError.Local.StorageFull
    }
    is SQLException -> {
        Timber.w(this, "Local database failed")
        DataSourceError.Local.StorageFailure
    }
    else -> unexpected(this)
}
