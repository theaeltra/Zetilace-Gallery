package com.zetilace.gallery.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.data.JobKind
import com.zetilace.gallery.data.JobSummary
import com.zetilace.gallery.data.RunningJob
import com.zetilace.gallery.ui.components.BarButton
import com.zetilace.gallery.ui.components.QuietButton
import com.zetilace.gallery.ui.components.countText
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import kotlinx.coroutines.delay

/** What is being done to files, and how that went. */
@Composable
internal fun JobCards(
    running: RunningJob?,
    summaries: List<JobSummary>,
    onCancel: () -> Unit,
    onUndo: (JobSummary) -> Unit,
    onDismiss: (id: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.widthIn(max = 480.dp).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Older ones would only pile up over the photos.
        summaries.takeLast(MAX_SUMMARIES).forEach { summary ->
            key(summary.id) { SummaryCard(summary, { onUndo(summary) }, { onDismiss(summary.id) }) }
        }
        if (running != null) ProgressCard(running, onCancel)
    }
}

@Composable
private fun Modifier.card(): Modifier = fillMaxWidth()
    .shadow(4.dp, CardShape)
    .background(ZetilaceTheme.colors.surface)
    .pointerInput(Unit) { detectTapGestures {} }

@Composable
private fun ProgressCard(job: RunningJob, onCancel: () -> Unit) {
    // Most moves are over before anyone could read this.
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SHOW_DELAY_MS)
        isShown = true
    }
    if (!isShown) return
    Row(
        modifier = Modifier.card().padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (job.isCancelling) stringResource(R.string.job_cancelling) else runningText(job),
                style = ZetilaceTheme.typography.body,
                color = ZetilaceTheme.colors.textPrimary,
            )
            val bar = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            if (job.totalBytes > 0) {
                LinearProgressIndicator(
                    progress = { (job.bytes.toFloat() / job.totalBytes).coerceIn(0f, 1f) },
                    modifier = bar,
                    color = ZetilaceTheme.colors.accent,
                    trackColor = ZetilaceTheme.colors.surfaceSubtle,
                )
            } else {
                LinearProgressIndicator(
                    modifier = bar,
                    color = ZetilaceTheme.colors.accent,
                    trackColor = ZetilaceTheme.colors.surfaceSubtle,
                )
            }
            Text(
                text = stringResource(R.string.job_progress, job.items, job.count),
                style = ZetilaceTheme.typography.caption,
                color = ZetilaceTheme.colors.textSecondary,
            )
        }
        if (!job.isCancelling) QuietButton(stringResource(R.string.cancel), onCancel, Modifier)
    }
}

@Composable
private fun runningText(job: RunningJob): String = when (job.kind) {
    JobKind.Copy -> stringResource(R.string.job_copying_to, job.target.orEmpty())
    JobKind.Move -> stringResource(R.string.job_moving_to, job.target.orEmpty())
    JobKind.MoveBack -> stringResource(R.string.job_moving_back)
    JobKind.Trash -> stringResource(R.string.job_trashing)
    JobKind.Restore -> stringResource(R.string.job_restoring)
    JobKind.Delete -> stringResource(R.string.job_deleting)
}

@Composable
private fun SummaryCard(summary: JobSummary, onUndo: () -> Unit, onDismiss: () -> Unit) {
    val accessibility = LocalAccessibilityManager.current
    if (!summary.hasProblems) {
        LaunchedEffect(Unit) {
            delay(
                accessibility?.calculateRecommendedTimeoutMillis(
                    originalTimeoutMillis = SUMMARY_MS,
                    containsIcons = true,
                    containsText = true,
                    containsControls = true,
                ) ?: SUMMARY_MS,
            )
            onDismiss()
        }
    }
    Row(
        modifier = Modifier.card().padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            summaryLines(summary).forEachIndexed { at, line ->
                Text(
                    text = line,
                    style = if (at == 0) ZetilaceTheme.typography.body else ZetilaceTheme.typography.caption,
                    color = if (at == 0) ZetilaceTheme.colors.textPrimary else ZetilaceTheme.colors.textSecondary,
                )
            }
        }
        if (summary.undo != null) QuietButton(stringResource(R.string.job_undo), onUndo, Modifier)
        BarButton(ZetilaceIcons.Close, R.string.job_dismiss, onDismiss)
    }
}

@Composable
private fun summaryLines(summary: JobSummary): List<String> = buildList {
    val target = summary.target.orEmpty()
    if (summary.done > 0) {
        add(
            when (summary.kind) {
                JobKind.Copy -> countText(R.plurals.job_copied, summary.done, target)
                JobKind.Move -> countText(R.plurals.job_moved, summary.done, target)
                JobKind.MoveBack -> countText(R.plurals.job_moved_back, summary.done)
                JobKind.Trash -> countText(R.plurals.job_trashed, summary.done)
                JobKind.Restore -> countText(R.plurals.job_restored, summary.done)
                JobKind.Delete -> countText(R.plurals.job_deleted, summary.done)
            },
        )
    }
    if (summary.copiedOnly > 0) add(countText(R.plurals.job_copied_only, summary.copiedOnly))
    if (summary.skipped > 0) add(countText(R.plurals.job_skipped, summary.skipped))
    for ((reason, count) in summary.failures) {
        if (reason == FailureReason.Cancelled) {
            add(countText(R.plurals.job_cancelled, count))
        } else {
            add(countText(R.plurals.job_failed, count, stringResource(reasonText(reason))))
        }
    }
}

/** Something that the user did not ask for. */
internal val JobSummary.hasProblems: Boolean
    get() = copiedOnly > 0 || failures.keys.any { it != FailureReason.Cancelled }

private val CardShape = RoundedCornerShape(16.dp)
private const val MAX_SUMMARIES = 2
private const val SHOW_DELAY_MS = 400L
private const val SUMMARY_MS = 8_000L
