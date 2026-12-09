@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Dp
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mwilky.airalerts.ActivityEntry
import com.mwilky.airalerts.Licensing
import com.mwilky.airalerts.AlertKind
import com.mwilky.airalerts.AlertListener
import com.mwilky.airalerts.AlertSettings
import com.mwilky.airalerts.AppRule
import com.mwilky.airalerts.ContactRule
import com.mwilky.airalerts.Contacts
import com.mwilky.airalerts.DefaultRow
import com.mwilky.airalerts.PauseLength
import com.mwilky.airalerts.QuietWindow
import com.mwilky.airalerts.R
import com.mwilky.airalerts.TextMatch
import com.mwilky.airalerts.TextMatchField
import com.mwilky.airalerts.TextRule
import com.mwilky.airalerts.band.AirBand
import com.mwilky.airalerts.band.BandBattery

/** What the phone allows right now; read again whenever the screen resumes. */
data class Environment(
    val nearbyAllowed: Boolean = true,
    /** False once Android stops showing the Nearby devices prompt. */
    val canAskNearby: Boolean = true,
    val bluetoothOn: Boolean = true,
    val bandPaired: Boolean = true,
    val notificationAccess: Boolean = true,
    val contactsAccess: Boolean = true
) {
    val canBuzz get() = nearbyAllowed && bluetoothOn && bandPaired
}

/**
 * Reads [Environment] now and again whenever the screen resumes, Bluetooth changes, or
 * [refreshKey] changes. [askedNearby] tells it the Nearby devices prompt has been shown once.
 */
@Composable
internal fun rememberEnvironment(askedNearby: Boolean = false, refreshKey: Int = 0): Environment {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val band = remember { AirBand.get(context) }

    var refresh by remember { mutableIntStateOf(0) }
    val environment = remember(refresh, refreshKey, askedNearby) {
        val allowed = band.hasPermission()
        Environment(
            nearbyAllowed = allowed,
            canAskNearby = !askedNearby ||
                activity?.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT) == true,
            bluetoothOn = band.bluetoothOn(),
            bandPaired = !allowed || band.pairedBand() != null,
            notificationAccess = AlertListener.hasAccess(context),
            contactsAccess = Contacts.hasAccess(context)
        )
    }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                refresh++
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    return environment
}

/** One page: a top bar and a scrolling column that stays phone-width on the Fold's inner screen. */
@Composable
internal fun PageScaffold(title: String, content: @Composable ColumnScope.() -> Unit) {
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
        PageSheet(Modifier.padding(padding)) {
            ScrollingPage(topPadding = 16.dp, content = content)
        }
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
                .widthIn(max = 640.dp)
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
fun HomeScreen(viewModel: HomeViewModel = viewModel()) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var refresh by remember { mutableIntStateOf(0) }
    var askedNearby by rememberSaveable { mutableStateOf(false) }
    val environment = rememberEnvironment(askedNearby, refresh)

    val openAppSettings = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        )
    }
    val nearbyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askedNearby = true
        refresh++
    }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh++
    }
    val contactsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Android stops asking after the second refusal; settings is the only way then.
        if (!granted && activity?.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) == false) {
            openAppSettings()
        }
        refresh++
    }
    val askContacts = {
        if (!environment.contactsAccess) contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
    }

    // The system picker needs no Contacts permission. Which list it's for survives the trip.
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        val target = pickingFor
        pickingFor = null
        val name = uri?.let { Contacts.pickedName(context, it) } ?: return@rememberLauncherForActivityResult
        val rule = ContactRule(id = UUID.randomUUID().toString(), name = name)
        if (target == PICK_CALLER) viewModel.saveCallerRule(rule) else viewModel.saveSenderRule(rule)
    }
    var pickingApp by rememberSaveable { mutableStateOf(false) }
    // The rule or default row whose conditions sheet is open, as "kind:id" so it survives rotation.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    // Google Health has the band otherwise, so read the battery each time Home opens.
    LifecycleResumeEffect(environment.canBuzz) {
        if (environment.canBuzz) viewModel.checkBattery()
        onPauseOrDispose { }
    }

    HomeContent(
        state = state,
        environment = environment,
        actions = HomeActions(
            onToggleCalls = viewModel::setCalls,
            onToggleCallFavourites = { on ->
                viewModel.setCallFavourites(on)
                if (on) askContacts()
            },
            onToggleCallContacts = viewModel::setCallContacts,
            onToggleCallUnknown = viewModel::setCallUnknown,
            onSaveCallerRule = viewModel::saveCallerRule,
            onDeleteCallerRule = viewModel::deleteCallerRule,
            onAddCaller = {
                pickingFor = PICK_CALLER
                pickContact.launch(null)
            },
            onToggleNotifications = viewModel::setNotifications,
            onToggleNotifFavourites = { on ->
                viewModel.setNotifFavourites(on)
                if (on) askContacts()
            },
            onToggleNotifOthers = viewModel::setNotifOthers,
            onSaveSenderRule = viewModel::saveSenderRule,
            onDeleteSenderRule = viewModel::deleteSenderRule,
            onAddSender = {
                pickingFor = PICK_SENDER
                pickContact.launch(null)
            },
            onSaveAppRule = viewModel::saveAppRule,
            onDeleteAppRule = viewModel::deleteAppRule,
            onAddApp = { pickingApp = true },
            onEditRow = { editing = "row:${it.name}" },
            onEditCaller = { editing = "caller:${it.id}" },
            onEditSender = { editing = "sender:${it.id}" },
            onEditApp = { editing = "app:${it.packageName}" },
            onSaveTextRule = viewModel::saveTextRule,
            onDeleteTextRule = { viewModel.deleteTextRule(it.id) },
            // Saved once it has a word; until then the sheet keeps it.
            onAddText = { editing = "text:${UUID.randomUUID()}" },
            onEditText = { editing = "text:${it.id}" }
        ),
        problems = ProblemActions(
            onAllowNearby = { nearbyLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
            onOpenAppSettings = openAppSettings,
            onTurnOnBluetooth = { enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) },
            onOpenGoogleHealth = { context.startActivity(googleHealthIntent(context)) },
            onAllowNotificationAccess = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            onAllowContacts = askContacts
        ),
        onTestBuzz = viewModel::testBuzz,
        onBuy = { activity?.let(viewModel::buy) },
        onPause = viewModel::pause,
        onResume = viewModel::resume
    )

    editing?.let { target ->
        val settings = state.settings
        val (kind, id) = target.split(":", limit = 2)
        val defaultWindow = QuietWindow(settings.quietStart, settings.quietEnd)
        val close = { editing = null }
        when (kind) {
            "row" -> DefaultRow.entries.firstOrNull { it.name == id }?.let { row ->
                RuleConditionsSheet(
                    title = stringResource(row.titleRes),
                    conditions = settings.conditionsOf(row),
                    defaultWindow = defaultWindow,
                    onChange = { viewModel.setRowConditions(row, it) },
                    onDismiss = close,
                    showCooldown = row == DefaultRow.NOTIF_FAVOURITES || row == DefaultRow.NOTIF_OTHERS
                )
            }
            "caller" -> settings.callerRules.firstOrNull { it.id == id }?.let { rule ->
                RuleConditionsSheet(rule.name, rule.conditions, defaultWindow, { viewModel.saveCallerRule(rule.copy(conditions = it)) }, close)
            }
            "sender" -> settings.senderRules.firstOrNull { it.id == id }?.let { rule ->
                RuleConditionsSheet(rule.name, rule.conditions, defaultWindow, { viewModel.saveSenderRule(rule.copy(conditions = it)) }, close, showCooldown = true)
            }
            "app" -> settings.appRules.firstOrNull { it.packageName == id }?.let { rule ->
                RuleConditionsSheet(rule.appName, rule.conditions, defaultWindow, { viewModel.saveAppRule(rule.copy(conditions = it)) }, close, showCooldown = true)
            }
            "text" -> TextRuleSheet(
                rule = settings.textRules.firstOrNull { it.id == id } ?: TextRule(id),
                defaultWindow = defaultWindow,
                onSave = viewModel::saveTextRule,
                onDelete = viewModel::deleteTextRule,
                onDismiss = close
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
                viewModel.saveAppRule(AppRule(packageName, appName))
            }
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

private const val PICK_CALLER = "caller"
private const val PICK_SENDER = "sender"

/** Google Health if it's installed, else Bluetooth settings. */
internal fun googleHealthIntent(context: Context): Intent =
    GOOGLE_HEALTH_PACKAGES.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }
        ?: Intent(Settings.ACTION_BLUETOOTH_SETTINGS)

private val GOOGLE_HEALTH_PACKAGES = listOf("com.google.android.apps.fitness", "com.fitbit.FitbitMobile")

/** The fixes the problem cards offer. */
data class ProblemActions(
    val onAllowNearby: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onTurnOnBluetooth: () -> Unit = {},
    val onOpenGoogleHealth: () -> Unit = {},
    val onAllowNotificationAccess: () -> Unit = {},
    val onAllowContacts: () -> Unit = {}
)

@Composable
fun HomeContent(
    state: HomeUiState,
    environment: Environment,
    actions: HomeActions,
    problems: ProblemActions,
    onTestBuzz: () -> Unit = {},
    onBuy: () -> Unit = {},
    onPause: (PauseLength) -> Unit = {},
    onResume: () -> Unit = {},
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
                    { BandChip(state.activity.firstOrNull(), state.battery, state.checkingBattery, state.busy, state.paused, state.licence?.entitled != false, onTestBuzz, onPause, onResume) }
                } else null
            )
            // The cards and pages sit on a sheet below the header with the tabs strip.
            PageSheet {
                Spacer(Modifier.height(16.dp))
                // A problem stopping buzzes covers both pages, so it sits above them.
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ProblemCard(environment, state.settings, problems)
                    if (state.paused) PausedCard(state.settings.pausedUntil, onResume)
                    state.licence?.takeIf { !it.purchased }?.let { LicenseCard(it, onBuy) }
                    // Empty, so the gap above the pages only appears under a card.
                    Spacer(Modifier)
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.Top
                ) { page ->
                    ScrollingPage(topPadding = 0.dp) {
                        when (page) {
                            0 -> {
                                if (state.settings.calls && state.settings.callFavourites && !environment.contactsAccess) {
                                    ContactsCard(problems.onAllowContacts)
                                }
                                HomeCallsPage(state.settings, actions)
                            }
                            else -> {
                                if (state.settings.notifications && state.settings.notifFavourites && !environment.contactsAccess) {
                                    ContactsCard(problems.onAllowContacts)
                                }
                                HomeNotifsPage(state.settings, actions)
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
        !environment.bandPaired ->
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
 * with a Resume.
 */
@Composable
private fun PausedCard(pausedUntil: Long, onResume: () -> Unit) {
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
        containerColor = c.surfaceVariant,
        contentColor = c.onSurfaceVariant,
        bottomAction = {
            Button(
                onClick = onResume,
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = c.onSurfaceVariant, contentColor = c.surfaceVariant)
            ) {
                ButtonLabel(Icons.Rounded.PlayArrow, stringResource(R.string.pause_resume_btn))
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
    onPause: (PauseLength) -> Unit,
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
                // Closes once paused or resumed, so the card below the tabs shows the change.
                BandStatusCard(
                    latest, battery, checkingBattery, busy, paused, entitled, onTestBuzz,
                    onPause = {
                        open = false
                        onPause(it)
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
    onPause: (PauseLength) -> Unit,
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
            if (busy) {
                LoadingIndicator(modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.band_test_running))
            } else {
                ButtonLabel(Icons.Rounded.Vibration, stringResource(R.string.band_test_btn))
            }
        }
    }
    // Under Test buzz, as the pop-out is too narrow for both side by side.
    val buttons: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            testButton()
            PauseButton(paused, onPause, onResume)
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
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            trailing = trailing,
            bottomAction = buttons
        )
    }
}

/** Pause, with a menu of how long; Resume while paused. */
@Composable
private fun PauseButton(paused: Boolean, onPause: (PauseLength) -> Unit, onResume: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { if (paused) onResume() else choosing = true },
            modifier = Modifier.fillMaxWidth(),
            shapes = ButtonDefaults.shapes()
        ) {
            if (paused) {
                ButtonLabel(Icons.Rounded.PlayArrow, stringResource(R.string.pause_resume_btn))
            } else {
                ButtonLabel(Icons.Rounded.Pause, stringResource(R.string.pause_btn))
            }
        }
        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
            listOf(
                PauseLength.ONE_HOUR to R.string.pause_one_hour,
                PauseLength.THREE_HOURS to R.string.pause_three_hours,
                PauseLength.UNTIL_RESUMED to R.string.pause_until_resumed
            ).forEach { (length, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        choosing = false
                        onPause(length)
                    }
                )
            }
        }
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
    val stale = battery != null && System.currentTimeMillis() - battery.atMillis > STALE_BATTERY_MS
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
            LoadingIndicator(modifier = Modifier.size(if (compact) 18.dp else 24.dp), color = LocalContentColor.current)
        } else if (battery != null) {
            Icon(batteryIcon(battery), contentDescription = null, modifier = Modifier.size(if (compact) 16.dp else 20.dp))
        }
        if (battery != null) {
            Text(
                text = stringResource(R.string.battery_percent, battery.percent),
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


// Previews

@Composable
private fun PreviewHome(state: HomeUiState, environment: Environment = Environment(), initialPage: Int = 0) {
    AirAlertsTheme {
        HomeContent(
            state = state,
            environment = environment,
            actions = HomeActions(),
            problems = ProblemActions(),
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
            activity = listOf(ActivityEntry(atMillis = 1_763_900_000_000, kind = AlertKind.NOTIFICATION, appName = "WhatsApp", tookMillis = 2_800)),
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
