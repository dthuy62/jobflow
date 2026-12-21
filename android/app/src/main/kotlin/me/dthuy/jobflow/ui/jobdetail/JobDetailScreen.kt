package me.dthuy.jobflow.ui.jobdetail

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import java.time.Instant
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.core.common.openWebPage
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.domain.model.Salary
import me.dthuy.jobflow.domain.model.SalaryPeriod
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowFloatingSheet
import me.dthuy.jobflow.ui.components.JobFlowScaffold
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.components.JobFlowSheetOption
import me.dthuy.jobflow.ui.components.JobFlowSnackbar
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.components.TrackerStatusChoices
import me.dthuy.jobflow.ui.components.TrackerStatusTag
import me.dthuy.jobflow.ui.components.label
import me.dthuy.jobflow.ui.components.text
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.adaptiveContentWidth

/**
 * One job: state from [JobDetailViewModel], leaving through callbacks. [onBack] is null when the detail sits beside
 * the list, where the list is the way back. The posting opens in a Custom Tab, so the user stays in the app's task.
 */
@Composable
fun JobDetailScreen(
    jobId: String,
    contentPadding: PaddingValues,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    viewModel: JobDetailViewModel =
        hiltViewModel<JobDetailViewModel, JobDetailViewModel.Factory> { it.create(jobId) },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    JobDetailContent(
        state = state,
        contentPadding = contentPadding,
        onBack = onBack,
        onOpenPosting = { url ->
            // The link comes from a job board, through the server; a phone can also have no browser.
            if (!context.openWebPage(url)) {
                Toast.makeText(context, R.string.job_detail_cannot_open, Toast.LENGTH_SHORT).show()
            }
        },
        onRetry = viewModel::onRetry,
        onOpenStatus = viewModel::onOpenStatus,
        onDismissStatus = viewModel::onDismissStatus,
        onMark = viewModel::onMark,
        onErrorShown = viewModel::onErrorShown,
        modifier = modifier,
    )
}

// One callback per action of the screen, as the other stateless screens have.
@Suppress("LongParameterList")
@Composable
fun JobDetailContent(
    state: JobDetailUiState,
    contentPadding: PaddingValues,
    onBack: (() -> Unit)?,
    onOpenPosting: (url: String) -> Unit,
    onRetry: () -> Unit,
    onOpenStatus: () -> Unit,
    onDismissStatus: () -> Unit,
    onMark: (TrackerStatus?) -> Unit,
    onErrorShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val job = state.job
    Box(modifier.fillMaxSize()) {
        JobFlowScaffold(
            title = job?.title.orEmpty(),
            contentPadding = contentPadding,
            subtitle = job?.let { listOfNotNull(it.company, it.place()).joinToString(" · ") },
            barInset = if (onBack != null) BACK_BUTTON_SPACE else 0.dp,
        ) {
            if (job != null) {
                job.salary?.text()?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                if (job.closed) {
                    Text(
                        stringResource(R.string.job_detail_closed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                JobActions(state.status, onOpenStatus, onOpenPosting = { onOpenPosting(job.url) })
            }
            if (state.reasons.isNotEmpty()) {
                JobFlowSectionHeader(stringResource(R.string.job_detail_why), Modifier.padding(top = Spacing.sm))
                state.reasons.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
            JobFlowSectionHeader(stringResource(R.string.job_detail_description), Modifier.padding(top = Spacing.sm))
            Description(state.description, onRetry)
        }
        MarkErrorSnackbar(state.markError, onErrorShown, Modifier.align(Alignment.BottomCenter), contentPadding)
        if (state.statusSheetOpen) {
            JobFlowFloatingSheet(
                onDismiss = onDismissStatus,
                title = stringResource(R.string.job_detail_status_title),
            ) {
                StatusOptions(state.status, onMark, onDismissStatus)
            }
        }
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = contentPadding.calculateStartPadding(LocalLayoutDirection.current) + Spacing.xs),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.job_detail_back))
            }
        }
    }
}

/** The status tag, then the round status button beside "Open the posting". */
@Composable
private fun JobActions(status: TrackerStatus?, onOpenStatus: () -> Unit, onOpenPosting: () -> Unit) {
    status?.let { TrackerStatusTag(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        StatusButton(status, onOpenStatus)
        JobFlowButton(
            stringResource(R.string.job_detail_open_posting),
            onClick = onOpenPosting,
            modifier = Modifier.weight(1f),
        )
    }
}

/** A mark that could not be saved, as a snackbar at the bottom; [onShown] clears it once it has been on screen. */
@Composable
private fun MarkErrorSnackbar(error: UiError?, onShown: () -> Unit, modifier: Modifier, contentPadding: PaddingValues) {
    val snackbar = remember { SnackbarHostState() }
    val message = error?.text()
    LaunchedEffect(message) {
        message ?: return@LaunchedEffect
        snackbar.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Long)
        onShown()
    }
    SnackbarHost(
        snackbar,
        modifier
            .adaptiveContentWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = Spacing.md)
            .padding(bottom = contentPadding.calculateBottomPadding()),
    ) { JobFlowSnackbar(it, icon = Icons.Filled.Warning) }
}

/** The round button left of "Open the posting": a plus to mark, a check once marked, naming the status either way. */
@Composable
private fun StatusButton(status: TrackerStatus?, onClick: () -> Unit) {
    val label = status?.label()?.let { stringResource(R.string.job_detail_status_change, stringResource(it)) }
        ?: stringResource(R.string.job_detail_status_mark)
    FilledTonalIconButton(onClick = onClick) {
        Icon(if (status == null) Icons.Filled.Add else Icons.Filled.Check, contentDescription = label)
    }
}

/** The four statuses as radio rows, the current one selected, and a way to remove the mark once there is one. */
@Composable
internal fun ColumnScope.StatusOptions(
    current: TrackerStatus?,
    onMark: (TrackerStatus?) -> Unit,
    onDismiss: () -> Unit,
) {
    TrackerStatusChoices.forEach { status ->
        JobFlowSheetOption(
            text = stringResource(requireNotNull(status.label())),
            selected = status == current,
            // Marking the current status again would rewrite the mark and move the job to the top of the list.
            onClick = { if (status == current) onDismiss() else onMark(status) },
        )
    }
    if (current != null) {
        TextButton(onClick = { onMark(null) }, modifier = Modifier.padding(horizontal = Spacing.md)) {
            Text(stringResource(R.string.job_detail_status_remove), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun Description(description: JobDescription, onRetry: () -> Unit) {
    when (description) {
        JobDescription.Loading -> Text(
            stringResource(R.string.job_detail_loading),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is JobDescription.Ready -> Text(description.text, style = MaterialTheme.typography.bodyLarge)
        is JobDescription.Failed -> {
            Text(
                description.error.text(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error,
            )
            if (description.error.action == ErrorAction.Retry) {
                JobFlowTonalButton(stringResource(R.string.job_detail_retry), onClick = onRetry)
            }
        }
    }
}

private val BACK_BUTTON_SPACE = 40.dp

/** What the detail pane shows before a job is chosen: only while the feed is loading or empty. */
@Composable
fun JobDetailPlaceholder(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(Spacing.lg), contentAlignment = Alignment.Center) {
        Text(
            stringResource(R.string.job_detail_placeholder),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** The posting's location with its work mode, or whichever it states. */
@Composable
private fun Job.place(): String? {
    val mode = when (remotePolicy) {
        JobRemotePolicy.REMOTE -> stringResource(R.string.feed_remote)
        JobRemotePolicy.HYBRID -> stringResource(R.string.feed_hybrid)
        JobRemotePolicy.ONSITE -> stringResource(R.string.feed_onsite)
        JobRemotePolicy.UNKNOWN -> null
    }
    return listOfNotNull(location, mode).joinToString(" · ").ifEmpty { null }
}

/** "20,000,000 – 28,000,000 VND per month"; whatever part the posting leaves out is left out. */
@Composable
private fun Salary.text(): String? {
    val numbers = NumberFormat.getIntegerInstance()
    val amount = listOfNotNull(min, max).distinct().joinToString(" – ") { numbers.format(it) }.ifEmpty { return null }
    val per = when (period) {
        SalaryPeriod.HOUR -> R.string.job_detail_per_hour
        SalaryPeriod.DAY -> R.string.job_detail_per_day
        SalaryPeriod.WEEK -> R.string.job_detail_per_week
        SalaryPeriod.MONTH -> R.string.job_detail_per_month
        SalaryPeriod.YEAR -> R.string.job_detail_per_year
        SalaryPeriod.UNKNOWN, null -> null
    }
    return listOfNotNull(amount, currency, per?.let { stringResource(it) }).joinToString(" ")
}

internal val sampleJobDetail = JobDetailUiState(
    job = Job(
        jobId = "1",
        title = "Senior Android Engineer",
        company = "Acme",
        location = "Ho Chi Minh City, Vietnam",
        remotePolicy = JobRemotePolicy.HYBRID,
        salary = Salary(min = 40_000_000.0, max = 55_000_000.0, currency = "VND", period = SalaryPeriod.MONTH),
        url = "https://example.com/jobs/1",
        firstSeenAt = Instant.EPOCH,
        closed = false,
    ),
    reasons = listOf("Matches your role: Android", "In Ho Chi Minh City"),
    description = JobDescription.Ready(
        "Build the Android app with Kotlin and Jetpack Compose.\n\nYou will own features end to end, from design " +
            "review to release, and work with the backend team on the API.",
    ),
)

@Preview
@Composable
private fun JobDetailContentPreview() {
    JobFlowTheme {
        JobDetailContent(
            sampleJobDetail,
            PaddingValues(),
            onBack = {},
            onOpenPosting = {},
            onRetry = {},
            onOpenStatus = {},
            onDismissStatus = {},
            onMark = {},
            onErrorShown = {},
        )
    }
}
