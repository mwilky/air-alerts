@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mwilky.airalerts.ActivityEntry
import com.mwilky.airalerts.AlertKind
import com.mwilky.airalerts.AlertSettings
import com.mwilky.airalerts.R
import com.mwilky.airalerts.band.BuzzError
import com.mwilky.airalerts.band.BuzzRun
import com.mwilky.airalerts.band.BuzzStep
import com.mwilky.airalerts.band.StepState
import java.util.Date
import java.util.Locale

/** The second page: Test buzz, the steps of the last buzz, and recent activity. */
@Composable
fun BuzzesScreen(viewModel: HomeViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BuzzesContent(
        state = state,
        environment = rememberEnvironment(),
        onTestBuzz = viewModel::testBuzz
    )
}

@Composable
fun BuzzesContent(state: HomeUiState, environment: Environment, onTestBuzz: () -> Unit) {
    PageScaffold(title = stringResource(R.string.nav_activity)) {
        TestBuzzCard(
            busy = state.busy,
            ready = environment.canBuzz && state.licence?.entitled != false,
            lastRun = state.lastRun,
            onTestBuzz = onTestBuzz
        )

        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RuleGroupHeader(stringResource(R.string.steps_header))
            StepList(state.lastRun)
        }

        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RuleGroupHeader(stringResource(R.string.activity_header))
            ActivityList(state.activity)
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
            if (busy) {
                LoadingIndicator(modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.band_test_running))
            } else {
                ButtonLabel(Icons.Rounded.Vibration, stringResource(R.string.band_test_btn))
            }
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
private fun ActivityList(entries: List<ActivityEntry>) {
    val context = LocalContext.current
    if (entries.isEmpty()) {
        EmptyRuleHint(stringResource(R.string.activity_empty), Icons.Rounded.History)
        return
    }
    // Its own scrolling box, so 30 buzzes don't make the whole page a long scroll. Capped rather than
    // filling the screen, as the card and steps above leave too little room on a phone; a part-cut row
    // at the bottom shows there's more. Clipped to a single item's shape so rows scroll under its corners.
    // Once it overflows it gets a slim scroll thumb, so it reads as a box that scrolls.
    val listState = rememberLazyListState()
    val scrollable = listState.canScrollForward || listState.canScrollBackward
    val shape = ListItemDefaults.segmentedShapes(index = 0, count = 1).shape
    val thumb = MaterialTheme.colorScheme.onSurfaceVariant
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = ActivityListMaxHeight)
            .nestedScroll(KeepFlingInside)
            .clip(shape)
            .drawWithContent {
                drawContent()
                if (scrollable) drawScrollThumb(listState, thumb)
            },
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        itemsIndexed(entries, key = { index, entry -> "$index-${entry.atMillis}" }) { index, entry ->
            val tint = if (entry.buzzed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = index, count = entries.size),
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

/** About four and a half activity rows. */
private val ActivityListMaxHeight = 340.dp

/**
 * Keeps a fling's leftover momentum in the list once it reaches an end, so a fast flick doesn't
 * carry on into the page. A drag's leftover still passes up, so the page can be dragged from the list.
 */
private object KeepFlingInside : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.SideEffect) available else Offset.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}

/**
 * A slim scroll thumb down the list's right edge. Rows are near enough the same height that the
 * average visible row stands in for the rest when sizing and placing it.
 */
private fun DrawScope.drawScrollThumb(state: LazyListState, color: Color) {
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty() || info.totalItemsCount == 0) return
    val row = visible.sumOf { it.size }.toFloat() / visible.size + info.mainAxisItemSpacing
    val content = row * info.totalItemsCount - info.mainAxisItemSpacing
    val viewport = size.height
    if (content <= viewport) return
    val scrolled = state.firstVisibleItemIndex * row + state.firstVisibleItemScrollOffset
    val width = 4.dp.toPx()
    val inset = 6.dp.toPx()
    val track = viewport - inset * 2
    val height = (track * viewport / content).coerceAtLeast(32.dp.toPx())
    val top = inset + (track - height) * (scrolled / (content - viewport)).coerceIn(0f, 1f)
    drawRoundRect(
        color = color.copy(alpha = 0.5f),
        topLeft = Offset(size.width - inset - width, top),
        size = Size(width, height),
        cornerRadius = CornerRadius(width / 2)
    )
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

@Preview(showBackground = true, heightDp = 1400)
@Composable
fun BuzzesScreenPreviewBuzzing() {
    AirAlertsTheme {
        BuzzesContent(
            state = HomeUiState(settings = AlertSettings(calls = true, notifications = true), busy = true, lastRun = PreviewRun, activity = PreviewActivity),
            environment = Environment(),
            onTestBuzz = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
fun BuzzesScreenPreviewEmpty() {
    AirAlertsTheme {
        BuzzesContent(state = HomeUiState(), environment = Environment(), onTestBuzz = {})
    }
}

@Preview(showBackground = true)
@Composable
fun BuzzesScreenPreviewBlocked() {
    AirAlertsTheme {
        BuzzesContent(state = HomeUiState(), environment = Environment(bluetoothOn = false), onTestBuzz = {})
    }
}
