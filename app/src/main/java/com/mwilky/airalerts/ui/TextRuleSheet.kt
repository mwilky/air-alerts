@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.mwilky.airalerts.QuietWindow
import com.mwilky.airalerts.R
import com.mwilky.airalerts.RecentApp
import com.mwilky.airalerts.RuleJson
import com.mwilky.airalerts.TextMatch
import com.mwilky.airalerts.TextMatchField
import com.mwilky.airalerts.TextMatchType
import com.mwilky.airalerts.TextRule
import org.json.JSONObject

/**
 * A text rule's words, where to look and which app, above the usual conditions. Saved as it
 * changes once it has a word. Closing an existing rule with blank text reverts to its last saved
 * words (delete stays on long-press); closing a newly created draft with blank text discards it.
 */
@Composable
fun TextRuleSheet(
    rule: TextRule,
    defaultWindow: QuietWindow,
    onSave: (TextRule) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
    recentApps: List<RecentApp> = emptyList()
) {
    val isNew = rememberSaveable(rule.id) { rule.match.terms.isEmpty() }
    var savedOnce by rememberSaveable(rule.id) { mutableStateOf(false) }
    // The edit in progress, kept through rotation and process death while it has no words to save.
    var draft by rememberSaveable(rule.id, stateSaver = TextRuleSaver) { mutableStateOf(rule) }
    fun update(changed: TextRule) {
        draft = changed
        if (changed.match.terms.isNotEmpty()) {
            savedOnce = true
            onSave(changed)
        }
    }
    RuleConditionsSheet(
        title = if (draft.match.terms.isEmpty()) stringResource(R.string.text_rule_new_title) else textRuleTitle(draft.match),
        conditions = draft.conditions,
        defaultWindow = defaultWindow,
        onUpdate = { change -> update(draft.copy(conditions = change(draft.conditions))) },
        onDismiss = {
            if (isNew && savedOnce && draft.match.terms.isEmpty()) onDelete(draft.id)
            onDismiss()
        },
        showCooldown = true,
        header = { TextMatchControls(draft.match, recentApps) { update(draft.copy(match = it)) } }
    )
}

/** Where to look, how to compare, the words and which app: the match half of a text rule. */
@Composable
private fun TextMatchControls(
    match: TextMatch,
    recentApps: List<RecentApp>,
    onMatchChange: (TextMatch) -> Unit
) {
    var pickingApp by rememberSaveable { mutableStateOf(false) }
    ChoiceGroup(
        title = stringResource(R.string.text_rule_field_title),
        description = stringResource(
            when (match.field) {
                TextMatchField.TITLE -> R.string.text_rule_field_title_desc
                TextMatchField.MESSAGE -> R.string.text_rule_field_message_desc
                TextMatchField.ANY -> R.string.text_rule_field_any_desc
            }
        ),
        options = listOf(
            TextMatchField.TITLE to stringResource(R.string.text_rule_field_title_option),
            TextMatchField.MESSAGE to stringResource(R.string.text_rule_field_message_option),
            TextMatchField.ANY to stringResource(R.string.text_rule_field_any_option)
        ),
        selected = match.field,
        onSelect = { onMatchChange(match.copy(field = it)) }
    )
    ChoiceGroup(
        title = stringResource(R.string.text_rule_type_title),
        description = stringResource(
            when (match.type) {
                TextMatchType.CONTAINS -> R.string.text_rule_type_contains_desc
                TextMatchType.EQUALS -> R.string.text_rule_type_equals_desc
            }
        ),
        options = listOf(
            TextMatchType.CONTAINS to stringResource(R.string.text_rule_type_contains),
            TextMatchType.EQUALS to stringResource(R.string.text_rule_type_equals)
        ),
        selected = match.type,
        onSelect = { onMatchChange(match.copy(type = it)) }
    )
    OutlinedTextField(
        value = match.text,
        onValueChange = { onMatchChange(match.copy(text = it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.text_rule_text_label)) },
        leadingIcon = { Icon(Icons.Rounded.TextFields, contentDescription = null) },
        supportingText = { Text(stringResource(R.string.text_rule_text_supporting)) },
        singleLine = true,
        shape = MaterialTheme.shapes.large,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done
        )
    )
    ListItem(
        onClick = { pickingApp = true },
        shapes = ListItemDefaults.shapes(),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        leadingContent = { Icon(Icons.Rounded.Apps, contentDescription = null) },
        supportingContent = { AnimatedText(match.appName ?: stringResource(R.string.text_rule_any_app)) },
        trailingContent = {
            if (match.packageName != null) {
                IconButton(onClick = { onMatchChange(match.copy(packageName = null, appName = null)) }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.text_rule_any_app_cd))
                }
            }
        }
    ) {
        Text(stringResource(R.string.text_rule_app_title))
    }

    if (pickingApp) {
        val ownPackage = LocalContext.current.packageName
        AppPickerDialog(
            // Air Alerts never buzzes for its own notifications.
            alreadyAdded = setOf(ownPackage),
            onDismiss = { pickingApp = false },
            onAppSelected = { pkg, name ->
                pickingApp = false
                onMatchChange(match.copy(packageName = pkg, appName = name))
            },
            recentApps = recentApps
        )
    }
}

/** A text rule's name in the list: what it looks for, and the app when it's limited to one. */
@Composable
internal fun textRuleTitle(match: TextMatch): String {
    val condition = stringResource(
        when (match.field) {
            TextMatchField.TITLE -> if (match.type == TextMatchType.CONTAINS) R.string.text_rule_summary_title_contains else R.string.text_rule_summary_title_equals
            TextMatchField.MESSAGE -> if (match.type == TextMatchType.CONTAINS) R.string.text_rule_summary_message_contains else R.string.text_rule_summary_message_equals
            TextMatchField.ANY -> if (match.type == TextMatchType.CONTAINS) R.string.text_rule_summary_any_contains else R.string.text_rule_summary_any_equals
        },
        match.terms.joinToString(", ")
    )
    return match.appName?.let { stringResource(R.string.text_rule_summary_in_app, condition, it) } ?: condition
}

private val TextRuleSaver = Saver<TextRule, String>(
    save = { RuleJson.encodeText(it).toString() },
    restore = { runCatching { RuleJson.decodeText(JSONObject(it)) }.getOrNull() }
)
