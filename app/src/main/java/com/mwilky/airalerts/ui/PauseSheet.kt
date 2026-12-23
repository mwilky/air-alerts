@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.mwilky.airalerts.PauseLength
import com.mwilky.airalerts.R
import kotlinx.coroutines.launch

/**
 * Duration picker sheet for pausing buzzes, shared by the Home screen and the Quick Settings tile
 * ([com.mwilky.airalerts.PauseActivity]).
 */
@Composable
fun PauseSheet(
    initialLength: PauseLength,
    morningMinutes: Int,
    onPause: (PauseLength) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    val scope = rememberCoroutineScope()
    val openedAtMillis = remember { System.currentTimeMillis() }
    var selected by rememberSaveable { mutableStateOf(initialLength) }

    fun dismiss() {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        PauseSheetContent(
            selected = selected,
            openedAtMillis = openedAtMillis,
            morningMinutes = morningMinutes,
            onSelect = { selected = it },
            onConfirm = {
                onPause(selected)
                dismiss()
            },
            onCancel = ::dismiss
        )
    }
}

@Composable
internal fun PauseSheetContent(
    selected: PauseLength,
    openedAtMillis: Long,
    morningMinutes: Int,
    onSelect: (PauseLength) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.NotificationsPaused,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(28.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.pause_sheet_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(R.string.pause_sheet_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(stringResource(R.string.pause_sheet_how_long), style = MaterialTheme.typography.titleMedium)

        val lengths = PauseLength.entries
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            lengths.forEachIndexed { index, length ->
                val ends = length.untilFrom(openedAtMillis, morningMinutes)
                SegmentedListItem(
                    onClick = { onSelect(length) },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = lengths.size),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    leadingContent = { RadioButton(selected = selected == length, onClick = null) },
                    trailingContent = if (length == PauseLength.UNTIL_RESUMED) null else {
                        {
                            Text(
                                text = if (length == PauseLength.UNTIL_MORNING) {
                                    clockTime(context, ends)
                                } else {
                                    stringResource(R.string.pause_sheet_until_time, clockTime(context, ends))
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                ) {
                    Text(stringResource(length.titleRes))
                }
            }
        }

        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.dialog_cancel))
            }
            Button(onClick = onConfirm, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.pause_sheet_start))
            }
        }
    }
}

private val PauseLength.titleRes: Int
    get() = when (this) {
        PauseLength.THIRTY_MINUTES -> R.string.pause_thirty_minutes
        PauseLength.ONE_HOUR -> R.string.pause_one_hour
        PauseLength.THREE_HOURS -> R.string.pause_three_hours
        PauseLength.UNTIL_MORNING -> R.string.pause_until_morning
        PauseLength.UNTIL_RESUMED -> R.string.pause_until_resumed
    }

@Preview(name = "Pause sheet", showBackground = true, widthDp = 390)
@Composable
private fun PauseSheetPreview() {
    AirAlertsTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            PauseSheetContent(
                selected = PauseLength.UNTIL_MORNING,
                openedAtMillis = 1_763_900_000_000L,
                morningMinutes = 7 * 60,
                onSelect = {},
                onConfirm = {},
                onCancel = {}
            )
        }
    }
}
