package com.tunemate.app.ui.screens.notifications

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tunemate.app.AppContainer
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.HobbyPatch
import com.tunemate.app.core.net.NotificationOut
import com.tunemate.app.navigation.HashLinks
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.notifications.rememberNotificationPermission
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.screens.home.TuneRefreshBox
import com.tunemate.app.ui.screens.home.openServerLink
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class NotificationsUiState(
    val items: List<NotificationOut>? = null,
    val unread: Int = 0,
    val refreshing: Boolean = false,
    val error: ApiException? = null,
)

class NotificationsViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(NotificationsUiState())
    val state: StateFlow<NotificationsUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        load(false)
    }

    fun onEnter() = load(false)
    fun refresh() = load(true)

    private fun load(userAction: Boolean) {
        if (job?.isActive == true) return
        _state.update { it.copy(refreshing = userAction && it.items != null, error = null) }
        job = viewModelScope.launch {
            try {
                val body = container.api.notifications()
                container.notifications.set(body.unread)
                _state.update { it.copy(items = body.items, unread = body.unread, refreshing = false) }
            } catch (e: ApiException) {
                _state.update { it.copy(refreshing = false, error = if (it.items == null) e else null) }
            }
        }
    }

    /** Marks one row read at once, then tells the server (its answer is the bell count). */
    fun markRead(n: NotificationOut) {
        if (!n.unread) return
        _state.update { s ->
            val unread = (s.unread - 1).coerceAtLeast(0)
            s.copy(unread = unread, items = s.items?.map { if (it.id == n.id) it.copy(readAt = "now") else it })
        }
        container.notifications.set(_state.value.unread)
        viewModelScope.launch {
            try {
                container.notifications.set(container.api.markNotificationRead(n.id).unread)
            } catch (_: ApiException) {
                container.notifications.refresh()
            }
        }
    }

    /** Mark all read; reverts and returns the error when the server refuses. */
    suspend fun markAllRead(): ApiException? {
        val before = _state.value
        _state.update { s -> s.copy(unread = 0, items = s.items?.map { if (it.unread) it.copy(readAt = "now") else it }) }
        container.notifications.set(0)
        return try {
            container.notifications.set(container.api.markAllNotificationsRead().unread)
            null
        } catch (e: ApiException) {
            _state.value = before
            container.notifications.set(before.unread)
            e
        }
    }

    /** The hobby a reminder row points at ("#/hobby/<playlistId>"), or null. */
    suspend fun hobbyIdFor(n: NotificationOut): Long? {
        val route = n.link?.let { HashLinks.toRoute(it) } as? Route.HobbyPlaylist ?: return null
        return try {
            container.hobbies.playlists().firstOrNull { it.id == route.playlistId }?.hobbyId
        } catch (_: ApiException) {
            null
        }
    }

    /** Reminder feedback: accepted (opened), dismissed (snoozed). Best effort. */
    fun feedback(n: NotificationOut, response: String) {
        if (n.kind != "reminder") return
        viewModelScope.launch {
            val hobbyId = hobbyIdFor(n)
            try {
                container.api.notificationFeedback(hobbyId, response)
            } catch (_: ApiException) {
            }
        }
    }

    /** "Not now": a 2-hour local cooldown for that hobby's reminders, plus dismissed feedback. */
    suspend fun snooze(n: NotificationOut): Boolean {
        val hobbyId = hobbyIdFor(n) ?: return false
        container.settings.setDismissedAt(hobbyId, System.currentTimeMillis())
        try {
            container.api.notificationFeedback(hobbyId, "dismissed")
        } catch (_: ApiException) {
        }
        return true
    }

    /** Turns reminders off for the row's hobby (PATCH notifications_on=false, re-syncs alarms). */
    suspend fun turnOffReminders(n: NotificationOut): String? {
        val hobbyId = hobbyIdFor(n) ?: return "This reminder's hobby no longer exists"
        return try {
            container.hobbies.patch(hobbyId, HobbyPatch(notificationsOn = false))
            null
        } catch (e: ApiException) {
            e.message
        }
    }
}

private fun kindIcon(kind: String): ImageVector = when (kind) {
    "mixes" -> Icons.Rounded.AutoAwesome
    "daily" -> Icons.AutoMirrored.Rounded.QueueMusic
    "reminder" -> Icons.Rounded.NotificationsActive
    "recap" -> Icons.Rounded.BarChart
    "playlist" -> Icons.AutoMirrored.Rounded.QueueMusic
    "account" -> Icons.Rounded.Person
    else -> Icons.Rounded.Notifications
}

/** "Just now", "N min ago", "N h ago", then a short date ("6 Dec"). */
private fun whenText(value: String, now: Instant = Instant.now()): String {
    val at = Format.parseServerTime(value) ?: return ""
    val minutes = Duration.between(at, now).toMinutes()
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${(minutes + 30) / 60} h ago"
        else -> DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()).withZone(ZoneId.systemDefault()).format(at)
    }
}

/**
 * Notifications (F-097, F-098): newest first, unread rows marked with a navy dot. Tapping a row
 * marks it read (optimistic) and opens where it points; "Mark all read"; a row's more button offers
 * mark read and, for reminders, snooze for 2 hours or turn that hobby's reminders off (with
 * feedback to the server). Pull to refresh; the bell count follows the list. A card offers to turn
 * system notifications on when they are off.
 */
@Composable
fun NotificationsScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current
    val session by container.session.state.collectAsState()
    val uid = (session as? SessionState.SignedIn)?.session?.userId ?: 0L
    val vm: NotificationsViewModel = viewModel(key = "notifications:$uid") { NotificationsViewModel(container) }
    val state by vm.state.collectAsState()
    val permission = rememberNotificationPermission()
    var cardDismissed by rememberSaveable { mutableStateOf(false) }
    // F-034: "Not now" is remembered per account (cleared on sign-out), like the web's tm-notify-later.
    val notifyLaterAt by container.settings.notifyLaterAt.collectAsState(initial = 0L)

    LaunchedEffect(Unit) { vm.onEnter() }
    LifecycleResumeEffect(permission) {
        permission.refresh()
        onPauseOrDispose { }
    }

    val open: (NotificationOut) -> Unit = { n ->
        vm.markRead(n)
        vm.feedback(n, "accepted")
        n.link?.takeIf { it.isNotBlank() }?.let { openServerLink(navigator, it, container.hobbies.hasSavedReview()) }
    }

    val showMore: (NotificationOut) -> Unit = { n ->
        navigator.openOverlay(Overlay.Sheet(tag = "notification-actions") { dismiss ->
            Column(Modifier.padding(bottom = 12.dp)) {
                Text(
                    n.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                val icon: @Composable (ImageVector) -> Unit = { Icon(it, null, tint = TuneColors.Navy) }
                if (!n.link.isNullOrBlank()) {
                    SheetRow("Open", { dismiss(); open(n) }, leading = { icon(Icons.AutoMirrored.Rounded.OpenInNew) })
                }
                if (n.unread) {
                    SheetRow("Mark as read", { dismiss(); vm.markRead(n) }, leading = { icon(Icons.Rounded.MarkEmailRead) })
                }
                if (n.kind == "reminder") {
                    SheetRow("Not now, remind me later", {
                        dismiss()
                        scope.launch {
                            vm.markRead(n)
                            if (vm.snooze(n)) toast.show("No reminders for this hobby for 2 hours", ToastKind.Ok)
                            else toast.show("This reminder's hobby no longer exists", ToastKind.Warn)
                        }
                    }, leading = { icon(Icons.Rounded.Snooze) })
                    SheetRow("Turn off reminders for this hobby", {
                        dismiss()
                        scope.launch {
                            val problem = vm.turnOffReminders(n)
                            if (problem == null) toast.show("Reminders off for this hobby", ToastKind.Ok)
                            else toast.show(problem, ToastKind.Warn)
                        }
                    }, leading = { icon(Icons.Rounded.NotificationsOff) })
                }
            }
        })
    }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader("Notifications") {
            AnimatedVisibility(visible = state.unread > 0, enter = fadeIn(), exit = fadeOut()) {
                TuneTextButton("Mark all read", onClick = {
                    scope.launch {
                        val e = vm.markAllRead()
                        if (e != null) toast.show(e.message, ToastKind.Warn)
                    }
                })
            }
        }
        TuneRefreshBox(refreshing = state.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize(), insetIndicator = false) {
            val list = state.items
            val error = state.error
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + Spacing.x4),
            ) {
                item(key = "permission") {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !permission.granted && !cardDismissed && notifyLaterAt == 0L,
                        enter = fadeIn(tween(Motion.SHORT)) + expandVertically(tween(Motion.MEDIUM)),
                        exit = fadeOut(tween(Motion.SHORT)) + shrinkVertically(tween(Motion.MEDIUM)),
                    ) {
                        PermissionCard(
                            blocked = permission.permanentlyDenied,
                            onEnable = {
                                if (permission.permanentlyDenied) permission.openSettings()
                                else permission.request { ok ->
                                    if (ok) {
                                        toast.show("Notifications are on", ToastKind.Ok)
                                        scope.launch { container.hobbies.syncReminders() }
                                    }
                                }
                            },
                            onLater = {
                                cardDismissed = true
                                scope.launch { container.settings.setNotifyLaterAt(System.currentTimeMillis()) }
                            },
                        )
                    }
                }
                when {
                    error != null && list == null -> item(key = "error") {
                        ErrorState(error.message, onRetry = vm::refresh, offline = error.isOffline)
                    }
                    list == null -> items(6, key = { "sk$it" }) { NotificationSkeleton() }
                    list.isEmpty() -> item(key = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.Notifications,
                            title = "Nothing yet",
                            message = "New mixes, reminders and your monthly recap will show up here.",
                        )
                    }
                    else -> {
                        if (state.unread > 0) {
                            item(key = "count") {
                                Row(
                                    Modifier.animateItem().fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x2),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.DoneAll, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "${state.unread} unread",
                                        style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                                    )
                                }
                            }
                        }
                        items(list, key = { it.id }) { n ->
                            NotificationRow(n, onClick = { open(n) }, onMore = { showMore(n) }, modifier = Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(n: NotificationOut, onClick: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier) {
    val bg by animateColorAsState(if (n.unread) TuneColors.Surface else Color.Transparent, tween(Motion.MEDIUM), label = "ntBg")
    Row(
        modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(onClick = onClick)
            .padding(start = Spacing.gutter, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(44.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
            Icon(kindIcon(n.kind), null, tint = TuneColors.Navy, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    n.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (n.unread) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(8.dp).clip(TuneShapes.circle).background(TuneColors.Fill))
                }
            }
            if (!n.body.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(n.body, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
            Text(whenText(n.createdAt), style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
        }
        TuneIconButton(Icons.Rounded.MoreVert, "More", onClick = onMore)
    }
}

@Composable
private fun PermissionCard(blocked: Boolean, onEnable: () -> Unit, onLater: () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x2), color = TuneColors.Cream) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(TuneShapes.circle).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.NotificationsActive, null, tint = TuneColors.OnNavy, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Turn on notifications", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                    Text(
                        if (blocked) "Notifications are blocked for TuneMate. Allow them in system settings to get hobby reminders."
                        else "Get hobby reminders on time and know when your new mixes are ready.",
                        style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.x2), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton(if (blocked) "Open settings" else "Enable", onClick = onEnable)
                TuneTextButton("Not now", onClick = onLater)
            }
        }
    }
}

@Composable
private fun NotificationSkeleton() {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        SkeletonBox(Modifier.size(44.dp), TuneShapes.circle)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            SkeletonBox(Modifier.fillMaxWidth(0.7f).height(14.dp), TuneShapes.xs)
            Spacer(Modifier.height(8.dp))
            SkeletonBox(Modifier.fillMaxWidth(0.9f).height(10.dp), TuneShapes.xs)
            Spacer(Modifier.height(6.dp))
            SkeletonBox(Modifier.width(60.dp).height(10.dp), TuneShapes.xs)
        }
    }
}
