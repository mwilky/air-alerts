@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PhoneCallback
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mwilky.airalerts.AlertSettings
import com.mwilky.airalerts.AppRule
import com.mwilky.airalerts.ContactRule
import com.mwilky.airalerts.DefaultRow
import com.mwilky.airalerts.R
import com.mwilky.airalerts.TextRule

/** Everything the Home pages can ask for, so the page composables take state and one callback. */
sealed interface HomeAction {
    data class ToggleCalls(val on: Boolean) : HomeAction
    data class ToggleCallFavourites(val on: Boolean) : HomeAction
    data class ToggleCallContacts(val on: Boolean) : HomeAction
    data class ToggleCallUnknown(val on: Boolean) : HomeAction
    data class SaveCallerRule(val rule: ContactRule) : HomeAction
    data class DeleteCallerRule(val rule: ContactRule) : HomeAction
    data object AddCaller : HomeAction
    data class ToggleNotifications(val on: Boolean) : HomeAction
    data class ToggleNotifFavourites(val on: Boolean) : HomeAction
    data class ToggleNotifOthers(val on: Boolean) : HomeAction
    data class SaveSenderRule(val rule: ContactRule) : HomeAction
    data class DeleteSenderRule(val rule: ContactRule) : HomeAction
    data object AddSender : HomeAction
    data class SaveAppRule(val rule: AppRule) : HomeAction
    data class DeleteAppRule(val rule: AppRule) : HomeAction
    data object AddApp : HomeAction
    data class EditRow(val row: DefaultRow) : HomeAction
    data class EditCaller(val rule: ContactRule) : HomeAction
    data class EditSender(val rule: ContactRule) : HomeAction
    data class EditApp(val rule: AppRule) : HomeAction
    data class SaveTextRule(val rule: TextRule) : HomeAction
    data class DeleteTextRule(val rule: TextRule) : HomeAction
    data class MoveTextRule(val id: String, val delta: Int) : HomeAction
    data object AddText : HomeAction
    data class EditText(val rule: TextRule) : HomeAction
}

/** The Calls page: its switch, the default rows for favourites, contacts and unknown numbers, then caller rules. */
@Composable
fun ColumnScope.HomeCallsPage(settings: AlertSettings, onAction: (HomeAction) -> Unit) {
    SectionHero(
        title = stringResource(R.string.calls_hero_title),
        statusText = heroStatus(settings.calls, settings.callerRules.size),
        icon = Icons.Rounded.Call,
        checked = settings.calls,
        onCheckedChange = { onAction(HomeAction.ToggleCalls(it)) }
    )
    SectionBody(enabled = settings.calls, offHint = stringResource(R.string.calls_off_hint)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SwitchRow(
                    index = 0,
                    count = 3,
                    title = stringResource(R.string.calls_fav_title),
                    description = stringResource(R.string.calls_fav_desc),
                    checked = settings.callFavourites,
                    onCheckedChange = { onAction(HomeAction.ToggleCallFavourites(it)) },
                    conditions = settings.conditionsOf(DefaultRow.CALL_FAVOURITES),
                    onClick = { onAction(HomeAction.EditRow(DefaultRow.CALL_FAVOURITES)) }
                )
                SwitchRow(
                    index = 1,
                    count = 3,
                    title = stringResource(R.string.calls_contacts_title),
                    description = stringResource(R.string.calls_contacts_desc),
                    checked = settings.callContacts,
                    onCheckedChange = { onAction(HomeAction.ToggleCallContacts(it)) },
                    conditions = settings.conditionsOf(DefaultRow.CALL_CONTACTS),
                    onClick = { onAction(HomeAction.EditRow(DefaultRow.CALL_CONTACTS)) }
                )
                SwitchRow(
                    index = 2,
                    count = 3,
                    title = stringResource(R.string.calls_unknown_title),
                    description = stringResource(R.string.calls_unknown_desc),
                    checked = settings.callUnknown,
                    onCheckedChange = { onAction(HomeAction.ToggleCallUnknown(it)) },
                    conditions = settings.conditionsOf(DefaultRow.CALL_UNKNOWN),
                    onClick = { onAction(HomeAction.EditRow(DefaultRow.CALL_UNKNOWN)) }
                )
            }
            ContactRuleGroup(
                header = stringResource(R.string.calls_rules_header, settings.callerRules.size),
                emptyHint = stringResource(R.string.calls_no_rules),
                emptyIcon = Icons.AutoMirrored.Rounded.PhoneCallback,
                rules = settings.callerRules,
                addText = stringResource(R.string.calls_add_btn),
                onSave = { onAction(HomeAction.SaveCallerRule(it)) },
                onDelete = { onAction(HomeAction.DeleteCallerRule(it)) },
                onEdit = { onAction(HomeAction.EditCaller(it)) },
                onAdd = { onAction(HomeAction.AddCaller) }
            )
        }
    }
}

/** The Notifications page: its switch, favourites and the catch-all row, then contact, app and text rules. */
@Composable
fun ColumnScope.HomeNotifsPage(settings: AlertSettings, onAction: (HomeAction) -> Unit) {
    SectionHero(
        title = stringResource(R.string.notifs_hero_title),
        statusText = heroStatus(settings.notifications, settings.senderRules.size + settings.appRules.size + settings.textRules.size),
        icon = Icons.Rounded.Notifications,
        checked = settings.notifications,
        onCheckedChange = { onAction(HomeAction.ToggleNotifications(it)) }
    )
    SectionBody(enabled = settings.notifications, offHint = stringResource(R.string.notifs_off_hint)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SwitchRow(
                    index = 0,
                    count = 2,
                    title = stringResource(R.string.notifs_fav_title),
                    description = stringResource(R.string.notifs_fav_desc),
                    checked = settings.notifFavourites,
                    onCheckedChange = { onAction(HomeAction.ToggleNotifFavourites(it)) },
                    conditions = settings.conditionsOf(DefaultRow.NOTIF_FAVOURITES),
                    onClick = { onAction(HomeAction.EditRow(DefaultRow.NOTIF_FAVOURITES)) }
                )
                SwitchRow(
                    index = 1,
                    count = 2,
                    title = stringResource(R.string.notifs_others_title),
                    description = stringResource(R.string.notifs_others_desc),
                    checked = settings.notifOthers,
                    onCheckedChange = { onAction(HomeAction.ToggleNotifOthers(it)) },
                    conditions = settings.conditionsOf(DefaultRow.NOTIF_OTHERS),
                    onClick = { onAction(HomeAction.EditRow(DefaultRow.NOTIF_OTHERS)) }
                )
            }
            ContactRuleGroup(
                header = stringResource(R.string.notifs_contact_rules_header, settings.senderRules.size),
                emptyHint = stringResource(R.string.notifs_no_contact_rules),
                emptyIcon = Icons.AutoMirrored.Rounded.Message,
                rules = settings.senderRules,
                addText = stringResource(R.string.notifs_add_contact_btn),
                onSave = { onAction(HomeAction.SaveSenderRule(it)) },
                onDelete = { onAction(HomeAction.DeleteSenderRule(it)) },
                onEdit = { onAction(HomeAction.EditSender(it)) },
                onAdd = { onAction(HomeAction.AddSender) }
            )
            RuleGroupHeader(stringResource(R.string.notifs_app_rules_header, settings.appRules.size))
            AnimatedRuleList(
                rules = settings.appRules,
                keyOf = { it.packageName },
                emptyHint = { EmptyRuleHint(stringResource(R.string.notifs_no_app_rules), Icons.Rounded.Apps) }
            ) { index, count, rule ->
                RuleListItem(
                    index = index,
                    count = count,
                    title = rule.appName,
                    buzz = rule.buzz,
                    onBuzzChange = { onAction(HomeAction.SaveAppRule(rule.copy(buzz = it))) },
                    onDelete = { onAction(HomeAction.DeleteAppRule(rule)) },
                    leading = { AppBadge(rule.packageName) },
                    conditions = rule.conditions,
                    onEdit = { onAction(HomeAction.EditApp(rule)) }
                )
            }
            AddRuleButton(stringResource(R.string.notifs_add_app_btn), Icons.Rounded.Add) { onAction(HomeAction.AddApp) }
            // Saved order is match order (the first matching rule wins), so users can reorder them.
            var reorderingTextRules by rememberSaveable { mutableStateOf(false) }
            val isReordering = reorderingTextRules && settings.textRules.size > 1
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.notifs_text_rules_header, settings.textRules.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp)
                    )
                    if (settings.textRules.size > 1) {
                        TextButton(
                            onClick = { reorderingTextRules = !reorderingTextRules },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                stringResource(
                                    if (isReordering) R.string.text_rules_reorder_done else R.string.text_rules_reorder
                                )
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    visible = isReordering,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec())
                ) {
                    Text(
                        text = stringResource(R.string.text_rules_reorder_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                    )
                }
            }
            AnimatedRuleList(
                rules = settings.textRules,
                keyOf = { it.id },
                emptyHint = { EmptyRuleHint(stringResource(R.string.notifs_no_text_rules), Icons.Rounded.TextFields) }
            ) { index, count, rule ->
                RuleListItem(
                    index = index,
                    count = count,
                    title = textRuleTitle(rule.match),
                    buzz = rule.buzz,
                    onBuzzChange = { onAction(HomeAction.SaveTextRule(rule.copy(buzz = it))) },
                    onDelete = { onAction(HomeAction.DeleteTextRule(rule)) },
                    leading = {
                        rule.match.packageName?.let { AppBadge(it) } ?: ContactBadge(Icons.Rounded.TextFields)
                    },
                    conditions = rule.conditions,
                    onEdit = { onAction(HomeAction.EditText(rule)) },
                    onMoveUp = if (index > 0) ({ onAction(HomeAction.MoveTextRule(rule.id, -1)) }) else null,
                    onMoveDown = if (index < count - 1) ({ onAction(HomeAction.MoveTextRule(rule.id, 1)) }) else null,
                    reordering = isReordering
                )
            }
            AddRuleButton(stringResource(R.string.notifs_add_text_rule_btn), Icons.Rounded.Add) { onAction(HomeAction.AddText) }
        }
    }
}

@Composable
private fun ContactRuleGroup(
    header: String,
    emptyHint: String,
    emptyIcon: ImageVector,
    rules: List<ContactRule>,
    addText: String,
    onSave: (ContactRule) -> Unit,
    onDelete: (ContactRule) -> Unit,
    onEdit: (ContactRule) -> Unit,
    onAdd: () -> Unit
) {
    RuleGroupHeader(header)
    AnimatedRuleList(
        rules = rules,
        keyOf = { it.id },
        emptyHint = { EmptyRuleHint(emptyHint, emptyIcon) }
    ) { index, count, rule ->
        RuleListItem(
            index = index,
            count = count,
            title = rule.name,
            buzz = rule.buzz,
            onBuzzChange = { onSave(rule.copy(buzz = it)) },
            onDelete = { onDelete(rule) },
            leading = { ContactBadge() },
            conditions = rule.conditions,
            onEdit = { onEdit(rule) }
        )
    }
    AddRuleButton(addText, Icons.Rounded.PersonAdd, onAdd)
}

@Composable
private fun heroStatus(on: Boolean, ruleCount: Int): String {
    if (!on) return stringResource(R.string.hero_status_off)
    val rules = if (ruleCount == 0) {
        stringResource(R.string.rule_count_none)
    } else {
        pluralStringResource(R.plurals.rule_count, ruleCount, ruleCount)
    }
    return stringResource(R.string.hero_status_on, rules)
}

/**
 * A connected toggle group, one button per page, that mirrors the pager position.
 * Only the selected tab carries its label; the others shrink to their icon. [trailing] sits at
 * the far end of the row.
 */
@Composable
internal fun HomePageToggle(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    val tabs = listOf(
        Icons.Rounded.Call to R.string.home_tab_calls,
        Icons.Rounded.Notifications to R.string.home_tab_notifications
    )
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()

    Row(
        modifier = Modifier
            .widthIn(max = MaxPageWidth)
            .fillMaxWidth()
            // The gap below the strip lives here, not on the pages, so it stays put while they scroll.
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The tabs get their own row holding all the free width, so the selected label only
        // shortens when it really runs out of room, rather than splitting the space with a spacer.
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, (icon, labelRes) ->
                val selected = selectedIndex == index
                val label = stringResource(labelRes)
                ToggleButton(
                    checked = selected,
                    onCheckedChange = { onSelect(index) },
                    // Circular while it's only an icon, rounded rectangle once it carries a label.
                    shapes = ToggleButtonShapes(
                        shape = CircleShape,
                        pressedShape = MaterialTheme.shapes.medium,
                        checkedShape = MaterialTheme.shapes.large
                    ),
                    // Surface tones rather than primary: the selected tab is a step darker than the
                    // unselected ones instead of a colour change.
                    colors = ToggleButtonDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        checkedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        checkedContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    // 24dp icon plus 12dp either side makes an exact circle at this height.
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .then(if (selected) Modifier.weight(1f, fill = false) else Modifier)
                        .height(TabHeight)
                        .semantics { role = Role.RadioButton }
                ) {
                    Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
                    AnimatedVisibility(
                        visible = selected,
                        enter = fadeIn(effects) + expandHorizontally(spatial),
                        exit = fadeOut(effects) + shrinkHorizontally(spatial)
                    ) {
                        Row {
                            Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        // At the far end, apart from the page buttons.
        trailing?.invoke()
    }
}

private val TabHeight = 48.dp
