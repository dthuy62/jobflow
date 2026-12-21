package me.dthuy.jobflow.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.devpush.DevPushType
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowListItem
import me.dthuy.jobflow.ui.components.JobFlowListPosition
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing

/** Dev flavor only: sends a test push through the server and shows whether this phone got it. */
@Composable
fun DeveloperGroup(viewModel: DeveloperViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Read again on resume: the user may have just turned them on in the system settings.
    var notificationsOn by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose {}
    }
    DeveloperGroupContent(
        state = state,
        notificationsOn = notificationsOn,
        onTypeChosen = viewModel::onTypeChosen,
        onSend = viewModel::onSend,
        onOpenNotificationSettings = {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        },
    )
}

@Composable
fun DeveloperGroupContent(
    state: DevPushUiState,
    notificationsOn: Boolean,
    onTypeChosen: (DevPushType) -> Unit,
    onSend: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        JobFlowSectionHeader(
            text = stringResource(R.string.developer_section),
            modifier = Modifier.padding(start = Spacing.xs, top = Spacing.sm),
        )
        JobFlowListItem(position = JobFlowListPosition.First) {
            Column(Modifier.weight(1f)) {
                Text(text = stringResource(R.string.dev_push_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(R.string.dev_push_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            JobFlowTonalButton(
                text = stringResource(R.string.dev_push_send),
                onClick = onSend,
                size = JobFlowButtonSize.ExtraSmall,
                loading = state.busy,
                enabled = !state.busy,
            )
        }
        JobFlowListItem(position = JobFlowListPosition.Middle) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                DevPushType.entries.forEachIndexed { index, type ->
                    SegmentedButton(
                        selected = state.type == type,
                        onClick = { onTypeChosen(type) },
                        shape = SegmentedButtonDefaults.itemShape(index, DevPushType.entries.size),
                        enabled = !state.busy,
                    ) { Text(stringResource(type.label())) }
                }
            }
        }
        JobFlowListItem(position = if (notificationsOn) JobFlowListPosition.Last else JobFlowListPosition.Middle) {
            Text(
                text = state.status.message(),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = state.status.color(),
            )
        }
        if (!notificationsOn) {
            JobFlowListItem(position = JobFlowListPosition.Last) {
                Text(
                    text = stringResource(R.string.dev_push_notifications_off),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                JobFlowTonalButton(
                    text = stringResource(R.string.dev_push_open_settings),
                    onClick = onOpenNotificationSettings,
                    size = JobFlowButtonSize.ExtraSmall,
                )
            }
        }
    }
}

private fun DevPushType.label(): Int = when (this) {
    DevPushType.NEW_MATCHES -> R.string.dev_push_new_jobs
    DevPushType.FEED_READY -> R.string.dev_push_silent
}

@Composable
private fun DevPushStatus.message(): String = when (this) {
    DevPushStatus.Idle -> stringResource(R.string.dev_push_idle)
    DevPushStatus.Sending -> stringResource(R.string.dev_push_sending)
    DevPushStatus.Waiting -> stringResource(R.string.dev_push_waiting)
    DevPushStatus.Received -> stringResource(R.string.dev_push_received)
    is DevPushStatus.SentNotReceived ->
        if (devices == 0L) {
            stringResource(R.string.dev_push_no_device)
        } else {
            pluralStringResource(R.plurals.dev_push_sent_not_received, devices.toInt(), devices.toInt())
        }
    DevPushStatus.StillQueued -> stringResource(R.string.dev_push_still_queued)
    DevPushStatus.StillSending -> stringResource(R.string.dev_push_still_sending)
    is DevPushStatus.Failed -> stringResource(R.string.dev_push_failed, code)
    is DevPushStatus.Error -> stringResource(error.message)
}

@Composable
private fun DevPushStatus.color(): Color = when (this) {
    DevPushStatus.Received -> MaterialTheme.colorScheme.primary
    is DevPushStatus.Failed, is DevPushStatus.Error, DevPushStatus.StillQueued, DevPushStatus.StillSending,
    is DevPushStatus.SentNotReceived,
    ->
        MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Preview
@Composable
private fun DeveloperGroupPreview() {
    JobFlowTheme {
        DeveloperGroupContent(
            state = DevPushUiState(status = DevPushStatus.Failed("403 PERMISSION_DENIED SENDER_ID_MISMATCH")),
            notificationsOn = false,
            onTypeChosen = {},
            onSend = {},
            onOpenNotificationSettings = {},
        )
    }
}
