package com.arc.downloadmanager.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc.downloadmanager.R
import com.arc.downloadmanager.data.db.DownloadEntity
import com.arc.downloadmanager.domain.model.Priority
import com.arc.downloadmanager.domain.model.TaskWifiPolicy
import com.arc.downloadmanager.engine.CookieScopePolicy
import com.arc.downloadmanager.ui.components.PriorityRow
import com.arc.downloadmanager.ui.components.SegmentsRow

/**
 * Edit-task sheet: filename (any time before completion), per-task network policy
 * (applies immediately, even while the task runs), parallel connections and priority.
 * The URL and the connection count are locked while the task is actively running —
 * changing either requires a fully stopped task.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditDownloadSheet(
    entity: DownloadEntity,
    saving: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (
        url: String?,
        filename: String,
        wifiPolicy: TaskWifiPolicy,
        segmentsPlanned: Int,
        priority: Priority,
    ) -> Unit,
) {
    val active = entity.status.isActive
    var url by rememberSaveable(entity.id) { mutableStateOf(entity.url) }
    var filename by rememberSaveable(entity.id) { mutableStateOf(entity.filename) }
    // Enums are not Saveable: persist their ordinal-safe names instead.
    var wifiPolicy by rememberSaveable(entity.id) {
        mutableStateOf((entity.wifiPolicy ?: TaskWifiPolicy.INHERIT).name)
    }
    var segments by rememberSaveable(entity.id) { mutableIntStateOf(entity.segmentsPlanned) }
    var priority by rememberSaveable(entity.id) { mutableStateOf(entity.priority.name) }
    var submitted by remember { mutableStateOf(false) }
    val selectedPolicy = TaskWifiPolicy.valueOf(wifiPolicy)
    val selectedPriority = Priority.valueOf(priority)

    val trimmedUrl = url.trim()
    val trimmedName = filename.trim()
    // The URL stays editable for paused/failed/waiting tasks; a running task only accepts
    // filename/policy/priority changes (mirrors the engine's TaskEditPolicy).
    val urlEditable = !active
    val urlValid = !urlEditable || CookieScopePolicy.isSupportedUrl(trimmedUrl)
    val nameValid = trimmedName.isNotEmpty()
    val showUrlError = submitted && !urlValid
    val showNameError = submitted && !nameValid
    val segmentsChanged = segments != entity.segmentsPlanned

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    // 16dp matches the Add sheet and the app-wide screen margin.
                    .padding(horizontal = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.edit_task_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = entity.filename,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = filename,
                onValueChange = { filename = it },
                label = { Text(stringResource(R.string.edit_filename_label)) },
                singleLine = true,
                enabled = !saving,
                isError = showNameError,
                supportingText = {
                    if (showNameError) {
                        Text(
                            text = stringResource(R.string.edit_invalid_filename),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.edit_url_label)) },
                singleLine = true,
                enabled = urlEditable && !saving,
                isError = showUrlError,
                supportingText = {
                    when {
                        showUrlError ->
                            Text(
                                text = stringResource(R.string.edit_invalid_url),
                                color = MaterialTheme.colorScheme.error,
                            )
                        !urlEditable -> Text(text = stringResource(R.string.edit_locked_hint))
                        else -> Text(text = stringResource(R.string.edit_hint))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))

            // Per-task network policy — the headline control: changeable at any time.
            Text(
                text = stringResource(R.string.edit_network_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            val policyOptions =
                listOf(
                    TaskWifiPolicy.INHERIT to R.string.wifi_policy_auto,
                    TaskWifiPolicy.WIFI_ONLY to R.string.wifi_policy_wifi,
                    TaskWifiPolicy.ANY_NETWORK to R.string.wifi_policy_any,
                )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                policyOptions.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = selectedPolicy == value,
                        onClick = { wifiPolicy = value.name },
                        enabled = !saving,
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = policyOptions.size),
                    ) { Text(stringResource(label)) }
                }
            }
            Text(
                text = stringResource(R.string.edit_wifi_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.add_segments),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            SegmentsRow(selected = segments, onChange = { segments = it }, enabled = !active && !saving)
            Text(
                text =
                    stringResource(
                        if (active) R.string.edit_locked_hint else R.string.edit_segments_hint,
                    ),
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (segmentsChanged && !active && entity.downloadedBytes > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
            Spacer(Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.add_priority),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            PriorityRow(selected = selectedPriority, onChange = { priority = it.name }, enabled = !saving)

            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, enabled = !saving) {
                    Text(stringResource(android.R.string.cancel))
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        submitted = true
                        if (urlValid && nameValid) {
                            onSave(
                                if (urlEditable) trimmedUrl else null,
                                trimmedName,
                                selectedPolicy,
                                segments,
                                selectedPriority,
                            )
                        }
                    },
                    enabled = !saving,
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.action_save))
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}
