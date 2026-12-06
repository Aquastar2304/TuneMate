package com.tunemate.app.ui.screens.settings

import com.tunemate.app.ui.theme.Backdrop
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.tunemate.app.BuildConfig
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.HobbyPatch
import com.tunemate.app.core.net.PreferencesOut
import com.tunemate.app.core.prefs.ArtworkMode
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.notifications.openExactAlarmSettings
import com.tunemate.app.notifications.rememberNotificationPermission
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.screens.onboarding.PrefsDraft
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

/** Timezones offered besides the phone's own and the account's (web Profile ZONES). */
private val ZONES = listOf(
    "Asia/Kolkata", "Asia/Dubai", "Asia/Singapore", "Asia/Tokyo", "Europe/London",
    "Europe/Berlin", "America/New_York", "America/Chicago", "America/Los_Angeles",
    "Australia/Sydney", "UTC",
)

/**
 * Settings (new screen; what lived in the web Profile settings): account timezone, reminders
 * (device switch, notification permission, exact alarms, per-hobby switches, Home card), privacy
 * (personalisation with the under-18 lock, clear history, reset recommendations, remove details),
 * player (artwork mode, volume), recording countdown, storage, about, and sign out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = container.settings

    val sessionState by container.session.state.collectAsState()
    val user = (sessionState as? SessionState.SignedIn)?.session?.user
    val artwork by settings.artworkMode.collectAsState(initial = ArtworkMode.Turntable)
    val storedVolume by settings.volume.collectAsState(initial = 1f)
    val countdown by settings.countdown.collectAsState(initial = true)
    val hideCard by settings.hideRemindersCard.collectAsState(initial = false)
    val remindersOff by settings.remindersOff.collectAsState(initial = false)
    val downloads by container.downloads.items.collectAsState()

    val permission = rememberNotificationPermission()
    var exactAllowed by remember { mutableStateOf(container.reminders.canScheduleExact()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permission.refresh()
        exactAllowed = container.reminders.canScheduleExact()
    }

    var prefs by remember { mutableStateOf<PreferencesOut?>(null) }
    var prefsError by remember { mutableStateOf<ApiException?>(null) }
    var hobbies by remember { mutableStateOf<List<HobbyOut>?>(null) }
    var hobbiesError by remember { mutableStateOf<ApiException?>(null) }
    var busyHobby by remember { mutableStateOf<Long?>(null) }
    var privacyBusy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var loadKey by remember { mutableIntStateOf(0) }

    suspend fun load() {
        coroutineScope {
            launch {
                try {
                    prefs = container.api.preferences()
                    prefsError = null
                } catch (e: ApiException) {
                    prefsError = e
                }
            }
            launch {
                try {
                    hobbies = container.hobbies.hobbies()
                    hobbiesError = null
                } catch (e: ApiException) {
                    hobbiesError = e
                }
            }
        }
    }
    LaunchedEffect(loadKey) { load() }

    fun confirm(title: String, message: String, label: String, destructive: Boolean = true, action: suspend () -> Unit) {
        navigator.showDialog(
            DialogSpec(
                title = title,
                message = message,
                confirmLabel = label,
                destructive = destructive,
                onConfirm = {
                    privacyBusy = true
                    scope.launch {
                        try {
                            action()
                        } catch (e: ApiException) {
                            toast.show(e.message, ToastKind.Warn)
                        } finally {
                            privacyBusy = false
                        }
                    }
                },
            )
        )
    }

    fun setReminders(on: Boolean) {
        scope.launch {
            settings.setRemindersOff(!on)
            if (on) {
                container.reminders.rescheduleFromCache()
                container.hobbies.syncReminders()
                if (!permission.granted) {
                    permission.request { granted ->
                        if (!granted) toast.show("Reminders will show in Notifications. Allow notifications to also get them on your phone.", ToastKind.Info)
                    }
                }
                toast.show("Reminders on", ToastKind.Ok)
            } else {
                container.reminders.cancelAll()
                toast.show("Reminders off on this phone", ToastKind.Ok)
            }
        }
    }

    fun flipHobby(hobby: HobbyOut) {
        val id = hobby.id ?: return
        busyHobby = id
        scope.launch {
            try {
                container.hobbies.patch(id, HobbyPatch(notificationsOn = !hobby.notificationsOn))
                hobbies = container.hobbies.hobbies()
                toast.show(if (hobby.notificationsOn) "Reminder for ${hobby.activity} off" else "Reminder for ${hobby.activity} on", ToastKind.Ok)
            } catch (e: ApiException) {
                toast.show(e.message, ToastKind.Warn)
            } finally {
                busyHobby = null
            }
        }
    }

    fun pickTimezone() {
        val current = user?.timezone.orEmpty()
        val device = com.tunemate.app.core.data.Format.canonicalZone(TimeZone.getDefault().id)
        val zones = (listOf(current, device) + ZONES).filter { it.isNotBlank() }.distinct()
        navigator.openOverlay(
            Overlay.Sheet(tag = "timezone") { dismiss ->
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "Timezone",
                        style = MaterialTheme.typography.titleLarge,
                        color = TuneColors.Navy,
                        modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x2),
                    )
                    Text(
                        "Reminders, daily mixes and insights follow this time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TuneColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = Spacing.gutter).padding(bottom = Spacing.x2),
                    )
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = Spacing.x3)) {
                        zones.forEach { zone ->
                            SheetRow(
                                zone.replace('_', ' ') + if (zone == device) " (this phone)" else "",
                                onClick = {
                                    dismiss()
                                    if (zone != current) {
                                        scope.launch {
                                            try {
                                                container.auth.updateProfile(timezone = zone)
                                                container.hobbies.syncReminders()
                                                toast.show("Timezone set to ${zone.replace('_', ' ')}", ToastKind.Ok)
                                            } catch (e: ApiException) {
                                                toast.show(e.message, ToastKind.Warn)
                                            }
                                        }
                                    }
                                },
                                leading = {
                                    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                        if (zone == current) Icon(Icons.Rounded.Check, null, tint = TuneColors.Navy)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        )
    }

    val chrome = LocalChromePadding.current
    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader("Settings")
        TunePullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                scope.launch {
                    container.api.client.clearCache()
                    load()
                    refreshing = false
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = Spacing.x2, bottom = chrome.calculateBottomPadding() + Spacing.x6),
                verticalArrangement = Arrangement.spacedBy(Spacing.section),
            ) {
                // ---------------------------------------------------------- account
                item(key = "account") {
                    SettingsGroup("Account") {
                        SettingRow("Email", icon = Icons.Rounded.Email, subtitle = user?.email ?: "")
                        SettingsDivider()
                        SettingRow(
                            "Timezone",
                            icon = Icons.Rounded.Public,
                            subtitle = (user?.timezone ?: "").replace('_', ' ') + "  ·  reminders open at your local time",
                            onClick = ::pickTimezone,
                            trailing = { Chevron() },
                        )
                    }
                }

                // ---------------------------------------------------------- reminders
                item(key = "reminders") {
                    SettingsGroup(
                        "Reminders",
                        modifier = Modifier.animateItem(),
                        footer = "Every reminder also lands in your Notifications. Reminders come from this phone's alarms; other updates are checked about every 15 minutes.",
                    ) {
                        SettingRow(
                            "Hobby reminders on this phone",
                            icon = if (remindersOff) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
                            subtitle = if (remindersOff) "Off. No reminder alarms are set on this phone." else "On. TuneMate reminds you with music at your hobby times.",
                            onClick = { setReminders(remindersOff) },
                            trailing = { TuneSwitch(checked = !remindersOff, onCheckedChange = { setReminders(it) }) },
                        )
                        SettingsDivider()
                        SettingRow(
                            "Phone notifications",
                            icon = Icons.Rounded.Notifications,
                            subtitle = when {
                                permission.granted -> "Allowed. Reminders show as notifications on this phone."
                                permission.permanentlyDenied -> "Blocked in your phone's settings. Reminders still show in Notifications."
                                else -> "Not allowed yet. Reminders show only in your Notifications."
                            },
                            trailing = {
                                if (permission.granted) {
                                    RowPillButton("Settings", onClick = { permission.openSettings() })
                                } else {
                                    RowPillButton("Turn on", filled = true, onClick = {
                                        if (permission.permanentlyDenied || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) permission.openSettings()
                                        else permission.request { granted ->
                                            if (granted) toast.show("Notifications on", ToastKind.Ok)
                                            else if (permission.permanentlyDenied) permission.openSettings()
                                        }
                                    })
                                }
                            },
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            SettingsDivider()
                            SettingRow(
                                "Exact reminder times",
                                icon = Icons.Rounded.Alarm,
                                subtitle = if (exactAllowed) "Allowed. Reminders arrive right on time."
                                else "Not allowed. Reminders may arrive a few minutes late.",
                                trailing = {
                                    RowPillButton(if (exactAllowed) "Settings" else "Allow", filled = !exactAllowed, onClick = { openExactAlarmSettings(context) })
                                },
                            )
                        }
                        SettingsDivider()
                        SettingRow(
                            "Show the reminders card on Home",
                            icon = Icons.Rounded.ViewDay,
                            subtitle = "The “Turn on reminders” card while notifications are off.",
                            onClick = { scope.launch { settings.setHideRemindersCard(!hideCard) } },
                            trailing = { TuneSwitch(checked = !hideCard, onCheckedChange = { on -> scope.launch { settings.setHideRemindersCard(!on) } }) },
                        )
                        SettingsDivider()
                        HobbyReminders(
                            hobbies = hobbies,
                            error = hobbiesError,
                            busyId = busyHobby,
                            devicesOff = remindersOff,
                            onRetry = { loadKey++ },
                            onFlip = ::flipHobby,
                            onAdd = { navigator.navigate(Route.HobbyInput) },
                        )
                    }
                }

                // ---------------------------------------------------------- privacy
                item(key = "privacy") {
                    SettingsGroup("Privacy & personalisation", modifier = Modifier.animateItem()) {
                        val p = prefs
                        when {
                            p != null -> {
                                val locked = p.personalisationLocked == "minor"
                                val on = p.personalisationEffective
                                SettingRow(
                                    "Personalisation",
                                    icon = Icons.Rounded.Shield,
                                    subtitle = when {
                                        locked -> "Off for under-18 accounts. Nothing you play is recorded and mixes aren't made for you."
                                        on -> "On. TuneMate learns from what you play, finish and skip."
                                        else -> "Off. Nothing you play is recorded and mixes aren't made for you."
                                    },
                                    trailing = {
                                        TuneSwitch(
                                            checked = on,
                                            enabled = !locked && !privacyBusy,
                                            onCheckedChange = { want ->
                                                privacyBusy = true
                                                scope.launch {
                                                    try {
                                                        val saved = container.api.updatePreferences(com.tunemate.app.core.net.PreferencesUpdate(personalisationOn = want))
                                                        prefs = saved
                                                        if (saved.personalisationEffective) container.listenQueue.resume()
                                                        toast.show(if (want) "Personalisation on" else "Personalisation off", ToastKind.Ok)
                                                    } catch (e: ApiException) {
                                                        toast.show(e.message, ToastKind.Warn)
                                                    } finally {
                                                        privacyBusy = false
                                                    }
                                                }
                                            },
                                        )
                                    },
                                )
                            }
                            prefsError != null -> ErrorState(prefsError?.message.orEmpty(), onRetry = { loadKey++ }, offline = prefsError?.isOffline == true)
                            else -> SkeletonRow()
                        }
                        SettingsDivider()
                        SettingRow(
                            "Clear listening history",
                            icon = Icons.Rounded.History,
                            subtitle = "Delete what TuneMate has recorded about your listening.",
                            enabled = !privacyBusy,
                            onClick = {
                                confirm(
                                    "Clear listening history?",
                                    "This deletes every play TuneMate has recorded for you, your recently played list and your track feedback. Likes, playlists, hobbies and preferences stay. This cannot be undone.",
                                    "Clear history",
                                ) {
                                    container.api.clearListeningHistory()
                                    container.api.client.clearCache()
                                    container.recoHidden.clear()
                                    prefs = container.api.preferences()
                                    toast.show("Listening history cleared", ToastKind.Ok)
                                }
                            },
                        )
                        SettingsDivider()
                        SettingRow(
                            "Reset recommendations",
                            icon = Icons.Rounded.RestartAlt,
                            subtitle = "Start your mixes again and forget “Not for me” choices.",
                            enabled = !privacyBusy,
                            onClick = {
                                confirm(
                                    "Reset recommendations?",
                                    "Your mixes and daily playlists will be made again from scratch, and every “Not for me” and “More like this” is forgotten. Your preferences, likes and listening history stay.",
                                    "Reset",
                                    destructive = false,
                                ) {
                                    container.api.resetRecommendations()
                                    container.api.client.clearCache()
                                    container.recoHidden.clear()
                                    toast.show("Recommendations reset", ToastKind.Ok)
                                }
                            },
                        )
                        SettingsDivider()
                        SettingRow(
                            "Remove profile details",
                            icon = Icons.Rounded.PersonOff,
                            subtitle = "Remove your age group, location and music answers.",
                            enabled = !privacyBusy,
                            onClick = {
                                confirm(
                                    "Remove your profile details?",
                                    "Your age group, location, languages, genres, artists and listening habits will be removed. Your account, playlists and likes stay.",
                                    "Remove details",
                                ) {
                                    prefs = container.api.updatePreferencesRaw(PrefsDraft.clearedPatch())
                                    toast.show("Profile details removed", ToastKind.Ok)
                                }
                            },
                        )
                    }
                }

                // ---------------------------------------------------------- player
                item(key = "player") {
                    SettingsGroup("Player") {
                        Column(Modifier.padding(Spacing.x4)) {
                            Text("Artwork style", style = MaterialTheme.typography.bodyLarge, color = TuneColors.Navy)
                            Text("How the cover looks in the full player.", style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
                            Spacer(Modifier.height(Spacing.x3))
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                                ArtworkMode.entries.forEach { mode ->
                                    ArtworkChoice(
                                        mode = mode,
                                        selected = mode == artwork,
                                        onClick = { scope.launch { settings.setArtworkMode(mode) } },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        SettingsDivider()
                        VolumeRow(
                            stored = storedVolume,
                            onChange = { v -> container.player.setVolume(v) },
                            onCommit = { v -> scope.launch { settings.setVolume(v) } },
                        )
                    }
                }

                // ---------------------------------------------------------- record
                item(key = "record") {
                    SettingsGroup("Record") {
                        SettingRow(
                            "Count down before recording",
                            icon = Icons.Rounded.Mic,
                            subtitle = "A 3-second countdown so you can get ready.",
                            onClick = { scope.launch { settings.setCountdown(!countdown) } },
                            trailing = { TuneSwitch(checked = countdown, onCheckedChange = { on -> scope.launch { settings.setCountdown(on) } }) },
                        )
                    }
                }

                // ---------------------------------------------------------- storage
                item(key = "storage") {
                    val bytes = downloads.sumOf { it.bytes }
                    SettingsGroup("Storage") {
                        SettingRow(
                            "Downloads",
                            icon = Icons.Rounded.Download,
                            subtitle = if (downloads.isEmpty()) "No songs saved on this phone." else "${downloads.size} ${if (downloads.size == 1) "song" else "songs"} · ${formatBytes(bytes)}",
                            onClick = { navigator.navigate(Route.Downloads) },
                            trailing = { Chevron() },
                        )
                        AnimatedVisibility(downloads.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            Column {
                                SettingsDivider()
                                SettingRow(
                                    "Remove all downloads",
                                    icon = Icons.Rounded.DeleteSweep,
                                    destructive = true,
                                    subtitle = "Frees ${formatBytes(bytes)}. Songs stay in your library.",
                                    onClick = {
                                        navigator.showDialog(
                                            DialogSpec(
                                                title = "Remove all downloads?",
                                                message = "Every downloaded song is deleted from this phone. You can download them again while online.",
                                                confirmLabel = "Remove all",
                                                destructive = true,
                                                onConfirm = {
                                                    scope.launch {
                                                        container.downloads.removeAll()
                                                        toast.show("Downloads removed", ToastKind.Ok)
                                                    }
                                                },
                                            )
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                // ---------------------------------------------------------- about
                item(key = "about") {
                    SettingsGroup("About") {
                        SettingRow("TuneMate", icon = Icons.Rounded.Info, subtitle = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                        SettingsDivider()
                        SettingRow(
                            "Updates and reminders",
                            icon = Icons.Rounded.Schedule,
                            subtitle = "New notifications are checked about every 15 minutes. Hobby reminders use this phone's alarms, so they work offline.",
                        )
                    }
                }

                // ---------------------------------------------------------- sign out
                item(key = "signout") {
                    SettingsGroup(null) {
                        SettingRow(
                            "Sign out",
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            destructive = true,
                            subtitle = "Your playlists and likes stay saved to your account. Downloads stay on this phone for when you sign in again.",
                            onClick = {
                                navigator.showDialog(
                                    DialogSpec(
                                        title = "Sign out?",
                                        message = "Reminders on this phone stop and playback ends until you sign in again.",
                                        confirmLabel = "Sign out",
                                        destructive = true,
                                        onConfirm = { scope.launch { container.auth.signOut() } },
                                    )
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Chevron() {
    Icon(Icons.AutoMirrored.Rounded.ArrowForwardIos, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(14.dp))
}

@Composable
private fun SkeletonRow() {
    Row(Modifier.fillMaxWidth().padding(Spacing.x4), verticalAlignment = Alignment.CenterVertically) {
        SkeletonBox(Modifier.size(36.dp), TuneShapes.circle)
        Spacer(Modifier.width(Spacing.x3))
        Column(Modifier.weight(1f)) {
            SkeletonBox(Modifier.fillMaxWidth(0.45f).height(14.dp), TuneShapes.xs)
            Spacer(Modifier.height(6.dp))
            SkeletonBox(Modifier.fillMaxWidth(0.8f).height(10.dp), TuneShapes.xs)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> String.format(Locale.getDefault(), "%.1f GB", bytes / 1e9)
    bytes >= 1_000_000L -> String.format(Locale.getDefault(), "%.0f MB", bytes / 1e6)
    bytes >= 1_000L -> String.format(Locale.getDefault(), "%.0f KB", bytes / 1e3)
    else -> "$bytes B"
}

// ------------------------------------------------------------------ reminders list

private val DAY_ORDER = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
private val DAY_NAMES = mapOf("MON" to "Mon", "TUE" to "Tue", "WED" to "Wed", "THU" to "Thu", "FRI" to "Fri", "SAT" to "Sat", "SUN" to "Sun")

/** "Every day", "Weekdays", "Weekends" or "Mon, Wed" (web dayText). */
private fun dayText(days: List<String>): String {
    val list = days.ifEmpty { listOf("DAILY") }
    if ("DAILY" in list || list.size == 7) return "Every day"
    val set = list.flatMap {
        when (it) {
            "WEEKDAYS" -> listOf("MON", "TUE", "WED", "THU", "FRI")
            "WEEKENDS" -> listOf("SAT", "SUN")
            else -> listOf(it)
        }
    }.toSet()
    if (set.size == 7) return "Every day"
    if (set.size == 5 && "SAT" !in set && "SUN" !in set) return "Weekdays"
    if (set.size == 2 && "SAT" in set && "SUN" in set) return "Weekends"
    return DAY_ORDER.filter { it in set }.mapNotNull { DAY_NAMES[it] }.joinToString(", ")
}

private fun clockText(time: String): String = try {
    LocalTime.parse(time.take(5)).format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
} catch (_: Exception) {
    time
}

/** Per-hobby reminder switches (F-036): only hobbies with a time; empty state links to Add a hobby. */
@Composable
private fun HobbyReminders(
    hobbies: List<HobbyOut>?,
    error: ApiException?,
    busyId: Long?,
    devicesOff: Boolean,
    onRetry: () -> Unit,
    onFlip: (HobbyOut) -> Unit,
    onAdd: () -> Unit,
) {
    when {
        hobbies != null -> {
            val timed = hobbies.filter { it.id != null && !it.startTime.isNullOrBlank() }.sortedBy { it.startTime }
            if (timed.isEmpty()) {
                SettingRow(
                    "No reminders yet",
                    icon = Icons.Rounded.AccessTime,
                    subtitle = "Add a hobby with a time, like “I run at 6 am on weekdays”, and TuneMate reminds you with music for it.",
                    trailing = { RowPillButton("Add a hobby", onClick = onAdd) },
                )
            } else {
                timed.forEachIndexed { i, hobby ->
                    if (i > 0) SettingsDivider()
                    val on = hobby.notificationsOn
                    SettingRow(
                        hobby.activity.replaceFirstChar { it.titlecase(Locale.getDefault()) },
                        icon = Icons.Rounded.AccessTime,
                        subtitle = "${clockText(hobby.startTime.orEmpty())} · ${dayText(hobby.days)}" + when {
                            !on -> " · off"
                            devicesOff -> " · paused on this phone"
                            else -> ""
                        },
                        enabled = busyId != hobby.id,
                        trailing = { TuneSwitch(checked = on, enabled = busyId == null, onCheckedChange = { onFlip(hobby) }) },
                    )
                }
            }
        }
        error != null -> ErrorState(error.message, onRetry = onRetry, offline = error.isOffline)
        else -> SkeletonRow()
    }
}

// ------------------------------------------------------------------ player bits

/** One artwork style with a small drawn preview. */
@Composable
private fun ArtworkChoice(mode: ArtworkMode, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val border by animateColorAsState(if (selected) TuneColors.Primary else TuneColors.SurfaceDim, tween(Motion.SHORT), label = "artBorder")
    val label = when (mode) {
        ArtworkMode.Turntable -> "Turntable"
        ArtworkMode.Disc -> "Disc"
        ArtworkMode.Square -> "Cover"
    }
    Column(
        modifier
            .pressScale(interaction)
            .clip(TuneShapes.md)
            .border(2.dp, border, TuneShapes.md)
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.RadioButton, onClick = onClick)
            .padding(Spacing.x2),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(TuneShapes.sm).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
            ArtworkPreview(mode)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Icon(Icons.Rounded.Check, null, tint = TuneColors.Navy, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(2.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ArtworkPreview(mode: ArtworkMode) {
    Canvas(Modifier.fillMaxSize().padding(10.dp)) {
        val s = size.minDimension
        val center = Offset(size.width / 2f, size.height / 2f)
        when (mode) {
            ArtworkMode.Square -> {
                val side = s * 0.86f
                drawRoundRect(
                    color = TuneColors.Ocean,
                    topLeft = Offset(center.x - side / 2, center.y - side / 2),
                    size = Size(side, side),
                    cornerRadius = CornerRadius(side * 0.08f, side * 0.08f),
                )
                drawCircle(TuneColors.Sage, radius = side * 0.18f, center = Offset(center.x + side * 0.15f, center.y - side * 0.12f))
            }
            ArtworkMode.Disc -> {
                drawCircle(TuneColors.Ocean, radius = s * 0.44f, center = center)
                drawCircle(TuneColors.OnNavy.copy(alpha = 0.15f), radius = s * 0.3f, center = center, style = Stroke(width = 1.5f))
                drawCircle(TuneColors.Navy, radius = s * 0.06f, center = center)
            }
            ArtworkMode.Turntable -> {
                drawCircle(TuneColors.Paper.copy(alpha = 0.12f), radius = s * 0.42f, center = Offset(center.x - s * 0.05f, center.y))
                for (r in listOf(0.36f, 0.3f, 0.24f)) {
                    drawCircle(TuneColors.OnNavy.copy(alpha = 0.10f), radius = s * r, center = Offset(center.x - s * 0.05f, center.y), style = Stroke(width = 1f))
                }
                drawCircle(TuneColors.Ocean, radius = s * 0.14f, center = Offset(center.x - s * 0.05f, center.y))
                drawLine(
                    color = TuneColors.Cream,
                    start = Offset(center.x + s * 0.4f, center.y - s * 0.4f),
                    end = Offset(center.x + s * 0.12f, center.y + s * 0.12f),
                    strokeWidth = s * 0.045f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

/** Player volume: moves the player live while dragging, stored when released. */
@Composable
private fun VolumeRow(stored: Float, onChange: (Float) -> Unit, onCommit: (Float) -> Unit) {
    var value by remember { mutableFloatStateOf(stored) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(stored) { if (!dragging) value = stored }
    Column(Modifier.padding(horizontal = Spacing.x4, vertical = Spacing.x3)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingIcon(Icons.AutoMirrored.Rounded.VolumeUp)
            Spacer(Modifier.width(Spacing.x3))
            Column(Modifier.weight(1f)) {
                Text("Volume", style = MaterialTheme.typography.bodyLarge, color = TuneColors.Navy)
                Text("TuneMate's own level, on top of the phone volume.", style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
            }
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = TuneColors.Navy)
        }
        Row(Modifier.padding(start = 48.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.VolumeDown, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(20.dp))
            Slider(
                value = value,
                onValueChange = {
                    dragging = true
                    value = it
                    onChange(it)
                },
                onValueChangeFinished = {
                    dragging = false
                    onCommit(value)
                },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(thumbColor = TuneColors.Navy, activeTrackColor = TuneColors.Navy, inactiveTrackColor = TuneColors.SurfaceDim),
                modifier = Modifier.weight(1f).padding(horizontal = Spacing.x2),
            )
            Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(20.dp))
        }
    }
}
