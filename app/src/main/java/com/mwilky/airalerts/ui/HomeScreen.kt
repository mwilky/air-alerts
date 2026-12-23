@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Launch
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mwilky.airalerts.ActivityEntry
import com.mwilky.airalerts.Licensing
import com.mwilky.airalerts.AlertKind
import com.mwilky.airalerts.AlertSettings
import com.mwilky.airalerts.AppRule
import com.mwilky.airalerts.ContactRule
import com.mwilky.airalerts.Contacts
import com.mwilky.airalerts.DefaultRow
import com.mwilky.airalerts.Environment
import com.mwilky.airalerts.PauseLength
import com.mwilky.airalerts.QuietWindow
import com.mwilky.airalerts.R
import com.mwilky.airalerts.TextMatch
import com.mwilky.airalerts.TextMatchField
import com.mwilky.airalerts.TextRule
import com.mwilky.airalerts.band.BandBattery
import com.mwilky.airalerts.currentMinutesOfWeek
import com.mwilky.airalerts.localeWeekendDays
import com.mwilky.airalerts.pauseMorningMinutes
import com.mwilky.airalerts.quietWeek

/** One page: a top bar and a scrolling column that stays phone-width on the Fold's inner screen. */
@Composable
internal fun PageScaffold(title: String, content: @Composable ColumnScope.() -> Unit) {
    PageScaffoldFrame(title) {
        ScrollingPage(topPadding = 16.dp, content = content)
    }
}

/** Same frame as [PageScaffold], backed by a single top-level [LazyColumn] to avoid nested scrolls. */
@Composable
internal fun LazyPageScaffold(
    title: String,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit
) {
    PageScaffoldFrame(title) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = state,
                modifier = Modifier
                    .widthIn(max = MaxPageWidth)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
                content = content
            )
        }
    }
}

@Composable
private fun PageScaffoldFrame(title: String, content: @Composable ColumnScope.() -> Unit) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        containerColor = pageHeaderColor(),
        topBar = {
            TopAppBar(
                title = { Text(title) },
                colors = pageHeaderBarColors(),
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        PageSheet(Modifier.padding(padding), content = content)
    }
}

/** The scrolling, phone-width column every page uses. */
@Composable
internal fun ScrollingPage(
    modifier: Modifier = Modifier,
    topPadding: Dp = 8.dp,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = MaxPageWidth)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = topPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            content()
            // The navigation bar below already clears the system bars.
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * The controls: Calls and Notifications pages, each led by any problem
 * stopping buzzes or the band's status.
 */
@Composable
fun HomeScreen(onBuy: () -> Unit = {}, onRestore: () -> Unit = {}, viewModel: HomeViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.homeState.collectAsStateWithLifecycle()
    val envSupport = rememberEnvironmentSupport(state.environment, viewModel::refreshEnvironment)

    // The system picker needs no Contacts permission. Which list it's for survives the trip.
    var pickingFor by rememberSaveable { mutableStateOf<ContactPickTarget?>(null) }
    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        val target = pickingFor ?: return@rememberLauncherForActivityResult
        pickingFor = null
        val pickedUri = uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val name = withContext(Dispatchers.IO) { Contacts.pickedName(context, pickedUri) } ?: return@launch
            val rule = ContactRule(id = UUID.randomUUID().toString(), name = name)
            val action = when (target) {
                ContactPickTarget.CALLER -> HomeAction.SaveCallerRule(rule)
                ContactPickTarget.SENDER -> HomeAction.SaveSenderRule(rule)
            }
            viewModel.onHomeAction(action)
        }
    }
    var pickingApp by rememberSaveable { mutableStateOf(false) }
    var showingPauseSheet by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable(stateSaver = EditTargetSaver) { mutableStateOf<EditTarget?>(null) }

    // Google Health has the band otherwise, so read the battery each time Home opens.
    LifecycleResumeEffect(envSupport.environment.canBuzz) {
        if (envSupport.environment.canBuzz) viewModel.checkBattery()
        onPauseOrDispose { }
    }

    HomeContent(
        state = state,
        environment = envSupport.environment,
        onAction = { action ->
            when (action) {
                HomeAction.AddCaller -> {
                    pickingFor = ContactPickTarget.CALLER
                    pickContact.launch(null)
                }
                HomeAction.AddSender -> {
                    pickingFor = ContactPickTarget.SENDER
                    pickContact.launch(null)
                }
                HomeAction.AddApp -> pickingApp = true
                // Saved once it has a word; until then the sheet keeps it.
                HomeAction.AddText -> editing = EditTarget.Text(UUID.randomUUID().toString())
                is HomeAction.EditRow -> editing = EditTarget.Row(action.row)
                is HomeAction.EditCaller -> editing = EditTarget.Caller(action.rule.id)
                is HomeAction.EditSender -> editing = EditTarget.Sender(action.rule.id)
                is HomeAction.EditApp -> editing = EditTarget.App(action.rule.packageName)
                is HomeAction.EditText -> editing = EditTarget.Text(action.rule.id)
                is HomeAction.ToggleCallFavourites -> {
                    viewModel.onHomeAction(action)
                    if (action.on) envSupport.actions.onAllowContacts()
                }
                is HomeAction.ToggleNotifFavourites -> {
                    viewModel.onHomeAction(action)
                    if (action.on) envSupport.actions.onAllowContacts()
                }
                else -> viewModel.onHomeAction(action)
            }
        },
        problems = envSupport.actions,
        onTestBuzz = viewModel::testBuzz,
        onBuy = onBuy,
        onRestore = onRestore,
        onOpenPauseSheet = { showingPauseSheet = true },
        onResume = viewModel::resume,
        onCheckBattery = viewModel::checkBattery
    )

    if (showingPauseSheet) {
        val now = remember { System.currentTimeMillis() }
        val morning = remember(state.settings, now) {
            pauseMorningMinutes(
                state.settings.quietHours,
                state.settings.quietWeek(localeWeekendDays()),
                currentMinutesOfWeek(now)
            )
        }
        PauseSheet(
            initialLength = state.lastPauseLength,
            morningMinutes = morning,
            onPause = viewModel::pause,
            onDismiss = { showingPauseSheet = false }
        )
    }

    editing?.let { target ->
        val settings = state.settings
        val defaultWindow = QuietWindow(settings.quietStart, settings.quietEnd)
        val close = { editing = null }
        when (target) {
            is EditTarget.Row -> RuleConditionsSheet(
                title = stringResource(target.row.titleRes),
                conditions = settings.conditionsOf(target.row),
                defaultWindow = defaultWindow,
                onUpdate = { viewModel.updateRowConditions(target.row, it) },
                onDismiss = close,
                showCooldown = target.row == DefaultRow.NOTIF_FAVOURITES || target.row == DefaultRow.NOTIF_OTHERS
            )
            is EditTarget.Caller -> settings.callerRules.firstOrNull { it.id == target.id }?.let { rule ->
                RuleConditionsSheet(rule.name, rule.conditions, defaultWindow, { viewModel.updateCallerConditions(rule.id, it) }, close)
            }
            is EditTarget.Sender -> settings.senderRules.firstOrNull { it.id == target.id }?.let { rule ->
                RuleConditionsSheet(rule.name, rule.conditions, defaultWindow, { viewModel.updateSenderConditions(rule.id, it) }, close, showCooldown = true)
            }
            is EditTarget.App -> settings.appRules.firstOrNull { it.packageName == target.packageName }?.let { rule ->
                RuleConditionsSheet(rule.appName, rule.conditions, defaultWindow, { viewModel.updateAppConditions(rule.packageName, it) }, close, showCooldown = true)
            }
            is EditTarget.Text -> TextRuleSheet(
                rule = settings.textRules.firstOrNull { it.id == target.id } ?: TextRule(target.id),
                defaultWindow = defaultWindow,
                onSave = { viewModel.onHomeAction(HomeAction.SaveTextRule(it)) },
                onDelete = viewModel::deleteTextRule,
                onDismiss = close,
                recentApps = state.recentApps
            )
        }
    }

    if (pickingApp) {
        AppPickerDialog(
            // Air Alerts never buzzes for its own notifications.
            alreadyAdded = state.settings.appRules.map { it.packageName }.toSet() + context.packageName,
            onDismiss = { pickingApp = false },
            onAppSelected = { packageName, appName ->
                pickingApp = false
                viewModel.onHomeAction(HomeAction.SaveAppRule(AppRule(packageName, appName)))
            },
            recentApps = state.recentApps
        )
    }
}

/** The title a default row shows on its page, for its conditions sheet. */
private val DefaultRow.titleRes: Int
    get() = when (this) {
        DefaultRow.CALL_FAVOURITES -> R.string.calls_fav_title
        DefaultRow.CALL_CONTACTS -> R.string.calls_contacts_title
        DefaultRow.CALL_UNKNOWN -> R.string.calls_unknown_title
        DefaultRow.NOTIF_FAVOURITES -> R.string.notifs_fav_title
        DefaultRow.NOTIF_OTHERS -> R.string.notifs_others_title
    }

private enum class ContactPickTarget { CALLER, SENDER }

private sealed interface EditTarget {
    data class Row(val row: DefaultRow) : EditTarget
    data class Caller(val id: String) : EditTarget
    data class Sender(val id: String) : EditTarget
    data class App(val packageName: String) : EditTarget
    data class Text(val id: String) : EditTarget
}

private val EditTargetSaver = listSaver<EditTarget?, String>(
    save = { target ->
        when (target) {
            null -> emptyList()
            is EditTarget.Row -> listOf("row", target.row.name)
            is EditTarget.Caller -> listOf("caller", target.id)
            is EditTarget.Sender -> listOf("sender", target.id)
            is EditTarget.App -> listOf("app", target.packageName)
            is EditTarget.Text -> listOf("text", target.id)
        }
    },
    restore = { list ->
        val kind = list.getOrNull(0) ?: return@listSaver null
        val id = list.getOrNull(1) ?: return@listSaver null
        when (kind) {
            "row" -> DefaultRow.entries.firstOrNull { it.name == id }?.let(EditTarget::Row)
            "caller" -> EditTarget.Caller(id)
            "sender" -> EditTarget.Sender(id)
            "app" -> EditTarget.App(id)
            "text" -> EditTarget.Text(id)
            else -> null
        }
    }
)

@Composable
fun HomeContent(
    state: HomeUiState,
    environment: Environment,
    onAction: (HomeAction) -> Unit = {},
    problems: ProblemActions = ProblemActions(),
    onTestBuzz: () -> Unit = {},
    onBuy: () -> Unit = {},
    onRestore: () -> Unit = {},
    onOpenPauseSheet: () -> Unit = {},
    onResume: () -> Unit = {},
    onCheckBattery: () -> Unit = {},
    initialPage: Int = 0
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val pagerState = rememberPagerState(initialPage) { 2 }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        containerColor = pageHeaderColor(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                colors = pageHeaderBarColors(),
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HomePageToggle(
                selectedIndex = pagerState.currentPage,
                onSelect = { page -> scope.launch { pagerState.animateScrollToPage(page) } },
                // A Bluetooth, Nearby devices or pairing problem below takes the chip's place.
                trailing = if (environment.canBuzz) {
                    { BandChip(state.latestActivity, state.battery, state.checkingBattery, state.busy, state.paused, state.licence?.entitled != false, onTestBuzz, onOpenPauseSheet, onResume) }
                } else null
            )
            // The cards and pages sit on a sheet below the header with the tabs strip.
            PageSheet {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.Top
                ) { page ->
                    // Top-level problem, pause and trial cards scroll with each page so stacked
                    // cards never push the page off-screen on compact or landscape viewports.
                    ScrollingPage(topPadding = 16.dp) {
                        ProblemCard(environment, state.settings, problems)
                        if (environment.canBuzz && isBatteryLow(state.battery)) {
                            LowBatteryCard(state.battery!!, state.checkingBattery, onCheckBattery)
                        }
                        if (state.paused) PausedCard(state.settings.pausedUntil, onResume, onOpenPauseSheet)
                        state.licence?.takeIf { !it.purchased }?.let { LicenseCard(it, onBuy, onRestore = onRestore) }
                        when (page) {
                            0 -> {
                                if (state.settings.calls && state.settings.callFavourites && !environment.contactsAccess) {
                                    ContactsCard(problems.onAllowContacts)
                                }
                                HomeCallsPage(state.settings, onAction)
                            }
                            else -> {
                                if (state.settings.notifications && state.settings.notifFavourites && !environment.contactsAccess) {
                                    ContactsCard(problems.onAllowContacts)
                                }
                                HomeNotifsPage(state.settings, onAction)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A red card naming a problem, with the button that fixes it. */
@Composable
internal fun Problem(title: Int, status: Int, desc: Int, icon: ImageVector, button: Int, buttonIcon: ImageVector, onClick: () -> Unit) {
    StandardDiagnosticCard(
        title = stringResource(title),
        subtitle = stringResource(desc),
        icon = icon,
        statusText = stringResource(status),
        isOk = false,
        bottomAction = {
            Button(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                ButtonLabel(buttonIcon, stringResource(button))
            }
        }
    )
}

/** The one thing stopping buzzes, most basic first, with its fix. */
@Composable
private fun ProblemCard(environment: Environment, settings: AlertSettings, problems: ProblemActions) {
    when {
        !environment.nearbyAllowed -> if (environment.canAskNearby) {
            Problem(R.string.nearby_title, R.string.nearby_status, R.string.nearby_desc, Icons.Rounded.NearbyError, R.string.nearby_btn, Icons.Rounded.Check, problems.onAllowNearby)
        } else {
            Problem(R.string.nearby_title, R.string.nearby_status, R.string.nearby_desc, Icons.Rounded.NearbyError, R.string.nearby_settings_btn, Icons.Rounded.Settings, problems.onOpenAppSettings)
        }
        !environment.bluetoothOn ->
            Problem(R.string.bluetooth_off_title, R.string.bluetooth_off_status, R.string.bluetooth_off_desc, Icons.Rounded.BluetoothDisabled, R.string.bluetooth_off_btn, Icons.Rounded.Bluetooth, problems.onTurnOnBluetooth)
        environment.bandPaired == false ->
            Problem(R.string.not_paired_title, R.string.not_paired_status, R.string.not_paired_desc, Icons.Rounded.Watch, R.string.not_paired_btn, Icons.AutoMirrored.Rounded.Launch, problems.onOpenGoogleHealth)
        (settings.calls || settings.notifications) && !environment.notificationAccess ->
            Problem(R.string.access_title, R.string.access_status, R.string.access_desc, Icons.Rounded.NotificationsOff, R.string.access_btn, Icons.Rounded.NotificationAdd, problems.onAllowNotificationAccess)
    }
}

/** Favourite contacts is on but Contacts isn't allowed, so favourites and saved contacts can't be told apart. */
@Composable
private fun ContactsCard(onAllow: () -> Unit) {
    Problem(R.string.contacts_title, R.string.contacts_status, R.string.contacts_desc, Icons.Rounded.Contacts, R.string.contacts_btn, Icons.Rounded.Check, onAllow)
}

/**
 * Buzzes are paused, by choice, so neutral like a missed buzz rather than red. Says until when,
 * with Change and Resume.
 */
@Composable
private fun PausedCard(pausedUntil: Long, onResume: () -> Unit, onChange: () -> Unit) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    ExpressiveStatusCard(
        title = stringResource(R.string.pause_card_title),
        subtitle = if (pausedUntil == PauseLength.UNTIL_RESUMED_MILLIS) {
            stringResource(R.string.pause_card_desc_resumed)
        } else {
            stringResource(R.string.pause_card_desc_until, clockTime(context, pausedUntil))
        },
        icon = Icons.Rounded.NotificationsPaused,
        statusText = stringResource(R.string.pause_status),
        accentColor = c.onSurfaceVariant,
        containerColor = c.surfaceContainerHigh,
        contentColor = c.onSurfaceVariant,
        bottomAction = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                TextButton(onClick = onChange, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.pause_change_btn))
                }
                Button(
                    onClick = onResume,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = c.onSurfaceVariant, contentColor = c.surface)
                ) {
                    ButtonLabel(Icons.Rounded.PlayArrow, stringResource(R.string.pause_resume_btn))
                }
            }
        }
    )
}

/** Shown on Home when the last battery reading is below 20% and the Fitbit Air isn't charging. */
@Composable
private fun LowBatteryCard(battery: BandBattery, checking: Boolean, onCheckBattery: () -> Unit) {
    val context = LocalContext.current
    StandardDiagnosticCard(
        title = stringResource(R.string.low_battery_title),
        subtitle = stringResource(R.string.low_battery_desc, battery.percent, clockTime(context, battery.atMillis)),
        icon = Icons.Rounded.BatteryAlert,
        statusText = stringResource(R.string.low_battery_status, battery.percent),
        isOk = false,
        bottomAction = {
            OutlinedButton(
                onClick = onCheckBattery,
                enabled = !checking,
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes()
            ) {
                ButtonLabel(Icons.Rounded.Refresh, stringResource(R.string.low_battery_recheck_btn))
            }
        }
    )
}

/**
 * Your Fitbit Air at a glance, at the end of the page toggle: ready (or grey after a missed buzz
 * or while paused) and its battery. A tap pops the full status card out beneath it, with a Test
 * buzz and Pause.
 */
@Composable
private fun BandChip(
    latest: ActivityEntry?,
    battery: BandBattery?,
    checkingBattery: Boolean,
    busy: Boolean,
    paused: Boolean,
    entitled: Boolean,
    onTestBuzz: () -> Unit,
    onOpenPauseSheet: () -> Unit,
    onResume: () -> Unit
) {
    val ok = !paused && (latest == null || latest.buzzed)
    val accent = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val name = stringResource(R.string.band_title)
    val status = stringResource(if (paused) R.string.pause_status else R.string.band_status_ready)
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        BandChipPill(accent, battery, checkingBattery, label = "$name, $status", onClick = { open = true })
        // The menu supplies the pop-out motion and dismissal; the card brings its own surface.
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            // The card sits inset by its shadow room, so pull the menu back to keep it under the chip.
            offset = DpOffset(0.dp, (-4).dp),
            shape = AirAlertsShapes.CardShape,
            containerColor = Color.Transparent,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            // Room on every side for the shadow, which the pop-out window would otherwise clip into a
            // hard edge (plain to see on a light background). The outline keeps the card's edge
            // clear in light mode, where the shadow alone is faint.
            Surface(
                shape = AirAlertsShapes.CardShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 3.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .widthIn(max = 340.dp)
            ) {
                // Closes once Pause sheet opens or resumed, so the card below the tabs shows the change.
                BandStatusCard(
                    latest, battery, checkingBattery, busy, paused, entitled, onTestBuzz,
                    onOpenPauseSheet = {
                        open = false
                        onOpenPauseSheet()
                    },
                    onResume = {
                        open = false
                        onResume()
                    }
                )
            }
        }
    }
}

/** The status card the chip opens: how the last buzz went, the battery, a Test buzz and Pause. */
@Composable
private fun BandStatusCard(
    latest: ActivityEntry?,
    battery: BandBattery?,
    checkingBattery: Boolean,
    busy: Boolean,
    paused: Boolean,
    entitled: Boolean,
    onTestBuzz: () -> Unit,
    onOpenPauseSheet: () -> Unit,
    onResume: () -> Unit
) {
    val context = LocalContext.current
    val title = stringResource(R.string.band_title)
    val status = stringResource(if (paused) R.string.pause_status else R.string.band_status_ready)
    val trailing: (@Composable () -> Unit)? =
        if (battery != null || checkingBattery) ({ BatteryBadge(battery, checkingBattery) }) else null
    val testButton: @Composable () -> Unit = {
        FilledTonalButton(
            onClick = onTestBuzz,
            enabled = entitled && !busy,
            modifier = Modifier.fillMaxWidth(),
            shapes = ButtonDefaults.shapes()
        ) {
            TestBuzzButtonContent(busy)
        }
    }
    // Under Test buzz, as the pop-out is too narrow for both side by side.
    val buttons: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            testButton()
            OutlinedButton(
                onClick = if (paused) onResume else onOpenPauseSheet,
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes()
            ) {
                if (paused) {
                    ButtonLabel(Icons.Rounded.PlayArrow, stringResource(R.string.pause_resume_btn))
                } else {
                    ButtonLabel(Icons.Rounded.Pause, stringResource(R.string.pause_btn))
                }
            }
        }
    }
    if (!paused && (latest == null || latest.buzzed)) {
        StandardDiagnosticCard(
            title = title,
            subtitle = if (latest == null) {
                stringResource(R.string.home_band_never_buzzed)
            } else {
                stringResource(R.string.band_last_buzz, clockTime(context, latest.atMillis))
            },
            icon = Icons.Rounded.Watch,
            statusText = status,
            isOk = true,
            trailing = trailing,
            bottomAction = buttons
        )
    } else {
        // A missed buzz is often Google Health busy with the band, and a pause is your choice, so
        // neutral rather than red.
        ExpressiveStatusCard(
            title = title,
            subtitle = when {
                latest == null -> stringResource(R.string.home_band_never_buzzed)
                latest.buzzed -> stringResource(R.string.band_last_buzz, clockTime(context, latest.atMillis))
                else -> stringResource(R.string.band_last_failed, clockTime(context, latest.atMillis), errorText(latest.error, latest.detail))
            },
            icon = Icons.Rounded.Watch,
            statusText = status,
            accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            trailing = trailing,
            bottomAction = buttons
        )
    }
}

@Composable
private fun BandChipPill(accent: Color, battery: BandBattery?, checkingBattery: Boolean, label: String, onClick: () -> Unit) {
    // The page toggle's unselected tone, so the chip sits with the tabs without looking like one.
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .height(40.dp)
            .semantics(mergeDescendants = true) { contentDescription = label }
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Watch, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            }
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            if (battery != null || checkingBattery) BatteryBadge(battery, checkingBattery, compact = true)
        }
    }
}

/**
 * The band's battery in the card header. Read when Home opens, so it's current; one older than
 * [STALE_BATTERY_MS] (the last check failed) is shown faded and read out with its time.
 */
@Composable
private fun BatteryBadge(battery: BandBattery?, checking: Boolean, compact: Boolean = false) {
    val context = LocalContext.current
    val stale = isBatteryStale(battery)
    val low = isBatteryLow(battery)
    val tint = if (low && !checking) MaterialTheme.colorScheme.error else LocalContentColor.current
    val description = when {
        checking -> stringResource(R.string.band_battery_checking)
        battery == null -> ""
        stale -> stringResource(
            if (battery.charging) R.string.band_battery_charging else R.string.band_battery,
            battery.percent,
            clockTime(context, battery.atMillis)
        )
        battery.charging -> stringResource(R.string.band_battery_now_charging, battery.percent)
        else -> stringResource(R.string.band_battery_now, battery.percent)
    }
    Row(
        modifier = Modifier
            .alpha(if (stale && !checking) 0.6f else 1f)
            .clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (checking) {
            LoadingIndicator(modifier = Modifier.size(if (compact) 18.dp else 24.dp), color = tint)
        } else if (battery != null) {
            Icon(batteryIcon(battery), contentDescription = null, tint = tint, modifier = Modifier.size(if (compact) 16.dp else 20.dp))
        }
        if (battery != null) {
            Text(
                text = stringResource(R.string.battery_percent, battery.percent),
                color = tint,
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun batteryIcon(battery: BandBattery): ImageVector = when {
    battery.charging -> Icons.Rounded.BatteryChargingFull
    battery.percent >= 95 -> Icons.Rounded.BatteryFull
    else -> listOf(
        Icons.Rounded.Battery0Bar,
        Icons.Rounded.Battery1Bar,
        Icons.Rounded.Battery2Bar,
        Icons.Rounded.Battery3Bar,
        Icons.Rounded.Battery4Bar,
        Icons.Rounded.Battery5Bar,
        Icons.Rounded.Battery6Bar
    )[(battery.percent * 7 / 100).coerceIn(0, 6)]
}

private const val STALE_BATTERY_MS = 10 * 60_000L
internal const val LOW_BATTERY_PERCENT = 20

internal fun isBatteryLow(battery: BandBattery?): Boolean =
    battery != null && !battery.charging && battery.percent < LOW_BATTERY_PERCENT

@Composable
private fun isBatteryStale(battery: BandBattery?): Boolean {
    if (battery == null) return false
    val inPreview = LocalInspectionMode.current
    val stale by produceState(
        initialValue = !inPreview && System.currentTimeMillis() - battery.atMillis > STALE_BATTERY_MS,
        battery
    ) {
        if (inPreview) {
            value = false
            return@produceState
        }
        val remaining = battery.atMillis + STALE_BATTERY_MS - System.currentTimeMillis()
        if (remaining <= 0L) {
            value = true
        } else {
            value = false
            delay(remaining)
            value = true
        }
    }
    return stale
}


// Previews

@Composable
private fun PreviewHome(state: HomeUiState, environment: Environment = Environment(), initialPage: Int = 0) {
    AirAlertsTheme {
        HomeContent(
            state = state,
            environment = environment,
            initialPage = initialPage
        )
    }
}

private val previewSettings = AlertSettings(
    calls = true,
    notifications = true,
    callFavourites = true,
    callUnknown = false,
    callerRules = listOf(ContactRule("1", "Mum"), ContactRule("2", "Work", buzz = false)),
    senderRules = listOf(ContactRule("3", "Sam")),
    appRules = listOf(AppRule("com.whatsapp", "WhatsApp"), AppRule("com.instagram.android", "Instagram", buzz = false)),
    textRules = listOf(
        TextRule("4", TextMatch(TextMatchField.ANY, text = "urgent, ASAP")),
        TextRule("5", TextMatch(text = "Promotion", packageName = "com.google.android.gm", appName = "Gmail"), buzz = false)
    )
)

@Preview(showBackground = true, heightDp = 1400)
@Composable
fun HomeScreenPreviewOn() {
    PreviewHome(
        HomeUiState(
            settings = previewSettings,
            latestActivity = ActivityEntry(atMillis = 1_763_900_000_000, kind = AlertKind.NOTIFICATION, appName = "WhatsApp", tookMillis = 2_800),
            battery = BandBattery(percent = 55, charging = false, atMillis = 1_763_900_000_000)
        )
    )
}

@Preview(showBackground = true, heightDp = 2000)
@Composable
fun HomeScreenPreviewNotifications() {
    PreviewHome(HomeUiState(settings = previewSettings), initialPage = 1)
}

@Preview(showBackground = true)
@Composable
fun HomeScreenPreviewFirstRun() {
    PreviewHome(HomeUiState(), Environment(nearbyAllowed = false))
}

@Preview(showBackground = true, heightDp = 1400)
@Composable
fun HomeScreenPreviewTrialEnded() {
    PreviewHome(
        HomeUiState(
            settings = previewSettings,
            licence = Licensing.Status(purchased = false, trialStartMillis = 0, now = 31L * 24 * 60 * 60 * 1000, priceText = "£2.99")
        )
    )
}

@Preview(showBackground = true, heightDp = 1400)
@Composable
fun HomeScreenPreviewPaused() {
    PreviewHome(
        HomeUiState(
            settings = previewSettings.copy(pausedUntil = 1_763_900_000_000),
            paused = true,
            battery = BandBattery(percent = 55, charging = false, atMillis = 1_763_900_000_000)
        )
    )
}

@Preview(showBackground = true)
@Composable
fun HomeScreenPreviewNeedsAccess() {
    PreviewHome(
        HomeUiState(settings = AlertSettings(calls = true, callFavourites = true)),
        Environment(notificationAccess = false, contactsAccess = false)
    )
}
