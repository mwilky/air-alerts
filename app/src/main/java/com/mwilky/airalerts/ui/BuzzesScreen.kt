@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import android.content.Context
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mwilky.airalerts.ActivityEntry
import com.mwilky.airalerts.AlertKind
import com.mwilky.airalerts.AlertSettings
import com.mwilky.airalerts.AppRule
import com.mwilky.airalerts.Environment
import com.mwilky.airalerts.QuietWindow
import com.mwilky.airalerts.R
import com.mwilky.airalerts.RuleConditions
import com.mwilky.airalerts.SkipReason
import com.mwilky.airalerts.SkippedEntry
import com.mwilky.airalerts.band.BuzzError
import com.mwilky.airalerts.band.BuzzRun
import com.mwilky.airalerts.band.BuzzStep
import com.mwilky.airalerts.band.StepState
import java.util.Date
import java.util.Locale

private enum class ActivityTab { BUZZED, SKIPPED }

/** The third tab: Test buzz, the steps of the last buzz, and recent buzzed or skipped activity. */
@Composable
fun BuzzesScreen(viewModel: HomeViewModel = viewModel()) {
    val state by viewModel.buzzesState.collectAsStateWithLifecycle()
    BuzzesContent(
        state = state,
        onTestBuzz = viewModel::testBuzz,
        onClearSkipped = viewModel::clearSkipped,
        onSaveAppRule = { viewModel.onHomeAction(HomeAction.SaveAppRule(it)) },
        onUpdateAppConditions = viewModel::updateAppConditions,
        onResume = viewModel::resume,
        onEnableCalls = { viewModel.onHomeAction(HomeAction.ToggleCalls(true)) },
        onEnableNotifications = { viewModel.onHomeAction(HomeAction.ToggleNotifications(true)) },
        onEnableCallContacts = { viewModel.onHomeAction(HomeAction.ToggleCallContacts(true)) },
        onEnableCallUnknown = { viewModel.onHomeAction(HomeAction.ToggleCallUnknown(true)) }
    )
}

@Composable
fun BuzzesContent(
    state: BuzzesUiState,
    onTestBuzz: () -> Unit,
    onClearSkipped: () -> Unit = {},
    onSaveAppRule: (AppRule) -> Unit = {},
    onUpdateAppConditions: (String, (RuleConditions) -> RuleConditions) -> Unit = { _, _ -> },
    onResume: () -> Unit = {},
    onEnableCalls: () -> Unit = {},
    onEnableNotifications: () -> Unit = {},
    onEnableCallContacts: () -> Unit = {},
    onEnableCallUnknown: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val activityKeys = remember(state.activity) { activityItemKeys(state.activity) }
    val skippedKeys = remember(state.skipped) { skippedItemKeys(state.skipped) }
    var selectedTab by rememberSaveable { mutableStateOf(ActivityTab.BUZZED) }
    var activeSkippedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var editingAppPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var minActivityHeightPx by remember { mutableIntStateOf(0) }

    fun latchActivityFloor() {
        val layout = listState.layoutInfo
        val header = layout.visibleItemsInfo.firstOrNull { it.key == "activity_header" } ?: return
        val remaining = (layout.viewportEndOffset - (header.offset + header.size) - layout.afterContentPadding)
            .coerceAtLeast(0)
        minActivityHeightPx = maxOf(minActivityHeightPx, remaining)
    }

    // As the user scrolls back up, release the temporary floor height pixel-for-pixel so no dead
    // blank space remains below short lists.
    LaunchedEffect(listState) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val header = layout.visibleItemsInfo.firstOrNull { it.key == "activity_header" }
            if (header == null) {
                0
            } else {
                (layout.viewportEndOffset - (header.offset + header.size) - layout.afterContentPadding)
                    .coerceAtLeast(0)
            }
        }.collect { needed ->
            if (needed < minActivityHeightPx) minActivityHeightPx = needed
        }
    }

    val activeSkipped = remember(activeSkippedKey, state.skipped, skippedKeys) {
        activeSkippedKey?.let { key ->
            val idx = skippedKeys.indexOf(key)
            state.skipped.getOrNull(idx)
        }
    }

    LazyPageScaffold(title = stringResource(R.string.nav_activity), state = listState) {
        item(key = "test_card") {
            TestBuzzCard(
                busy = state.busy,
                ready = state.environment.canBuzz && state.entitled,
                lastRun = state.lastRun,
                onTestBuzz = onTestBuzz
            )
            Spacer(Modifier.height(16.dp))
        }

        item(key = "steps_section") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                RuleGroupHeader(stringResource(R.string.steps_header))
                StepList(state.lastRun)
            }
            Spacer(Modifier.height(16.dp))
        }

        item(key = "activity_header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.activity_header),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp)
                    )
                    if (selectedTab == ActivityTab.SKIPPED && state.skipped.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                latchActivityFloor()
                                onClearSkipped()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(R.string.activity_clear))
                        }
                    }
                }
                ConnectedChoice(
                    options = listOf(
                        ActivityTab.BUZZED to stringResource(R.string.activity_tab_buzzed),
                        ActivityTab.SKIPPED to stringResource(R.string.activity_tab_skipped)
                    ),
                    selected = selectedTab,
                    onSelect = { tab ->
                        if (tab != selectedTab) {
                            latchActivityFloor()
                            selectedTab = tab
                        }
                    }
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        item(key = "activity_content") {
            val minHeightDp = with(density) { minActivityHeightPx.toDp() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = minHeightDp)
            ) {
                when (selectedTab) {
                    ActivityTab.BUZZED -> if (state.activity.isEmpty()) {
                        EmptyRuleHint(stringResource(R.string.activity_empty), Icons.Rounded.History)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                            state.activity.forEachIndexed { index, entry ->
                                key(activityKeys[index]) {
                                    val tint = if (entry.buzzed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    SegmentedListItem(
                                        shapes = ListItemDefaults.segmentedShapes(index = index, count = state.activity.size),
                                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                        verticalAlignment = Alignment.CenterVertically,
                                        leadingContent = {
                                            Icon(
                                                when (entry.kind) {
                                                    AlertKind.TEST -> Icons.Rounded.Vibration
                                                    AlertKind.CALL -> Icons.Rounded.Call
                                                    AlertKind.NOTIFICATION -> Icons.Rounded.Notifications
                                                },
                                                contentDescription = null,
                                                tint = tint
                                            )
                                        },
                                        supportingContent = {
                                            Text(
                                                if (entry.buzzed) {
                                                    stringResource(R.string.activity_buzzed, seconds(entry.tookMillis!!))
                                                } else {
                                                    stringResource(R.string.activity_missed, errorText(entry.error, entry.detail))
                                                }
                                            )
                                        },
                                        trailingContent = { Text(clockTime(context, entry.atMillis)) }
                                    ) {
                                        Text(
                                            when (entry.kind) {
                                                AlertKind.TEST -> stringResource(R.string.activity_test)
                                                AlertKind.CALL -> stringResource(R.string.activity_call, entry.appName.orEmpty())
                                                AlertKind.NOTIFICATION -> entry.appName.orEmpty()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ActivityTab.SKIPPED -> if (state.skipped.isEmpty()) {
                        EmptyRuleHint(stringResource(R.string.skipped_empty), Icons.Rounded.NotificationsOff)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                            state.skipped.forEachIndexed { index, entry ->
                                key(skippedKeys[index]) {
                                    SegmentedListItem(
                                        onClick = { activeSkippedKey = skippedKeys[index] },
                                        shapes = ListItemDefaults.segmentedShapes(index = index, count = state.skipped.size),
                                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                        verticalAlignment = Alignment.CenterVertically,
                                        leadingContent = {
                                            Icon(
                                                if (entry.kind == AlertKind.CALL) Icons.Rounded.Call else Icons.Rounded.NotificationsOff,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        supportingContent = { Text(skipReasonText(entry.reason, entry.kind)) },
                                        trailingContent = { Text(clockTime(context, entry.atMillis)) }
                                    ) {
                                        Text(
                                            if (entry.kind == AlertKind.CALL) {
                                                stringResource(R.string.activity_call, entry.appName)
                                            } else {
                                                entry.appName
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeSkipped?.let { entry ->
        SkippedAlertSheet(
            entry = entry,
            settings = state.settings,
            paused = state.paused,
            onDismiss = { activeSkippedKey = null },
            onSaveAppRule = onSaveAppRule,
            onCustomiseAppRule = { packageName ->
                activeSkippedKey = null
                editingAppPackage = packageName
            },
            onResume = {
                onResume()
                activeSkippedKey = null
                Toast.makeText(context, R.string.skipped_toast_resumed, Toast.LENGTH_SHORT).show()
            },
            onEnableCalls = {
                onEnableCalls()
                activeSkippedKey = null
                Toast.makeText(context, R.string.skipped_toast_calls_on, Toast.LENGTH_SHORT).show()
            },
            onEnableNotifications = {
                onEnableNotifications()
                activeSkippedKey = null
                Toast.makeText(context, R.string.skipped_toast_notifs_on, Toast.LENGTH_SHORT).show()
            },
            onEnableCallContacts = {
                onEnableCallContacts()
                activeSkippedKey = null
                Toast.makeText(context, R.string.skipped_toast_updated, Toast.LENGTH_SHORT).show()
            },
            onEnableCallUnknown = {
                onEnableCallUnknown()
                activeSkippedKey = null
                Toast.makeText(context, R.string.skipped_toast_updated, Toast.LENGTH_SHORT).show()
            }
        )
    }

    editingAppPackage?.let { pkg ->
        val rule = state.settings.appRules.firstOrNull { it.packageName.equals(pkg, ignoreCase = true) }
        if (rule != null) {
            RuleConditionsSheet(
                title = rule.appName,
                conditions = rule.conditions,
                defaultWindow = QuietWindow(state.settings.quietStart, state.settings.quietEnd),
                onUpdate = { change -> onUpdateAppConditions(rule.packageName, change) },
                onDismiss = { editingAppPackage = null },
                showCooldown = true
            )
        }
    }
}

@Composable
private fun SkippedAlertSheet(
    entry: SkippedEntry,
    settings: AlertSettings,
    paused: Boolean,
    onDismiss: () -> Unit,
    onSaveAppRule: (AppRule) -> Unit,
    onCustomiseAppRule: (String) -> Unit,
    onResume: () -> Unit,
    onEnableCalls: () -> Unit,
    onEnableNotifications: () -> Unit,
    onEnableCallContacts: () -> Unit,
    onEnableCallUnknown: () -> Unit
) {
    val context = LocalContext.current
    val existingRule = remember(entry.packageName, settings.appRules) {
        if (entry.kind == AlertKind.NOTIFICATION && entry.packageName.isNotBlank()) {
            settings.appRules.firstOrNull { it.packageName.equals(entry.packageName, ignoreCase = true) }
        } else null
    }
    val hasQuickToggle = (entry.reason == SkipReason.PAUSED && paused) ||
        (entry.reason == SkipReason.CALLS_OFF && !settings.calls) ||
        (entry.reason == SkipReason.NOTIFICATIONS_OFF && !settings.notifications) ||
        (entry.reason == SkipReason.CALL_CONTACTS_OFF && !settings.callContacts) ||
        (entry.reason == SkipReason.CALL_UNKNOWN_OFF && !settings.callUnknown)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (entry.kind == AlertKind.NOTIFICATION && entry.packageName.isNotBlank()) {
                    AppBadge(entry.packageName)
                } else {
                    ContactBadge(Icons.Rounded.Call)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (entry.kind == AlertKind.CALL) {
                            stringResource(R.string.activity_call, entry.appName)
                        } else {
                            entry.appName
                        },
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = stringResource(
                            R.string.skipped_sheet_subtitle,
                            clockTime(context, entry.atMillis),
                            skipReasonText(entry.reason, entry.kind)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            when {
                entry.reason == SkipReason.PAUSED && paused -> {
                    Button(
                        onClick = onResume,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.PlayArrow, stringResource(R.string.skipped_action_resume))
                    }
                }
                entry.reason == SkipReason.CALLS_OFF && !settings.calls -> {
                    Button(
                        onClick = onEnableCalls,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.Call, stringResource(R.string.skipped_action_enable_calls))
                    }
                }
                entry.reason == SkipReason.NOTIFICATIONS_OFF && !settings.notifications -> {
                    Button(
                        onClick = onEnableNotifications,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.Notifications, stringResource(R.string.skipped_action_enable_notifs))
                    }
                }
                entry.reason == SkipReason.CALL_CONTACTS_OFF && !settings.callContacts -> {
                    Button(
                        onClick = onEnableCallContacts,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.Person, stringResource(R.string.skipped_action_enable_call_contacts))
                    }
                }
                entry.reason == SkipReason.CALL_UNKNOWN_OFF && !settings.callUnknown -> {
                    Button(
                        onClick = onEnableCallUnknown,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.Call, stringResource(R.string.skipped_action_enable_call_unknown))
                    }
                }
            }

            if (entry.kind == AlertKind.NOTIFICATION && entry.packageName.isNotBlank()) {
                if (existingRule != null) {
                    SwitchRow(
                        index = 0,
                        count = 1,
                        title = existingRule.appName,
                        description = stringResource(if (existingRule.buzz) R.string.rule_buzzes else R.string.rule_quiet),
                        checked = existingRule.buzz,
                        onCheckedChange = { onSaveAppRule(existingRule.copy(buzz = it)) },
                        conditions = existingRule.conditions
                    )
                    OutlinedButton(
                        onClick = { onCustomiseAppRule(existingRule.packageName) },
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.Tune, stringResource(R.string.skipped_action_customise))
                    }
                } else {
                    Text(
                        text = stringResource(
                            if (entry.reason.overridableByCondition) R.string.skipped_sheet_condition_hint
                            else R.string.skipped_sheet_app_hint,
                            entry.appName
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val addBuzz = {
                        onSaveAppRule(AppRule(entry.packageName, entry.appName, buzz = true))
                        if (entry.reason.overridableByCondition) {
                            onCustomiseAppRule(entry.packageName)
                        } else {
                            onDismiss()
                            Toast.makeText(
                                context,
                                context.getString(R.string.skipped_toast_rule_added, entry.appName),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    if (hasQuickToggle) {
                        FilledTonalButton(
                            onClick = addBuzz,
                            modifier = Modifier.fillMaxWidth(),
                            shapes = ButtonDefaults.shapes()
                        ) {
                            ButtonLabel(Icons.Rounded.NotificationsActive, stringResource(R.string.skipped_action_buzz_app, entry.appName))
                        }
                    } else {
                        Button(
                            onClick = addBuzz,
                            modifier = Modifier.fillMaxWidth(),
                            shapes = ButtonDefaults.shapes()
                        ) {
                            ButtonLabel(Icons.Rounded.NotificationsActive, stringResource(R.string.skipped_action_buzz_app, entry.appName))
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            onSaveAppRule(AppRule(entry.packageName, entry.appName, buzz = false))
                            onDismiss()
                            Toast.makeText(
                                context,
                                context.getString(R.string.skipped_toast_rule_added, entry.appName),
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.NotificationsOff, stringResource(R.string.skipped_action_quiet_app, entry.appName))
                    }
                }
            } else if (!hasQuickToggle) {
                Text(
                    text = stringResource(
                        if (entry.reason == SkipReason.TRIAL_ENDED) R.string.skipped_sheet_trial_hint
                        else R.string.skipped_sheet_call_hint
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Stable, unique LazyColumn keys for newest-first activity entries. Ties on the same timestamp are
 * numbered from the oldest entry up so prepending newer buzzes never shifts older keys.
 */
internal fun activityItemKeys(entries: List<ActivityEntry>): List<String> =
    stableItemKeys(entries) { "${it.atMillis}-${it.kind.ordinal}-${it.appName.orEmpty()}" }

/** Stable, unique LazyColumn keys for newest-first skipped entries. */
internal fun skippedItemKeys(entries: List<SkippedEntry>): List<String> =
    stableItemKeys(entries) { "skip-${it.atMillis}-${it.kind.ordinal}-${it.packageName}-${it.reason.ordinal}" }

private fun <T> stableItemKeys(entries: List<T>, baseKey: (T) -> String): List<String> {
    val seen = HashMap<String, Int>(entries.size)
    val keys = arrayOfNulls<String>(entries.size)
    for (i in entries.lastIndex downTo 0) {
        val base = baseKey(entries[i])
        val n = (seen[base] ?: 0) + 1
        seen[base] = n
        keys[i] = if (n == 1) base else "$base#$n"
    }
    return keys.requireNoNulls().asList()
}

@Composable
private fun skipReasonText(reason: SkipReason, kind: AlertKind): String = stringResource(
    when (reason) {
        SkipReason.PAUSED -> R.string.skip_reason_paused
        SkipReason.CALLS_OFF -> R.string.skip_reason_calls_off
        SkipReason.NOTIFICATIONS_OFF -> R.string.skip_reason_notifs_off
        SkipReason.TEXT_RULE -> R.string.skip_reason_text_rule
        SkipReason.CONTACT_RULE -> if (kind == AlertKind.CALL) R.string.skip_reason_caller_rule else R.string.skip_reason_contact_rule
        SkipReason.APP_RULE -> R.string.skip_reason_app_rule
        SkipReason.CALL_CONTACTS_OFF -> R.string.skip_reason_call_contacts_off
        SkipReason.CALL_UNKNOWN_OFF -> R.string.skip_reason_call_unknown_off
        SkipReason.NOTIF_OTHERS_OFF -> R.string.skip_reason_notif_others_off
        SkipReason.DND -> R.string.skip_reason_dnd
        SkipReason.IN_USE -> R.string.skip_reason_in_use
        SkipReason.QUIET_HOURS -> R.string.skip_reason_quiet_hours
        SkipReason.COOLDOWN -> R.string.skip_reason_cooldown
        SkipReason.TRIAL_ENDED -> R.string.skip_reason_trial_ended
    }
)

/** Test buzz in a card, with how the last buzz went, or why it's off when something on Home is stopping buzzes. */
@Composable
internal fun TestBuzzCard(busy: Boolean, ready: Boolean, lastRun: BuzzRun?, onTestBuzz: () -> Unit) {
    ExpressiveStatusCard(
        title = stringResource(R.string.test_card_title),
        subtitle = stringResource(if (ready) R.string.test_card_desc else R.string.band_blocked_hint),
        icon = Icons.Rounded.Vibration,
        statusText = stringResource(
            when {
                busy -> R.string.test_status_busy
                !ready -> R.string.test_status_blocked
                lastRun == null -> R.string.test_status_never
                lastRun.steps[BuzzStep.BUZZ] is StepState.Done -> R.string.test_status_worked
                else -> R.string.test_status_failed
            }
        ),
        accentColor = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Button(
            onClick = onTestBuzz,
            enabled = ready && !busy,
            modifier = Modifier.fillMaxWidth(),
            shapes = ButtonDefaults.shapes()
        ) {
            TestBuzzButtonContent(busy)
        }
    }
}

@Composable
private fun StepList(run: BuzzRun?) {
    if (run == null) {
        EmptyRuleHint(stringResource(R.string.steps_empty), Icons.Rounded.Checklist)
        return
    }
    val steps = BuzzStep.entries
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        steps.forEachIndexed { index, step ->
            val stepState = run.steps[step] ?: StepState.Waiting
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = index, count = steps.size),
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                verticalAlignment = Alignment.CenterVertically,
                leadingContent = { StepIcon(stepState) },
                supportingContent = (stepState as? StepState.Failed)?.let { failed ->
                    { Text(errorText(failed.failure.error, failed.failure.detail), color = MaterialTheme.colorScheme.error) }
                },
                trailingContent = {
                    when (stepState) {
                        is StepState.Done -> Text(stringResource(R.string.step_seconds, seconds(stepState.millis)))
                        StepState.Waiting -> Text(stringResource(R.string.step_waiting))
                        else -> Unit
                    }
                }
            ) {
                Text(stringResource(step.titleRes))
            }
        }
    }
}

@Composable
private fun StepIcon(state: StepState) {
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        when (state) {
            StepState.Waiting -> Icon(Icons.Rounded.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
            StepState.Running -> LoadingIndicator(modifier = Modifier.size(24.dp))
            is StepState.Done -> Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
            is StepState.Failed -> Icon(Icons.Rounded.Error, null, tint = MaterialTheme.colorScheme.error)
        }
    }
}

private val BuzzStep.titleRes
    get() = when (this) {
        BuzzStep.FOUND -> R.string.step_found
        BuzzStep.LINK -> R.string.step_link
        BuzzStep.SECURE -> R.string.step_secure
        BuzzStep.BUZZ -> R.string.step_buzz
        BuzzStep.HANDBACK -> R.string.step_handback
    }

@Composable
internal fun errorText(error: BuzzError?, detail: String?): String = when (error) {
    BuzzError.BLUETOOTH_OFF -> stringResource(R.string.error_bluetooth_off)
    BuzzError.NO_PERMISSION -> stringResource(R.string.error_no_permission)
    BuzzError.NOT_PAIRED -> stringResource(R.string.error_not_paired)
    BuzzError.OUT_OF_REACH -> stringResource(R.string.error_out_of_reach)
    BuzzError.NO_ANSWER -> stringResource(R.string.error_no_answer)
    BuzzError.SECURE -> stringResource(R.string.error_secure)
    BuzzError.REJECTED -> stringResource(R.string.error_rejected)
    BuzzError.UNEXPECTED, null -> stringResource(R.string.error_unexpected, detail ?: "?")
}

internal fun seconds(millis: Long) = String.format(Locale.getDefault(), "%.1f", millis / 1000.0)

internal fun clockTime(context: Context, millis: Long): String = DateFormat.getTimeFormat(context).format(Date(millis))

// Previews

private val PreviewRun = BuzzRun(
    startedAtMillis = 0,
    steps = mapOf(
        BuzzStep.FOUND to StepState.Done(180),
        BuzzStep.LINK to StepState.Done(420),
        BuzzStep.SECURE to StepState.Done(2_310),
        BuzzStep.BUZZ to StepState.Running,
        BuzzStep.HANDBACK to StepState.Waiting
    )
)

private val PreviewActivity = listOf(
    ActivityEntry(atMillis = 1_763_900_000_000, kind = AlertKind.NOTIFICATION, appName = "WhatsApp", tookMillis = 2_800),
    ActivityEntry(atMillis = 1_763_899_000_000, kind = AlertKind.CALL, appName = "Phone", error = BuzzError.SECURE),
    ActivityEntry(atMillis = 1_763_898_000_000, kind = AlertKind.TEST, tookMillis = 3_100)
)

private val PreviewSkipped = listOf(
    SkippedEntry(1_763_900_500_000, AlertKind.NOTIFICATION, "Gmail", "com.google.android.gm", SkipReason.IN_USE),
    SkippedEntry(1_763_899_500_000, AlertKind.NOTIFICATION, "Slack", "com.Slack", SkipReason.COOLDOWN),
    SkippedEntry(1_763_898_500_000, AlertKind.CALL, "Phone", "com.google.android.dialer", SkipReason.DND)
)

@Preview(showBackground = true, heightDp = 1400)
@Composable
fun BuzzesScreenPreviewBuzzing() {
    AirAlertsTheme {
        BuzzesContent(
            state = BuzzesUiState(busy = true, lastRun = PreviewRun, activity = PreviewActivity, skipped = PreviewSkipped),
            onTestBuzz = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
fun BuzzesScreenPreviewEmpty() {
    AirAlertsTheme {
        BuzzesContent(state = BuzzesUiState(), onTestBuzz = {})
    }
}

@Preview(showBackground = true)
@Composable
fun BuzzesScreenPreviewBlocked() {
    AirAlertsTheme {
        BuzzesContent(state = BuzzesUiState(environment = Environment(bluetoothOn = false)), onTestBuzz = {})
    }
}
