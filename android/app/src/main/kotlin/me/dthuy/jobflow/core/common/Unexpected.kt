package me.dthuy.jobflow.core.common

import me.dthuy.jobflow.BuildConfig
import timber.log.Timber

/**
 * Fallback for exceptions no mapper knows. They usually mean a bug, so debug builds rethrow to make it visible;
 * release builds log it (the release Timber tree reports it, see [ReportingTree]) and degrade to
 * [DataSourceError.Unexpected].
 */
fun unexpected(t: Throwable, rethrow: Boolean = BuildConfig.DEBUG): DataSourceError {
    if (rethrow) throw t
    Timber.e(t, "Unexpected error mapped to DataSourceError.Unexpected")
    return DataSourceError.Unexpected
}
