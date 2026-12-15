package me.dthuy.jobflow.core.common

/**
 * What a failed data source call means, whichever source it came from (API, Room, DataStore, a file). Cases are named
 * after what the user or the app can do about them, so a new source adds a mapper, not a case. Sealed on purpose:
 * every translation (`toUiError`, a feature's own error) is an exhaustive `when`, so a new meaning does not compile
 * until each one decides what it shows.
 * No [Throwable] is kept: causes are logged where they are mapped, so `equals` stays stable and exception text never
 * reaches UI state.
 */
sealed interface DataSourceError {
    /** No connection: offline, DNS, timeout. Trying again later can work. */
    data object NetworkUnavailable : DataSourceError

    /** The API no longer accepts the session (401). Only signing in again fixes it. */
    data object SessionExpired : DataSourceError

    /** The API refused with one of its stable error codes (any 4xx, or a 5xx that carries a known code). */
    data class ApiRejected(val code: ApiErrorCode) : DataSourceError

    /** The API failed (5xx) without a known error code. Trying again later can work. */
    data object ServerUnavailable : DataSourceError

    /** A response did not match the contract: this app version and the API disagree. Retrying does not help. */
    data object Incompatible : DataSourceError

    /** The device has no space left to write. Only the user can fix it, so retrying does not help. */
    data object StorageFull : DataSourceError

    /** Local storage failed for another reason. Its data is a cache the API can rebuild. */
    data object StorageUnavailable : DataSourceError

    /** Something unexpected, already logged and reported. Debug builds rethrow instead (see [unexpected]). */
    data object Unexpected : DataSourceError
}
