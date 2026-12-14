@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Launch
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mwilky.airalerts.AlertSettings
import com.mwilky.airalerts.ConditionMode
import com.mwilky.airalerts.Cooldown
import com.mwilky.airalerts.QuietHoursRepeat
import com.mwilky.airalerts.QuietHoursSchedule
import com.mwilky.airalerts.QuietWindow
import com.mwilky.airalerts.R
import com.mwilky.airalerts.RingSpeed
import com.mwilky.airalerts.RuleConditions
import com.mwilky.airalerts.SettingsBackup
import com.mwilky.airalerts.band.BuzzPattern
import com.mwilky.airalerts.localeWeekendDays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** What the Settings tab can change. */
sealed interface ConditionsAction {
    data class ChangeCallPattern(val pattern: BuzzPattern) : ConditionsAction
    data class ChangeNotifPattern(val pattern: BuzzPattern) : ConditionsAction
    data class TryPattern(val pattern: BuzzPattern) : ConditionsAction
    data class ChangeRingSpeed(val speed: RingSpeed) : ConditionsAction
    data class ChangeCooldown(val cooldown: Cooldown) : ConditionsAction
    data class ToggleDnd(val on: Boolean) : ConditionsAction
    data class ToggleInUse(val on: Boolean) : ConditionsAction
    data class ToggleQuietHours(val on: Boolean) : ConditionsAction
    data class ChangeWindow(val start: Int, val end: Int) : ConditionsAction
    data class ChangeRepeat(val repeat: QuietHoursRepeat) : ConditionsAction
    data class ChangeWeekend(val start: Int, val end: Int) : ConditionsAction
    data class ChangeDay(val day: DayOfWeek, val window: QuietWindow) : ConditionsAction
}

/**
 * The Settings tab: the buzz pattern, Do Not Disturb, the phone being in use and quiet hours, which
 * every rule follows unless it overrides them.
 */
@Composable
fun ConditionsScreen(viewModel: HomeViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.conditionsState.collectAsStateWithLifecycle()
    val versionName = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    var pendingImportJson by rememberSaveable { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = runCatching {
                val json = viewModel.exportBackupJson()
                withContext(Dispatchers.IO) {
                    // Truncate ("wt") so overwriting a larger file leaves no trailing bytes.
                    val out = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("Unable to open output stream")
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
            }.onFailure { Log.w(TAG, "Backup export failed", it) }.isSuccess
            Toast.makeText(
                context,
                if (ok) R.string.backup_exported else R.string.backup_export_failed,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        readBoundedUtf8(input, MAX_BACKUP_BYTES)
                    }
                }.onFailure { Log.w(TAG, "Backup read failed", it) }.getOrNull()
            }
            if (raw != null && SettingsBackup.decode(raw) != null) {
                pendingImportJson = raw
            } else {
                Toast.makeText(context, R.string.backup_invalid, Toast.LENGTH_SHORT).show()
            }
        }
    }

    ConditionsContent(
        settings = state.settings,
        onAction = viewModel::onConditionsAction,
        canTry = state.environment.canBuzz && state.entitled && !state.busy,
        batteryUnrestricted = state.environment.batteryUnrestricted,
        versionName = versionName,
        onOpenAppBatterySettings = {
            safeStartActivity(
                context,
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            )
        },
        onExportBackup = {
            runCatching { exportLauncher.launch(SettingsBackup.FILE_NAME) }
                .onFailure {
                    Log.w(TAG, "CreateDocument unavailable", it)
                    Toast.makeText(context, R.string.backup_export_failed, Toast.LENGTH_SHORT).show()
                }
        },
        onImportBackup = {
            runCatching { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                .onFailure {
                    Log.w(TAG, "OpenDocument unavailable", it)
                    Toast.makeText(context, R.string.backup_invalid, Toast.LENGTH_SHORT).show()
                }
        },
        onOpenPrivacyPolicy = {
            safeStartActivity(context, Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)))
        },
        onOpenSupport = {
            val subject = if (versionName.isNotEmpty()) "Air Alerts (v$versionName)" else "Air Alerts"
            val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL?subject=${Uri.encode(subject)}"))
            if (mail.resolveActivity(context.packageManager) != null) {
                safeStartActivity(context, mail)
            } else {
                safeStartActivity(context, Intent(Intent.ACTION_VIEW, Uri.parse(ISSUES_URL)))
            }
        }
    )

    pendingImportJson?.let { raw ->
        val decoded = remember(raw) { SettingsBackup.decode(raw) }
        if (decoded == null) {
            pendingImportJson = null
        } else {
            val ruleCount = decoded.callerRules.size + decoded.senderRules.size +
                decoded.appRules.size + decoded.textRules.size
            val ruleSummary = if (ruleCount == 0) {
                stringResource(R.string.rule_count_none)
            } else {
                pluralStringResource(R.plurals.rule_count, ruleCount, ruleCount)
            }
            AlertDialog(
                onDismissRequest = { pendingImportJson = null },
                title = { Text(stringResource(R.string.backup_import_confirm_title)) },
                text = { Text(stringResource(R.string.backup_import_confirm_desc, ruleSummary)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingImportJson = null
                            scope.launch {
                                viewModel.restoreBackup(decoded)
                                Toast.makeText(context, R.string.backup_restored, Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Text(stringResource(R.string.backup_import_confirm_btn))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingImportJson = null }) {
                        Text(stringResource(R.string.dialog_cancel))
                    }
                }
            )
        }
    }
}

/** Which quiet window a time picker is changing. */
private sealed interface QuietTarget {
    /** Every day's, or the weekdays'. */
    data object Main : QuietTarget
    data object Weekend : QuietTarget
    data class Day(val day: DayOfWeek) : QuietTarget
}

/**
 * A time picker open on [target]'s start or [end]. A day's row asks for both in turn, holding the
 * chosen start in [pendingStart] until the end is picked.
 */
private data class QuietTimeEdit(val target: QuietTarget, val end: Boolean, val pendingStart: Int? = null)

@Composable
fun ConditionsContent(
    settings: AlertSettings,
    onAction: (ConditionsAction) -> Unit = {},
    canTry: Boolean = true,
    batteryUnrestricted: Boolean = true,
    versionName: String = "",
    onOpenAppBatterySettings: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {},
    onOpenSupport: () -> Unit = {}
) {
    val locales = LocalConfiguration.current.locales
    val locale = if (locales.isEmpty) Locale.getDefault() else locales[0]
    val weekendDays = remember(locale) { localeWeekendDays(locale) }
    val firstDay = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val schedule = settings.quietSchedule
    val mainWindow = QuietWindow(settings.quietStart, settings.quietEnd)
    val weekendWindow = schedule.weekend ?: mainWindow
    fun windowOf(target: QuietTarget): QuietWindow = when (target) {
        QuietTarget.Main -> mainWindow
        QuietTarget.Weekend -> weekendWindow
        // A day's own times, or what weekdays and weekends would give it.
        is QuietTarget.Day -> schedule.copy(repeat = QuietHoursRepeat.EACH_DAY).windowFor(target.day, mainWindow, weekendDays)
    }
    var editing by rememberSaveable(stateSaver = QuietTimeEditSaver) { mutableStateOf<QuietTimeEdit?>(null) }
    var showingLicences by rememberSaveable { mutableStateOf(false) }

    PageScaffold(title = stringResource(R.string.nav_settings)) {
        ListItem(
            leadingContent = {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            },
            colors = ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ),
            shapes = ListItemDefaults.shapes(shape = MaterialTheme.shapes.large)
        ) {
            Text(text = stringResource(R.string.conditions_defaults_desc), style = MaterialTheme.typography.bodyMedium)
        }

        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RuleGroupHeader(stringResource(R.string.settings_buzz_header))
            // More space between options than within one, so each option reads as its own group.
            Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
                val patternOptions = BuzzPattern.entries.map { it to patternLabel(it) }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceGroup(
                        title = stringResource(R.string.settings_call_pattern_title),
                        description = patternDescription(settings.callBuzzPattern),
                        options = patternOptions,
                        selected = settings.callBuzzPattern,
                        onSelect = { onAction(ConditionsAction.ChangeCallPattern(it)) }
                    )
                    OutlinedButton(
                        onClick = { onAction(ConditionsAction.TryPattern(settings.callBuzzPattern)) },
                        enabled = canTry,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.Vibration, stringResource(R.string.settings_call_pattern_try))
                    }
                }
                ChoiceGroup(
                    title = stringResource(R.string.settings_ring_title),
                    description = stringResource(
                        when (settings.ringSpeed) {
                            RingSpeed.FAST -> R.string.ring_gap_desc_fast
                            RingSpeed.MEDIUM -> R.string.ring_gap_desc_medium
                            RingSpeed.SLOW -> R.string.ring_gap_desc_slow
                        }
                    ),
                    options = listOf(
                        RingSpeed.FAST to stringResource(R.string.ring_gap_fast),
                        RingSpeed.MEDIUM to stringResource(R.string.ring_gap_medium),
                        RingSpeed.SLOW to stringResource(R.string.ring_gap_slow)
                    ),
                    selected = settings.ringSpeed,
                    onSelect = { onAction(ConditionsAction.ChangeRingSpeed(it)) }
                )
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceGroup(
                        title = stringResource(R.string.settings_notif_pattern_title),
                        description = patternDescription(settings.notifBuzzPattern),
                        options = patternOptions,
                        selected = settings.notifBuzzPattern,
                        onSelect = { onAction(ConditionsAction.ChangeNotifPattern(it)) }
                    )
                    OutlinedButton(
                        onClick = { onAction(ConditionsAction.TryPattern(settings.notifBuzzPattern)) },
                        enabled = canTry,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonLabel(Icons.Rounded.Vibration, stringResource(R.string.settings_notif_pattern_try))
                    }
                }
                ChoiceGroup(
                    title = stringResource(R.string.cooldown_title),
                    description = cooldownDescription(settings.cooldown),
                    options = Cooldown.entries.map { it to cooldownLabel(it) },
                    selected = settings.cooldown,
                    onSelect = { onAction(ConditionsAction.ChangeCooldown(it)) }
                )
            }
        }

        // One item on the page, so the gap above the quiet hours controls collapses with them
        // rather than jumping shut after they have gone. The top padding keeps the gap between
        // sections wider than the gap between options.
        Column(modifier = Modifier.padding(top = 12.dp)) {
            RuleGroupHeader(stringResource(R.string.settings_conditions_header))
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SwitchRow(
                    index = 0,
                    count = 3,
                    title = stringResource(R.string.conditions_dnd_title),
                    description = stringResource(R.string.conditions_dnd_desc),
                    checked = settings.dndQuiet,
                    onCheckedChange = { onAction(ConditionsAction.ToggleDnd(it)) }
                )
                SwitchRow(
                    index = 1,
                    count = 3,
                    title = stringResource(R.string.conditions_in_use_title),
                    description = stringResource(R.string.conditions_in_use_desc),
                    checked = settings.inUseQuiet,
                    onCheckedChange = { onAction(ConditionsAction.ToggleInUse(it)) }
                )
                SwitchRow(
                    index = 2,
                    count = 3,
                    title = stringResource(R.string.conditions_quiet_hours_title),
                    description = stringResource(R.string.conditions_quiet_hours_desc),
                    checked = settings.quietHours,
                    onCheckedChange = { onAction(ConditionsAction.ToggleQuietHours(it)) }
                )
            }

            AnimatedVisibility(
                visible = settings.quietHours,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                    fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                    fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec())
            ) {
                Column(
                    modifier = Modifier.padding(top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ConnectedChoice(
                        options = listOf(
                            QuietHoursRepeat.EVERY_DAY to stringResource(R.string.conditions_quiet_hours_every_day),
                            QuietHoursRepeat.WEEKDAYS_WEEKENDS to stringResource(R.string.conditions_quiet_hours_weekends_differ),
                            QuietHoursRepeat.EACH_DAY to stringResource(R.string.conditions_quiet_hours_custom)
                        ),
                        selected = schedule.repeat,
                        onSelect = { onAction(ConditionsAction.ChangeRepeat(it)) }
                    )
                    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
                    AnimatedContent(
                        targetState = schedule.repeat,
                        transitionSpec = {
                            (fadeIn(effects) + expandVertically(spatial))
                                .togetherWith(fadeOut(effects) + shrinkVertically(spatial))
                                .using(SizeTransform(clip = false) { _, _ -> spatial })
                        },
                        label = "quietHoursRepeat"
                    ) { repeatMode ->
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            when (repeatMode) {
                                QuietHoursRepeat.EVERY_DAY -> QuietWindowButtons(
                                    window = mainWindow,
                                    onEditStart = { editing = QuietTimeEdit(QuietTarget.Main, end = false) },
                                    onEditEnd = { editing = QuietTimeEdit(QuietTarget.Main, end = true) }
                                )
                                QuietHoursRepeat.WEEKDAYS_WEEKENDS -> {
                                    QuietWindowGroup(stringResource(R.string.conditions_quiet_hours_weekdays)) {
                                        QuietWindowButtons(
                                            window = mainWindow,
                                            onEditStart = { editing = QuietTimeEdit(QuietTarget.Main, end = false) },
                                            onEditEnd = { editing = QuietTimeEdit(QuietTarget.Main, end = true) }
                                        )
                                    }
                                    QuietWindowGroup(stringResource(R.string.conditions_quiet_hours_weekends)) {
                                        QuietWindowButtons(
                                            window = weekendWindow,
                                            onEditStart = { editing = QuietTimeEdit(QuietTarget.Weekend, end = false) },
                                            onEditEnd = { editing = QuietTimeEdit(QuietTarget.Weekend, end = true) }
                                        )
                                    }
                                }
                                QuietHoursRepeat.EACH_DAY -> Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                                    repeat(7) { index ->
                                        val day = firstDay.plus(index.toLong())
                                        val window = windowOf(QuietTarget.Day(day))
                                        QuietDayRow(
                                            index = index,
                                            count = 7,
                                            day = day.getDisplayName(TextStyle.FULL, locale),
                                            window = window,
                                            onClick = { editing = QuietTimeEdit(QuietTarget.Day(day), end = false) },
                                            onEnabledChange = { onAction(ConditionsAction.ChangeDay(day, window.copy(enabled = it))) }
                                        )
                                    }
                                }
                            }
                            if (repeatMode != QuietHoursRepeat.EVERY_DAY) {
                                Text(
                                    text = stringResource(R.string.conditions_quiet_hours_overnight),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RuleGroupHeader(stringResource(R.string.settings_background_header))
            SegmentedListItem(
                onClick = onOpenAppBatterySettings,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                verticalAlignment = Alignment.CenterVertically,
                leadingContent = {
                    Icon(
                        imageVector = if (batteryUnrestricted) Icons.Rounded.CheckCircle else Icons.Rounded.BatteryAlert,
                        contentDescription = null,
                        tint = if (batteryUnrestricted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                supportingContent = {
                    Text(
                        stringResource(
                            if (batteryUnrestricted) R.string.settings_battery_unrestricted_desc
                            else R.string.settings_battery_optimised_desc
                        )
                    )
                },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Rounded.Launch, contentDescription = null)
                }
            ) {
                Text(stringResource(R.string.settings_battery_title))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RuleGroupHeader(stringResource(R.string.settings_backup_header))
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SegmentedListItem(
                    onClick = onExportBackup,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { Icon(Icons.Rounded.FileUpload, contentDescription = null) },
                    supportingContent = { Text(stringResource(R.string.settings_export_desc)) }
                ) {
                    Text(stringResource(R.string.settings_export_title))
                }
                SegmentedListItem(
                    onClick = onImportBackup,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
                    supportingContent = { Text(stringResource(R.string.settings_import_desc)) }
                ) {
                    Text(stringResource(R.string.settings_import_title))
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RuleGroupHeader(stringResource(R.string.settings_about_header))
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SegmentedListItem(
                    onClick = onOpenPrivacyPolicy,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 4),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { Icon(Icons.Rounded.Policy, contentDescription = null) },
                    supportingContent = { Text(stringResource(R.string.settings_privacy_desc)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.Launch, contentDescription = null) }
                ) {
                    Text(stringResource(R.string.settings_privacy_title))
                }
                SegmentedListItem(
                    onClick = onOpenSupport,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 4),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { Icon(Icons.Rounded.Email, contentDescription = null) },
                    supportingContent = { Text(stringResource(R.string.settings_support_desc)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.Launch, contentDescription = null) }
                ) {
                    Text(stringResource(R.string.settings_support_title))
                }
                SegmentedListItem(
                    onClick = { showingLicences = true },
                    shapes = ListItemDefaults.segmentedShapes(index = 2, count = 4),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { Icon(Icons.Rounded.Description, contentDescription = null) },
                    supportingContent = { Text(stringResource(R.string.settings_licences_desc)) }
                ) {
                    Text(stringResource(R.string.settings_licences_title))
                }
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(index = 3, count = 4),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                    supportingContent = {
                        Text(
                            if (versionName.isNotEmpty()) stringResource(R.string.settings_version_value, versionName)
                            else stringResource(R.string.app_name)
                        )
                    }
                ) {
                    Text(stringResource(R.string.settings_version_title))
                }
            }
            Text(
                text = stringResource(R.string.unofficial_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
        }
    }

    if (showingLicences) {
        OpenSourceLicencesDialog(onDismiss = { showingLicences = false })
    }

    editing?.let { edit ->
        val window = windowOf(edit.target)
        val field = stringResource(if (edit.end) R.string.conditions_quiet_hours_end else R.string.conditions_quiet_hours_start)
        val targetName = when (val target = edit.target) {
            QuietTarget.Main -> if (schedule.repeat == QuietHoursRepeat.EVERY_DAY) null
                else stringResource(R.string.conditions_quiet_hours_weekdays)
            QuietTarget.Weekend -> stringResource(R.string.conditions_quiet_hours_weekends)
            is QuietTarget.Day -> target.day.getDisplayName(TextStyle.FULL, locale)
        }
        // A day's start and end pickers open one after the other, each fresh.
        key(edit) {
            QuietHoursTimePickerDialog(
                title = targetName?.let { stringResource(R.string.conditions_quiet_hours_dialog_title, it, field) } ?: field,
                initialMinutes = if (edit.end) window.endMinutes else window.startMinutes,
                onDismiss = { editing = null },
                onConfirm = { minutes ->
                    editing = null
                    when (val target = edit.target) {
                        QuietTarget.Main -> if (edit.end) onAction(ConditionsAction.ChangeWindow(window.startMinutes, minutes))
                            else onAction(ConditionsAction.ChangeWindow(minutes, window.endMinutes))
                        QuietTarget.Weekend -> if (edit.end) onAction(ConditionsAction.ChangeWeekend(window.startMinutes, minutes))
                            else onAction(ConditionsAction.ChangeWeekend(minutes, window.endMinutes))
                        // Picking a day's times switches it on.
                        is QuietTarget.Day -> if (edit.end) {
                            onAction(ConditionsAction.ChangeDay(target.day, QuietWindow(edit.pendingStart ?: window.startMinutes, minutes)))
                        } else {
                            editing = edit.copy(end = true, pendingStart = minutes)
                        }
                    }
                }
            )
        }
    }
}

@Composable
internal fun patternLabel(pattern: BuzzPattern) = stringResource(
    when (pattern) {
        BuzzPattern.SINGLE -> R.string.pattern_single
        BuzzPattern.DOUBLE -> R.string.pattern_double
        BuzzPattern.LONG -> R.string.pattern_long
    }
)

@Composable
internal fun patternDescription(pattern: BuzzPattern) = stringResource(
    when (pattern) {
        BuzzPattern.SINGLE -> R.string.pattern_desc_single
        BuzzPattern.DOUBLE -> R.string.pattern_desc_double
        BuzzPattern.LONG -> R.string.pattern_desc_long
    }
)

@Composable
internal fun cooldownLabel(cooldown: Cooldown) = stringResource(
    when (cooldown) {
        Cooldown.OFF -> R.string.cooldown_off
        Cooldown.ONE_MINUTE -> R.string.cooldown_one_minute
        Cooldown.FIVE_MINUTES -> R.string.cooldown_five_minutes
        Cooldown.FIFTEEN_MINUTES -> R.string.cooldown_fifteen_minutes
    }
)

@Composable
internal fun cooldownDescription(cooldown: Cooldown) = stringResource(
    when (cooldown) {
        Cooldown.OFF -> R.string.cooldown_desc_off
        Cooldown.ONE_MINUTE -> R.string.cooldown_desc_one_minute
        Cooldown.FIVE_MINUTES -> R.string.cooldown_desc_five_minutes
        Cooldown.FIFTEEN_MINUTES -> R.string.cooldown_desc_fifteen_minutes
    }
)

@Composable
private fun QuietWindowGroup(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        content()
    }
}

/** A quiet window's start and end, each a button that opens a time picker. */
@Composable
internal fun QuietWindowButtons(window: QuietWindow, onEditStart: () -> Unit, onEditEnd: () -> Unit) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(onClick = onEditStart, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
            ButtonLabel(
                Icons.Rounded.Schedule,
                stringResource(
                    R.string.conditions_quiet_hours_button,
                    stringResource(R.string.conditions_quiet_hours_start),
                    formatClockMinutes(context, window.startMinutes)
                )
            )
        }
        OutlinedButton(onClick = onEditEnd, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
            ButtonLabel(
                Icons.Rounded.Schedule,
                stringResource(
                    R.string.conditions_quiet_hours_button,
                    stringResource(R.string.conditions_quiet_hours_end),
                    formatClockMinutes(context, window.endMinutes)
                )
            )
        }
    }
}

/** A day in the Custom list: tapping it picks the start, then the end. */
@Composable
private fun QuietDayRow(
    index: Int,
    count: Int,
    day: String,
    window: QuietWindow,
    onClick: () -> Unit,
    onEnabledChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        verticalAlignment = Alignment.CenterVertically,
        supportingContent = {
            Text(
                if (window.enabled) {
                    stringResource(
                        R.string.conditions_quiet_hours_range,
                        formatClockMinutes(context, window.startMinutes),
                        formatClockMinutes(context, window.endMinutes)
                    )
                } else {
                    stringResource(R.string.conditions_quiet_hours_day_off)
                }
            )
        },
        trailingContent = { Switch(checked = window.enabled, onCheckedChange = onEnabledChange) }
    ) {
        Text(day)
    }
}

/**
 * A rule's or default row's own Do Not Disturb, in use, quiet hours, buzz pattern and cooldown
 * settings, saved as they change. Staying quiet in quiet hours brings its own times, starting from
 * the Settings tab's. [showCooldown] is for notification rules only, as calls always buzz. [header]
 * sits under the title, for settings only one kind of rule has (a text rule's words).
 */
@Composable
fun RuleConditionsSheet(
    title: String,
    conditions: RuleConditions,
    defaultWindow: QuietWindow,
    onUpdate: ((RuleConditions) -> RuleConditions) -> Unit,
    onDismiss: () -> Unit,
    showCooldown: Boolean = false,
    header: @Composable ColumnScope.() -> Unit = {}
) {
    var editingEnd by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val window = QuietWindow(conditions.quietStart ?: defaultWindow.startMinutes, conditions.quietEnd ?: defaultWindow.endMinutes)
    val modeOptions = ConditionMode.entries.zip(
        listOf(
            stringResource(R.string.editor_mode_default),
            stringResource(R.string.editor_mode_always),
            stringResource(R.string.editor_mode_skip)
        )
    )
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // A text rule's extra settings can outgrow the Fold's cover screen.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.headlineSmall)
            header()
            ChoiceGroup(
                title = stringResource(R.string.editor_dnd_title),
                description = stringResource(
                    when (conditions.dnd) {
                        ConditionMode.INHERIT -> R.string.editor_dnd_desc_default
                        ConditionMode.ALWAYS -> R.string.editor_dnd_desc_always
                        ConditionMode.SKIP -> R.string.editor_dnd_desc_skip
                    }
                ),
                options = modeOptions,
                selected = conditions.dnd,
                onSelect = { mode -> onUpdate { it.copy(dnd = mode) } }
            )
            ChoiceGroup(
                title = stringResource(R.string.editor_in_use_title),
                description = stringResource(
                    when (conditions.inUse) {
                        ConditionMode.INHERIT -> R.string.editor_in_use_desc_default
                        ConditionMode.ALWAYS -> R.string.editor_in_use_desc_always
                        ConditionMode.SKIP -> R.string.editor_in_use_desc_skip
                    }
                ),
                options = modeOptions,
                selected = conditions.inUse,
                onSelect = { mode -> onUpdate { it.copy(inUse = mode) } }
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ChoiceGroup(
                    title = stringResource(R.string.editor_quiet_title),
                    description = stringResource(
                        when (conditions.quiet) {
                            ConditionMode.INHERIT -> R.string.editor_quiet_desc_default
                            ConditionMode.ALWAYS -> R.string.editor_quiet_desc_always
                            ConditionMode.SKIP -> R.string.editor_quiet_desc_skip
                        }
                    ),
                    options = modeOptions,
                    selected = conditions.quiet,
                    onSelect = { mode ->
                        // Staying quiet keeps its own times, first taken from the Settings tab's.
                        onUpdate { current ->
                            if (mode == ConditionMode.SKIP) {
                                current.copy(
                                    quiet = mode,
                                    quietStart = current.quietStart ?: defaultWindow.startMinutes,
                                    quietEnd = current.quietEnd ?: defaultWindow.endMinutes
                                )
                            } else {
                                current.copy(quiet = mode)
                            }
                        }
                    }
                )
                AnimatedVisibility(
                    visible = conditions.quiet == ConditionMode.SKIP,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec())
                ) {
                    QuietWindowButtons(
                        window = window,
                        onEditStart = { editingEnd = false },
                        onEditEnd = { editingEnd = true }
                    )
                }
            }
            ChoiceGroup(
                title = stringResource(R.string.editor_pattern_title),
                description = conditions.pattern?.let { patternDescription(it) }
                    ?: stringResource(R.string.editor_pattern_desc_default),
                options = listOf<Pair<BuzzPattern?, String>>(null to stringResource(R.string.editor_mode_default)) +
                    BuzzPattern.entries.map { it to patternLabel(it) },
                selected = conditions.pattern,
                onSelect = { pattern -> onUpdate { it.copy(pattern = pattern) } }
            )
            if (showCooldown) {
                ChoiceGroup(
                    title = stringResource(R.string.cooldown_title),
                    description = conditions.cooldown?.let { cooldownDescription(it) }
                        ?: stringResource(R.string.editor_cooldown_desc_default),
                    options = listOf<Pair<Cooldown?, String>>(null to stringResource(R.string.editor_mode_default)) +
                        Cooldown.entries.map { it to cooldownLabel(it) },
                    selected = conditions.cooldown,
                    onSelect = { cooldown -> onUpdate { it.copy(cooldown = cooldown) } }
                )
            }
        }
    }

    editingEnd?.let { end ->
        key(end) {
            QuietHoursTimePickerDialog(
                title = stringResource(if (end) R.string.conditions_quiet_hours_end else R.string.conditions_quiet_hours_start),
                initialMinutes = if (end) window.endMinutes else window.startMinutes,
                onDismiss = { editingEnd = null },
                onConfirm = { minutes ->
                    editingEnd = null
                    onUpdate { current ->
                        if (end) {
                            current.copy(quietStart = current.quietStart ?: defaultWindow.startMinutes, quietEnd = minutes)
                        } else {
                            current.copy(quietStart = minutes, quietEnd = current.quietEnd ?: defaultWindow.endMinutes)
                        }
                    }
                }
            )
        }
    }
}

private val QuietTimeEditSaver = listSaver<QuietTimeEdit?, Any?>(
    save = { edit ->
        if (edit == null) emptyList() else listOf(
            when (val t = edit.target) {
                QuietTarget.Main -> "main"
                QuietTarget.Weekend -> "weekend"
                is QuietTarget.Day -> "day:${t.day.name}"
            },
            edit.end,
            edit.pendingStart
        )
    },
    restore = { list ->
        if (list.isEmpty()) return@listSaver null
        val tag = list.getOrNull(0) as? String ?: return@listSaver null
        val target = when {
            tag == "main" -> QuietTarget.Main
            tag == "weekend" -> QuietTarget.Weekend
            tag.startsWith("day:") -> DayOfWeek.entries.firstOrNull { it.name == tag.removePrefix("day:") }
                ?.let { QuietTarget.Day(it) } ?: return@listSaver null
            else -> return@listSaver null
        }
        val end = list.getOrNull(1) as? Boolean ?: return@listSaver null
        QuietTimeEdit(target, end, list.getOrNull(2) as? Int)
    }
)

// Previews

@Composable
private fun OpenSourceLicencesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_licences_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LicenceNotice(
                    name = stringResource(R.string.app_name),
                    licence = stringResource(R.string.licence_air_alerts)
                )
                LicenceNotice(
                    name = stringResource(R.string.licence_golden_gate_title),
                    licence = stringResource(R.string.licence_golden_gate_body)
                )
                LicenceNotice(
                    name = stringResource(R.string.licence_fitbit_air_title),
                    licence = stringResource(R.string.licence_fitbit_air_body)
                )
                LicenceNotice(
                    name = stringResource(R.string.licence_bouncy_castle_title),
                    licence = stringResource(R.string.licence_bouncy_castle_body)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_close))
            }
        }
    )
}

@Composable
private fun LicenceNotice(name: String, licence: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = name, style = MaterialTheme.typography.titleSmall)
        Text(
            text = licence,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Reads up to [maxBytes] from [input] as UTF-8, returning null if the stream exceeds that cap. */
private fun readBoundedUtf8(input: InputStream, maxBytes: Int): String? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > maxBytes) return null
        out.write(buf, 0, n)
    }
    return out.toString(Charsets.UTF_8.name())
}

private const val TAG = "AirAlerts"
private const val MAX_BACKUP_BYTES = 1_048_576
private const val PRIVACY_POLICY_URL = "https://github.com/mwilky/air-alerts/blob/main/PRIVACY_POLICY.md"
private const val ISSUES_URL = "https://github.com/mwilky/air-alerts/issues"
private const val SUPPORT_EMAIL = "mwilky.dev@gmail.com"

@Preview(showBackground = true, heightDp = 1600)
@Composable
fun ConditionsScreenPreview() {
    AirAlertsTheme {
        ConditionsContent(
            settings = AlertSettings(
                callBuzzPattern = BuzzPattern.LONG,
                notifBuzzPattern = BuzzPattern.DOUBLE,
                cooldown = Cooldown.FIVE_MINUTES,
                quietHours = true,
                quietSchedule = QuietHoursSchedule(QuietHoursRepeat.WEEKDAYS_WEEKENDS, QuietWindow(23 * 60 + 30, 9 * 60))
            ),
            batteryUnrestricted = false,
            versionName = "1.0.0"
        )
    }
}
