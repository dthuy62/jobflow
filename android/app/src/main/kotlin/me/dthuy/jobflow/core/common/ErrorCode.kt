package me.dthuy.jobflow.core.common

/**
 * The number shown after a failure's message, so a user can quote it and support knows where it failed. Only failures
 * whose message cannot say what went wrong get one; "add a Google account" needs no number. Never renumber or reuse a
 * number: one already shown to users must keep its meaning. The first digit is the area.
 */
enum class ErrorCode(val number: Int) {
    // 1xxxx: this device's connection.
    NO_CONNECTION(10001),

    // 2xxxx: Google and Firebase.
    GOOGLE_UNAVAILABLE(20001),
    GOOGLE_SIGN_IN_FAILED(20002),
    FIREBASE_SIGN_IN_FAILED(20003),

    // 4xxxx: the API refused the request.
    API_REJECTED(40001),

    // 5xxxx: the API failed.
    SERVER_UNAVAILABLE(50001),
    SERVER_ERROR(50002),
    AUTH_SERVER_UNAVAILABLE(50003),
    API_INCOMPATIBLE(50004),

    // 6xxxx: storage on this device.
    STORAGE_FAILED(60001),

    // 9xxxx: a bug in the app, already reported.
    UNEXPECTED(90001),
}

/** The number for a data source failure, or null when its message already tells the user what to do. */
val DataSourceError.errorCode: ErrorCode?
    get() = when (this) {
        DataSourceError.NetworkUnavailable -> ErrorCode.NO_CONNECTION
        DataSourceError.SessionExpired, DataSourceError.StorageFull -> null
        is DataSourceError.ApiRejected -> when (code) {
            ApiErrorCode.UNAVAILABLE -> ErrorCode.SERVER_UNAVAILABLE
            ApiErrorCode.UNEXPECTED_ERROR -> ErrorCode.SERVER_ERROR
            ApiErrorCode.AUTH_UNAVAILABLE -> ErrorCode.AUTH_SERVER_UNAVAILABLE
            ApiErrorCode.UNKNOWN -> ErrorCode.API_REJECTED
            else -> null
        }
        DataSourceError.ServerUnavailable -> ErrorCode.SERVER_UNAVAILABLE
        DataSourceError.Incompatible -> ErrorCode.API_INCOMPATIBLE
        DataSourceError.StorageUnavailable -> ErrorCode.STORAGE_FAILED
        DataSourceError.Unexpected -> ErrorCode.UNEXPECTED
    }
