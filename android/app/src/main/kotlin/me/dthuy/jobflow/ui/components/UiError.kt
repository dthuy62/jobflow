package me.dthuy.jobflow.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.ErrorCode
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.core.common.errorCode

/**
 * The app-wide mapping from [DataSourceError] to what the user sees. Exhaustive on purpose: a new case does not
 * compile until it has a message. A feature with its own error type maps that type in its own UI code.
 */
fun DataSourceError.toUiError(): UiError = message().copy(code = errorCode)

private fun DataSourceError.message(): UiError = when (this) {
    DataSourceError.NetworkUnavailable -> UiError(R.string.error_unreachable, ErrorAction.Retry)
    DataSourceError.SessionExpired -> UiError(R.string.error_sign_in_required, ErrorAction.SignIn)
    is DataSourceError.ApiRejected -> code.toUiError()
    DataSourceError.ServerUnavailable -> UiError(R.string.error_server, ErrorAction.Retry)
    DataSourceError.Incompatible -> UiError(R.string.error_incompatible, ErrorAction.None)
    DataSourceError.StorageFull -> UiError(R.string.error_storage_full, ErrorAction.None)
    DataSourceError.StorageUnavailable -> UiError(R.string.error_storage, ErrorAction.Retry)
    DataSourceError.Unexpected -> UiError(R.string.error_unexpected, ErrorAction.Retry)
}

// One flat line per code, exhaustive on purpose: the count is the contract's size, not branching logic.
@Suppress("CyclomaticComplexMethod")
private fun ApiErrorCode.toUiError(): UiError = when (this) {
    ApiErrorCode.VALIDATION_ERROR -> UiError(R.string.error_code_validation_error, ErrorAction.None)
    ApiErrorCode.UNAUTHORIZED -> UiError(R.string.error_code_unauthorized, ErrorAction.SignIn)
    ApiErrorCode.SIGN_IN_REQUIRED -> UiError(R.string.error_code_sign_in_required, ErrorAction.SignIn)
    ApiErrorCode.ENTITLEMENT_REQUIRED -> UiError(R.string.error_code_entitlement_required, ErrorAction.None)
    ApiErrorCode.INTEGRITY_FAILED -> UiError(R.string.error_code_integrity_failed, ErrorAction.None)
    ApiErrorCode.NOT_FOUND -> UiError(R.string.error_code_not_found, ErrorAction.None)
    ApiErrorCode.CONFLICT -> UiError(R.string.error_code_conflict, ErrorAction.Retry)
    ApiErrorCode.PAYLOAD_TOO_LARGE -> UiError(R.string.error_code_payload_too_large, ErrorAction.None)
    ApiErrorCode.UNSUPPORTED_MEDIA_TYPE -> UiError(R.string.error_code_unsupported_media_type, ErrorAction.None)
    ApiErrorCode.CV_UNREADABLE -> UiError(R.string.error_code_cv_unreadable, ErrorAction.None)
    ApiErrorCode.RATE_LIMITED -> UiError(R.string.error_code_rate_limited, ErrorAction.Retry)
    ApiErrorCode.QUOTA_EXCEEDED -> UiError(R.string.error_code_quota_exceeded, ErrorAction.None)
    ApiErrorCode.UNEXPECTED_ERROR -> UiError(R.string.error_code_unexpected_error, ErrorAction.Retry)
    // Sign-in could not be checked: not the user's fault, and they stay signed in.
    ApiErrorCode.AUTH_UNAVAILABLE -> UiError(R.string.error_code_auth_unavailable, ErrorAction.Retry)
    ApiErrorCode.UNAVAILABLE -> UiError(R.string.error_code_unavailable, ErrorAction.Retry)
    ApiErrorCode.UNKNOWN -> UiError(R.string.error_code_unknown, ErrorAction.Retry)
}

/** The message to show, with the error's code when it has one: "Sign-in did not finish. Try again. (20002)". */
@Composable
@ReadOnlyComposable
fun UiError.text(): String = errorText(message, code)

/** [UiError.text] for a feature's own error type that keeps the message and code. */
@Composable
@ReadOnlyComposable
fun errorText(@StringRes message: Int, code: ErrorCode?): String {
    val text = stringResource(message)
    return if (code == null) text else stringResource(R.string.error_with_code, text, code.number)
}
