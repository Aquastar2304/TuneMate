package com.tunemate.app.notifications

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * The one code path for the notification permission. Never asked at launch: screens call
 * [NotificationPermissionState.request] in context (turning reminders on, "Notify me"),
 * ideally after an explainer sheet. Below Android 13 it reflects areNotificationsEnabled().
 */
@Stable
class NotificationPermissionState internal constructor(
    private val context: Context,
    private val launch: () -> Unit,
) {
    var granted by mutableStateOf(isGranted(context))
        internal set

    /** True when the system will no longer show the dialog (send the user to Settings). */
    var permanentlyDenied by mutableStateOf(false)
        internal set

    internal var onResult: ((Boolean) -> Unit)? = null

    fun refresh() {
        granted = isGranted(context)
    }

    /** Shows the system dialog on 13+ (or reports the current state below). */
    fun request(onResult: (Boolean) -> Unit = {}) {
        refresh()
        if (granted) {
            onResult(true)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || permanentlyDenied) {
            onResult(false)
            return
        }
        this.onResult = onResult
        launch()
    }

    fun openSettings() = openNotificationSettings(context)

    companion object {
        fun isGranted(context: Context): Boolean {
            val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return enabled
            return enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        }
    }
}

@Composable
fun rememberNotificationPermission(): NotificationPermissionState {
    val context = LocalContext.current
    var holder: NotificationPermissionState? = null
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val state = holder ?: return@rememberLauncherForActivityResult
        state.refresh()
        if (!ok && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val activity = context.findActivity()
            state.permanentlyDenied = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        }
        state.onResult?.invoke(state.granted)
        state.onResult = null
    }
    val state = remember(context) {
        NotificationPermissionState(context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    holder = state
    return state
}

/** Opens the system notification settings for TuneMate. */
fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/** Opens "Alarms & reminders" so the user can allow exact reminder times (Android 12+). */
fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        .setData(android.net.Uri.parse("package:" + context.packageName))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
