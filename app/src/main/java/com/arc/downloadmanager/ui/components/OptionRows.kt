package com.arc.downloadmanager.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.arc.downloadmanager.R
import com.arc.downloadmanager.domain.model.Priority

/** Segment-count choices shared by the Add and Edit sheets (0/negative = Auto). */
val SEGMENT_CHOICES = listOf(0, 2, 4, 8, 16)

/** Auto/2/4/8/16 picker for the parallel-connection count. */
@Composable
fun SegmentsRow(
    selected: Int,
    onChange: (Int) -> Unit,
    enabled: Boolean = true,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SEGMENT_CHOICES.forEachIndexed { index, value ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onChange(value) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = SEGMENT_CHOICES.size),
            ) {
                Text(
                    if (value == 0) stringResource(R.string.option_auto) else value.toString(),
                )
            }
        }
    }
}

/** Low/Normal/High picker for the scheduling priority. */
@Composable
fun PriorityRow(
    selected: Priority,
    onChange: (Priority) -> Unit,
    enabled: Boolean = true,
) {
    val options = Priority.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, value ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onChange(value) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
            ) {
                Text(
                    stringResource(
                        when (value) {
                            Priority.LOW -> R.string.priority_low
                            Priority.HIGH -> R.string.priority_high
                            Priority.NORMAL -> R.string.priority_normal
                        },
                    ),
                )
            }
        }
    }
}
