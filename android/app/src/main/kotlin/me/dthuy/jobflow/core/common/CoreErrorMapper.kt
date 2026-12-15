package me.dthuy.jobflow.core.common

import android.database.SQLException
import android.database.sqlite.SQLiteFullException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * The end of every mapper chain: recognises failures by what they mean, not by which source threw them. A full disk is
 * [DataSourceError.StorageFull] whether Room, DataStore or a file hit it. Anything it does not know goes to
 * [unexpected]. Use it directly for local sources (Room, DataStore, files).
 */
object CoreErrorMapper : ErrorMapper<Throwable, DataSourceError> {
    override fun map(error: Throwable): DataSourceError = when {
        error is CancellationException -> throw error
        error is SQLiteFullException || error.isDiskFull() -> {
            Timber.w(error, "Device storage is full")
            DataSourceError.StorageFull
        }
        error is UnknownHostException || error is SocketException || error is InterruptedIOException ->
            DataSourceError.NetworkUnavailable
        // On Android every SQLite failure is a SQLException (androidx.sqlite.SQLiteException is an alias of it).
        error is SQLException || error is IOException -> {
            Timber.w(error, "Local storage failed")
            DataSourceError.StorageUnavailable
        }
        else -> unexpected(error)
    }

    // The platform reports a full disk as an IOException whose message carries the errno name.
    private fun Throwable.isDiskFull(): Boolean = this is IOException && message?.contains("ENOSPC") == true
}
