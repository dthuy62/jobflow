package me.dthuy.jobflow.ui.health

import androidx.compose.runtime.Immutable

/** [NOT_CHECKED] until someone asks: the app never checks on its own (a debugging aid, not a product feature). */
enum class HealthUiKind { NOT_CHECKED, LOADING, READY, DEGRADED, UNREACHABLE, SIGN_IN_REQUIRED, INVALID_RESPONSE }

/** Health as screens render it. Copy comes from string resources by [kind]; [databaseStatus] is the wire value. */
@Immutable
data class HealthUiState(
    val kind: HealthUiKind = HealthUiKind.NOT_CHECKED,
    val checkedAtLabel: String? = null,
    val databaseStatus: String? = null,
)
