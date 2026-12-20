package me.dthuy.jobflow.core.common

import androidx.annotation.StringRes

/**
 * What the UI shows for an error: a message resource, the one action the user can take and, when the message cannot
 * say where it failed, the [code] the user can quote.
 */
data class UiError(@param:StringRes val message: Int, val action: ErrorAction, val code: ErrorCode? = null)

enum class ErrorAction { Retry, SignIn, None }
