@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts.ui

import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.mwilky.airalerts.R
import com.mwilky.airalerts.RecentApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class InstalledApp(val packageName: String, val appName: String, val icon: Drawable?)

/**
 * Searchable app picker for app rules and text rules. Pins [recentApps] (recently notified apps,
 * including non-launchable ones) at the top, and offers a toggle to include visible system apps
 * without a launcher icon.
 */
@Composable
fun AppPickerDialog(
    alreadyAdded: Set<String>,
    onDismiss: () -> Unit,
    onAppSelected: (packageName: String, appName: String) -> Unit,
    recentApps: List<RecentApp> = emptyList()
) {
    val pm = LocalContext.current.packageManager
    var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showSystemApps by rememberSaveable { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(showSystemApps) {
        isLoading = installedApps.isEmpty()
        installedApps = withContext(Dispatchers.IO) {
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
            val byPackage = LinkedHashMap<String, InstalledApp>()
            pm.queryIntentActivities(mainIntent, 0).forEach { ri ->
                val pkg = ri.activityInfo.packageName
                if (pkg !in byPackage) {
                    byPackage[pkg] = InstalledApp(
                        packageName = pkg,
                        appName = ri.loadLabel(pm).toString(),
                        icon = runCatching { ri.loadIcon(pm) }.getOrNull()
                    )
                }
            }
            if (showSystemApps) {
                pm.getInstalledApplications(0).forEach { ai ->
                    val pkg = ai.packageName
                    if (pkg !in byPackage) {
                        val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrNull()
                        if (!label.isNullOrBlank()) {
                            byPackage[pkg] = InstalledApp(
                                packageName = pkg,
                                appName = label,
                                icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull()
                            )
                        }
                    }
                }
            }
            byPackage.values.sortedBy { it.appName.lowercase() }
        }
        isLoading = false
    }

    val filteredRecent = remember(recentApps, alreadyAdded, searchQuery) {
        recentApps.filter {
            it.packageName !in alreadyAdded &&
                (it.appName.contains(searchQuery, ignoreCase = true) || it.packageName.contains(searchQuery, ignoreCase = true))
        }
    }
    val recentPackages = remember(filteredRecent) { filteredRecent.mapTo(HashSet()) { it.packageName } }
    val filteredApps = remember(installedApps, alreadyAdded, recentPackages, searchQuery) {
        installedApps.filter {
            it.packageName !in alreadyAdded &&
                it.packageName !in recentPackages &&
                (it.appName.contains(searchQuery, ignoreCase = true) || it.packageName.contains(searchQuery, ignoreCase = true))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.app_picker_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.app_picker_search)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    shape = MaterialTheme.shapes.large
                )

                FilterChip(
                    selected = showSystemApps,
                    onClick = { showSystemApps = !showSystemApps },
                    label = { Text(stringResource(R.string.app_picker_show_system)) },
                    leadingIcon = if (showSystemApps) {
                        {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize)
                            )
                        }
                    } else null
                )

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingIndicator()
                    }
                } else if (filteredRecent.isEmpty() && filteredApps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.app_picker_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (filteredRecent.isNotEmpty()) {
                            item(key = "header_recent") {
                                PickerSectionHeader(stringResource(R.string.app_picker_recent_header))
                            }
                            items(filteredRecent, key = { "recent:${it.packageName}" }) { app ->
                                ListItem(
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                    leadingContent = { AppBadge(app.packageName) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable { onAppSelected(app.packageName, app.appName) }
                                ) {
                                    Text(app.appName, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (filteredApps.isNotEmpty()) {
                                item(key = "header_all") {
                                    PickerSectionHeader(stringResource(R.string.app_picker_all_header))
                                }
                            }
                        }
                        items(filteredApps, key = { it.packageName }) { app ->
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = { AppIconImage(app.icon) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.medium)
                                    .clickable { onAppSelected(app.packageName, app.appName) }
                            ) {
                                Text(app.appName, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_cancel))
            }
        }
    )
}

@Composable
private fun PickerSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
    )
}

/** An app rule's leading badge: the app's own icon, loaded off the main thread at screen density. */
@Composable
fun AppBadge(packageName: String) {
    val pm = LocalContext.current.packageManager
    val sizePx = with(LocalDensity.current) { AppIconSize.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, packageName, sizePx) {
        value = withContext(Dispatchers.IO) {
            runCatching { pm.getApplicationIcon(packageName).toBitmap(width = sizePx, height = sizePx).asImageBitmap() }
                .getOrNull()
        }
    }
    AppBitmapIcon(bitmap)
}

@Composable
private fun AppIconImage(icon: Drawable?) {
    val sizePx = with(LocalDensity.current) { AppIconSize.roundToPx() }
    val bitmap = remember(icon, sizePx) {
        icon?.toBitmap(width = sizePx, height = sizePx)?.asImageBitmap()
    }
    AppBitmapIcon(bitmap)
}

@Composable
private fun AppBitmapIcon(bitmap: ImageBitmap?) {
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(AppIconSize))
    } else {
        Icon(
            Icons.Rounded.Android,
            contentDescription = null,
            modifier = Modifier.size(AppIconSize),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

private val AppIconSize = 36.dp
