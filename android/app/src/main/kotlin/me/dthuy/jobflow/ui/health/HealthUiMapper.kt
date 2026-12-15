package me.dthuy.jobflow.ui.health

import java.time.ZoneId
import java.time.format.DateTimeFormatter
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.domain.model.Health
import me.dthuy.jobflow.domain.model.HealthSnapshot
import me.dthuy.jobflow.domain.model.HealthStatus

private val CHECKED_AT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun HealthSnapshot?.toHealthUiState(zone: ZoneId = ZoneId.systemDefault()): HealthUiState {
    if (this == null) return HealthUiState()
    val checkedAtLabel = CHECKED_AT_FORMAT.format(checkedAt.atZone(zone))
    return result.fold(
        onLeft = { HealthUiState(kind = it.toHealthUiKind(), checkedAtLabel = checkedAtLabel) },
        onRight = { it.toHealthUiState(checkedAtLabel) },
    )
}

private fun Health.toHealthUiState(checkedAtLabel: String): HealthUiState = HealthUiState(
    kind = if (status == HealthStatus.OK) HealthUiKind.READY else HealthUiKind.DEGRADED,
    checkedAtLabel = checkedAtLabel,
    databaseStatus = database.wireValue,
)

private fun DataSourceError.toHealthUiKind(): HealthUiKind = when (this) {
    DataSourceError.SessionExpired -> HealthUiKind.SIGN_IN_REQUIRED
    DataSourceError.NetworkUnavailable,
    is DataSourceError.ApiRejected,
    DataSourceError.ServerUnavailable,
    -> HealthUiKind.UNREACHABLE
    DataSourceError.Incompatible,
    DataSourceError.StorageFull,
    DataSourceError.StorageUnavailable,
    DataSourceError.Unexpected,
    -> HealthUiKind.INVALID_RESPONSE
}
