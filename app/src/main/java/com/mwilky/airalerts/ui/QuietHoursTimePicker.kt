package com.mwilky.airalerts.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mwilky.airalerts.R
import java.util.Calendar

/**
 * Picks a time of day, in minutes from midnight, in the user's 12 or 24-hour format. Falls back to
 * [TimeInput] on short screens (such as landscape) and lets the user toggle between clock and text.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuietHoursTimePickerDialog(
    title: String,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val context = LocalContext.current
    val compactHeight = LocalConfiguration.current.screenHeightDp < COMPACT_PICKER_HEIGHT_DP
    var useTextInput by rememberSaveable { mutableStateOf(compactHeight) }
    val state = rememberTimePickerState(
        initialHour = (initialMinutes / 60).mod(24),
        initialMinute = initialMinutes.mod(60),
        is24Hour = DateFormat.is24HourFormat(context)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, modifier = Modifier.weight(1f))
                IconButton(onClick = { useTextInput = !useTextInput }) {
                    Icon(
                        imageVector = if (useTextInput) Icons.Rounded.Schedule else Icons.Rounded.Keyboard,
                        contentDescription = stringResource(
                            if (useTextInput) R.string.time_picker_switch_to_clock else R.string.time_picker_switch_to_input
                        )
                    )
                }
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                if (useTextInput) TimeInput(state = state) else TimePicker(state = state)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) {
                Text(stringResource(R.string.dialog_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_cancel))
            }
        }
    )
}

private const val COMPACT_PICKER_HEIGHT_DP = 520

fun formatClockMinutes(context: Context, minutes: Int): String {
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, (minutes / 60).mod(24))
        set(Calendar.MINUTE, minutes.mod(60))
        set(Calendar.SECOND, 0)
    }
    return DateFormat.getTimeFormat(context).format(cal.time)
}
