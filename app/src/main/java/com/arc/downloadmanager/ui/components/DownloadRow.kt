package com.arc.downloadmanager.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc.downloadmanager.data.db.DownloadEntity
import com.arc.downloadmanager.data.repository.FileCategory
import com.arc.downloadmanager.data.repository.FileRepository
import com.arc.downloadmanager.data.settings.ListStyle
import com.arc.downloadmanager.domain.model.DownloadStatus
import com.arc.downloadmanager.ui.theme.categoryAccent
import com.arc.downloadmanager.ui.theme.categoryGradient
import com.arc.downloadmanager.util.Format

/** In-flight icon-button: spinner while busy (locked), otherwise the plain action icon. */
@Composable
private fun ActionIconButton(
    busy: Boolean,
    busyTint: Color,
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = !busy) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = busyTint,
            )
        } else {
            Icon(icon, contentDescription = contentDescription, tint = tint)
        }
    }
}

/** Maps a status (plus optional error code) to a color-consistent icon + text pair (never color alone). */
fun statusLabelRes(
    status: DownloadStatus,
    errorCode: String? = null,
): Int =
    when (status) {
        DownloadStatus.QUEUED -> com.arc.downloadmanager.R.string.status_queued
        DownloadStatus.CONNECTING -> com.arc.downloadmanager.R.string.status_connecting
        DownloadStatus.DOWNLOADING -> com.arc.downloadmanager.R.string.status_downloading
        DownloadStatus.PAUSING -> com.arc.downloadmanager.R.string.status_pausing
        DownloadStatus.PAUSED -> com.arc.downloadmanager.R.string.status_paused
        DownloadStatus.MERGING -> com.arc.downloadmanager.R.string.status_merging
        DownloadStatus.VERIFYING -> com.arc.downloadmanager.R.string.status_verifying
        DownloadStatus.COMPLETED -> com.arc.downloadmanager.R.string.status_completed
        DownloadStatus.FAILED -> com.arc.downloadmanager.R.string.status_failed
        DownloadStatus.CANCELED -> com.arc.downloadmanager.R.string.status_canceled
        DownloadStatus.WAITING_NETWORK ->
            if (errorCode == com.arc.downloadmanager.engine.DownloadError.WIFI_REQUIRED.name) {
                com.arc.downloadmanager.R.string.status_waiting_wifi
            } else {
                com.arc.downloadmanager.R.string.status_waiting_network
            }
        DownloadStatus.WAITING_STORAGE -> com.arc.downloadmanager.R.string.status_waiting_storage
        DownloadStatus.WAITING_SCHEDULED -> com.arc.downloadmanager.R.string.status_waiting_schedule
        DownloadStatus.AUTH_REQUIRED -> com.arc.downloadmanager.R.string.status_auth_required
        DownloadStatus.CONFLICT -> com.arc.downloadmanager.R.string.status_conflict
    }

fun statusColor(status: DownloadStatus): Color =
    when (status) {
        DownloadStatus.COMPLETED -> Color(0xFF2E7D32)
        DownloadStatus.FAILED, DownloadStatus.AUTH_REQUIRED -> Color(0xFFC62828)
        DownloadStatus.PAUSED,
        DownloadStatus.CANCELED,
        DownloadStatus.WAITING_NETWORK,
        DownloadStatus.WAITING_STORAGE,
        DownloadStatus.WAITING_SCHEDULED,
        DownloadStatus.CONFLICT,
        ->
            Color(
                0xFF9E6400,
            )
        else -> Color.Unspecified
    }

/** Pill accent for a status: hard color when defined, otherwise theme-driven. */
@Composable
fun statusAccent(status: DownloadStatus): Color =
    statusColor(status).takeIf { it != Color.Unspecified }
        ?: if (status == DownloadStatus.QUEUED || status == DownloadStatus.CONNECTING) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.primary
        }

fun fileIcon(category: FileCategory): ImageVector =
    when (category) {
        FileCategory.IMAGE -> Icons.Filled.Image
        FileCategory.VIDEO -> Icons.Filled.Movie
        FileCategory.AUDIO -> Icons.Filled.AudioFile
        FileCategory.ARCHIVE -> Icons.Filled.Archive
        FileCategory.APP -> Icons.Filled.Android
        else -> Icons.Filled.Description
    }

/**
 * One row in the download list: a rounded tonal card with an animated progress bar.
 * Three densities via [style]: DETAILED (full), COMPACT (tighter, no speed line) and
 * MINIMAL (single line: icon, name, percentage, thin bar — actions live in the detail
 * screen except the CONFLICT resolver).
 * Supports single-selection mode (long-press to enter) and an optional archive action.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadRow(
    entity: DownloadEntity,
    style: ListStyle,
    onClick: () -> Unit,
    onPauseResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    /** Opens the filename-conflict dialog (task parked in CONFLICT). */
    onResolve: (() -> Unit)? = null,
    speedBps: Long = 0,
    selected: Boolean = false,
    inSelectionMode: Boolean = false,
    onLongPress: () -> Unit = {},
    onArchive: (() -> Unit)? = null,
    /** Action clicked but not yet applied by the engine (spinner + locked button). */
    pendingAction: String? = null,
    modifier: Modifier = Modifier,
) {
    val compact = style == ListStyle.COMPACT
    val minimal = style == ListStyle.MINIMAL
    val status = entity.status
    val percent = Format.percent(entity.downloadedBytes, entity.totalBytes)
    val active = status == DownloadStatus.DOWNLOADING || status == DownloadStatus.CONNECTING
    val category = remember(entity.filename) { FileRepository.categorize(entity.filename, null) }
    val accent = categoryAccent(category)
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    // Minimal: 8dp outer + 8dp inner puts the row content on the same 16dp
                    // margin as the section headers above it (card styles keep 12dp + card).
                    horizontal = if (minimal) 8.dp else 12.dp,
                    vertical =
                        when {
                            minimal -> 1.dp
                            compact -> 3.dp
                            else -> 5.dp
                        },
                ),
        shape = RoundedCornerShape(if (minimal) 12.dp else 18.dp),
        color =
            when {
                selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                compact || minimal -> Color.Transparent
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        tonalElevation = if ((compact || minimal) && !selected) 0.dp else 1.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = onClick, onLongClick = onLongPress)
                    .padding(
                        horizontal = if (minimal) 8.dp else 14.dp,
                        vertical =
                            when {
                                minimal -> 6.dp
                                compact -> 9.dp
                                else -> 12.dp
                            },
                    ),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (minimal) 10.dp else 12.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(if (minimal) 34.dp else 46.dp)
                            .clip(RoundedCornerShape(if (minimal) 10.dp else 15.dp))
                            .background(categoryGradient(accent)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (inSelectionMode) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint =
                                if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                },
                            modifier = Modifier.size(if (minimal) 20.dp else 24.dp),
                        )
                    } else {
                        Icon(
                            imageVector = fileIcon(category),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(if (minimal) 18.dp else 22.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = entity.filename,
                        style = if (minimal) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!minimal) {
                        Text(
                            text =
                                buildString {
                                    append(Format.bytes(entity.downloadedBytes))
                                    if (entity.totalBytes > 0) {
                                        append(" / ")
                                        append(Format.bytes(entity.totalBytes))
                                        if (percent >= 0) append("  \u00B7  $percent%")
                                    }
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!compact && active) {
                            val ctx = androidx.compose.ui.platform.LocalContext.current
                            Text(
                                text =
                                    listOfNotNull(
                                        com.arc.downloadmanager.util.Format.speed(ctx, speedBps),
                                        com.arc.downloadmanager.util.Format.eta(ctx, entity.totalBytes - entity.downloadedBytes, speedBps),
                                    ).joinToString("  \u00B7  "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (status == DownloadStatus.FAILED || status == DownloadStatus.AUTH_REQUIRED) {
                            Text(
                                text = entity.errorMessage ?: "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (status == DownloadStatus.PAUSED &&
                            entity.errorCode == com.arc.downloadmanager.engine.DownloadError.NETWORK_UNAVAILABLE.name
                        ) {
                            // Auto-resume is off and the connection dropped: explain why it paused.
                            Text(
                                text = androidx.compose.ui.res.stringResource(com.arc.downloadmanager.R.string.error_network),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (minimal) {
                    // One compact status readout instead of pill + action buttons; the CONFLICT
                    // resolver stays one tap away because nothing else can resolve it.
                    if (status == DownloadStatus.CONFLICT) {
                        val busy = pendingAction == TaskActions.RESOLVE
                        ActionIconButton(
                            busy = busy,
                            busyTint = MaterialTheme.colorScheme.primary,
                            icon = Icons.Outlined.Edit,
                            contentDescription =
                                androidx.compose.ui.res.stringResource(com.arc.downloadmanager.R.string.action_resolve),
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = { onResolve?.invoke() },
                        )
                    } else if (inSelectionMode) {
                        // Selection mode: the leading check icon already communicates state.
                    } else {
                        Text(
                            text =
                                if (percent >= 0) {
                                    "$percent%"
                                } else {
                                    androidx.compose.ui.res.stringResource(statusLabelRes(status, entity.errorCode))
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color =
                                if (active) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    statusAccent(status)
                                },
                            maxLines = 1,
                        )
                    }
                } else {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusPill(status, entity.errorCode)
                        Row {
                            if (onArchive != null && !inSelectionMode) {
                                IconButton(onClick = onArchive) {
                                    Icon(
                                        if (entity.archivedAt == null) Icons.Outlined.Inventory2 else Icons.Outlined.Unarchive,
                                        contentDescription =
                                            androidx.compose.ui.res.stringResource(
                                                if (entity.archivedAt == null) {
                                                    com.arc.downloadmanager.R.string.action_archive
                                                } else {
                                                    com.arc.downloadmanager.R.string.action_unarchive
                                                },
                                            ),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            when {
                                active || status == DownloadStatus.PAUSING -> {
                                    val busy = pendingAction == TaskActions.PAUSE || status == DownloadStatus.PAUSING
                                    ActionIconButton(
                                        busy = busy,
                                        busyTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        icon = Icons.Outlined.PauseCircle,
                                        contentDescription =
                                            androidx.compose.ui.res.stringResource(com.arc.downloadmanager.R.string.action_pause),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        onClick = onPauseResume,
                                    )
                                }
                                status == DownloadStatus.PAUSED || status == DownloadStatus.WAITING_NETWORK ||
                                    status == DownloadStatus.WAITING_STORAGE || status == DownloadStatus.WAITING_SCHEDULED -> {
                                    val busy = pendingAction == TaskActions.RESUME
                                    ActionIconButton(
                                        busy = busy,
                                        busyTint = MaterialTheme.colorScheme.primary,
                                        icon = Icons.Outlined.PlayCircle,
                                        contentDescription =
                                            androidx.compose.ui.res.stringResource(com.arc.downloadmanager.R.string.action_resume),
                                        tint = MaterialTheme.colorScheme.primary,
                                        onClick = onPauseResume,
                                    )
                                }
                                status == DownloadStatus.CONFLICT -> {
                                    val busy = pendingAction == TaskActions.RESOLVE
                                    ActionIconButton(
                                        busy = busy,
                                        busyTint = MaterialTheme.colorScheme.primary,
                                        icon = Icons.Outlined.Edit,
                                        contentDescription =
                                            androidx.compose.ui.res.stringResource(com.arc.downloadmanager.R.string.action_resolve),
                                        tint = MaterialTheme.colorScheme.primary,
                                        onClick = { onResolve?.invoke() },
                                    )
                                }
                                status.isTerminal || status == DownloadStatus.AUTH_REQUIRED -> {
                                    val busy = pendingAction == TaskActions.RETRY
                                    ActionIconButton(
                                        busy = busy,
                                        busyTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        icon = Icons.Outlined.Refresh,
                                        contentDescription =
                                            androidx.compose.ui.res.stringResource(com.arc.downloadmanager.R.string.action_retry),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        onClick = onRetry,
                                    )
                                }
                            }
                            if (!status.isTerminal || status == DownloadStatus.CANCELED) {
                                ActionIconButton(
                                    busy = pendingAction == TaskActions.CANCEL,
                                    busyTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    icon = Icons.Outlined.Close,
                                    contentDescription =
                                        androidx.compose.ui.res.stringResource(com.arc.downloadmanager.R.string.action_cancel),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    onClick = onCancel,
                                )
                            }
                        }
                    }
                }
            }
            if (percent >= 0 || active) {
                val target = if (percent >= 0) percent / 100f else 0f
                val animated by animateFloatAsState(
                    targetValue = target.coerceIn(0f, 1f),
                    animationSpec = SpringSpec(stiffness = Spring.StiffnessLow, dampingRatio = Spring.DampingRatioNoBouncy),
                    label = "rowProgress",
                )
                val progressColor =
                    when {
                        status == DownloadStatus.AUTH_REQUIRED || status == DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                        status == DownloadStatus.COMPLETED -> accent
                        else -> accent
                    }
                val barHeight = if (minimal) 3.dp else 6.dp
                val barTop = if (minimal) 4.dp else 8.dp
                if (percent >= 0) {
                    // Custom gradient bar — accent fading toward its lighter edge.
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = barTop)
                                .height(barHeight)
                                .clip(RoundedCornerShape(barHeight / 2))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth(animated.coerceIn(0.02f, 1f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(barHeight / 2))
                                    .background(Brush.horizontalGradient(listOf(progressColor, progressColor.copy(alpha = 0.7f)))),
                        )
                    }
                } else {
                    LinearProgressIndicator(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = barTop)
                                .height(barHeight)
                                .clip(RoundedCornerShape(barHeight / 2)),
                        color = progressColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        strokeCap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

/** Small rounded status chip with a tinted container. */
@Composable
private fun StatusPill(
    status: DownloadStatus,
    errorCode: String?,
) {
    val accent = statusAccent(status)
    Surface(
        color = accent.copy(alpha = 0.13f),
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = androidx.compose.ui.res.stringResource(statusLabelRes(status, errorCode)),
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}
