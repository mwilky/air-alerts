package com.mwilky.airalerts.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.mwilky.airalerts.Environment

/** The fixes the problem cards offer. */
data class ProblemActions(
    val onAllowNearby: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onTurnOnBluetooth: () -> Unit = {},
    val onOpenGoogleHealth: () -> Unit = {},
    val onAllowNotificationAccess: () -> Unit = {},
    val onAllowContacts: () -> Unit = {}
)

/** Activity-aware [Environment] paired with the launchers that resolve each problem. */
internal data class EnvironmentSupport(
    val environment: Environment,
    val actions: ProblemActions
)

/**
 * Wires Nearby devices, Bluetooth, Google Health, Notification access and Contacts launchers once
 * for both Home and Onboarding, and computes [Environment.canAskNearby] from the current Activity.
 */
@Composable
internal fun rememberEnvironmentSupport(
    environment: Environment,
    onRefresh: () -> Unit
): EnvironmentSupport {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var askedNearby by rememberSaveable { mutableStateOf(false) }

    val openAppSettings = {
        safeStartActivity(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        )
    }
    val nearbyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askedNearby = true
        onRefresh()
    }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRefresh()
    }
    val contactsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Android stops asking after the second refusal; settings is the only way then.
        if (!granted && activity?.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) == false) {
            openAppSettings()
        }
        onRefresh()
    }

    val resolved = remember(environment, askedNearby, activity) {
        environment.copy(
            canAskNearby = !askedNearby ||
                activity?.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT) == true
        )
    }
    val actions = ProblemActions(
        onAllowNearby = { nearbyLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
        onOpenAppSettings = openAppSettings,
        onTurnOnBluetooth = {
            runCatching { enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                .onFailure { Log.w(TAG, "Bluetooth enable intent unavailable", it) }
        },
        onOpenGoogleHealth = { safeStartActivity(context, googleHealthIntent(context)) },
        onAllowNotificationAccess = { safeStartActivity(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
        onAllowContacts = {
            if (!resolved.contactsAccess) contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    )
    return EnvironmentSupport(resolved, actions)
}

/** Google Health if it's installed, else Bluetooth settings. */
internal fun googleHealthIntent(context: Context): Intent =
    GOOGLE_HEALTH_PACKAGES.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }
        ?: Intent(Settings.ACTION_BLUETOOTH_SETTINGS)

internal fun safeStartActivity(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
        .onFailure { Log.w(TAG, "Unable to launch activity for ${intent.action}", it) }
}

private const val TAG = "AirAlerts"
private val GOOGLE_HEALTH_PACKAGES = listOf("com.google.android.apps.fitness", "com.fitbit.FitbitMobile")
