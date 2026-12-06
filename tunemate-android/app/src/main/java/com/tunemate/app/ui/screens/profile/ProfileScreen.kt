package com.tunemate.app.ui.screens.profile

import com.tunemate.app.ui.theme.Backdrop
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.AuthMethods
import com.tunemate.app.core.net.ListeningTotals
import com.tunemate.app.core.net.PreferencesOut
import com.tunemate.app.core.net.ReferenceOut
import com.tunemate.app.core.net.UserOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Navigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.ToastController
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.screens.onboarding.PrefStep
import com.tunemate.app.ui.screens.onboarding.labelOf
import com.tunemate.app.ui.screens.onboarding.labelsOf
import com.tunemate.app.ui.screens.onboarding.states
import com.tunemate.app.ui.screens.settings.RowPillButton
import com.tunemate.app.ui.screens.settings.SettingRow
import com.tunemate.app.ui.screens.settings.SettingsDivider
import com.tunemate.app.ui.screens.settings.SettingsGroup
import com.tunemate.app.ui.screens.settings.TuneField
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Profile (F-101): avatar (F-010), name (F-009), email and phone (F-008), stats that open their
 * screens, music preferences edited a page at a time (F-013), and links to Insights,
 * Notifications, Downloads, Recorded Songs and Settings. Pull to refresh reloads everything.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()

    val sessionState by container.session.state.collectAsState()
    val user = (sessionState as? SessionState.SignedIn)?.session?.user
    val liked by container.likes.liked.collectAsState()
    val downloads by container.downloads.items.collectAsState()
    val unread by container.notifications.unread.collectAsState()

    var likedLoaded by remember { mutableStateOf(false) }
    var playlists by remember { mutableStateOf<Int?>(null) }
    var hobbies by remember { mutableStateOf<Int?>(null) }
    var recent by remember { mutableStateOf<Int?>(null) }
    var recordings by remember { mutableStateOf<Int?>(null) }
    var statsLoading by remember { mutableStateOf(true) }

    var prefs by remember { mutableStateOf<PreferencesOut?>(null) }
    var ref by remember { mutableStateOf<ReferenceOut?>(null) }
    var prefsError by remember { mutableStateOf<ApiException?>(null) }
    var methods by remember { mutableStateOf<AuthMethods?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var loadKey by remember { mutableIntStateOf(0) }

    suspend fun load() {
        prefsError = null
        coroutineScope {
            launch { runApi { container.auth.me() } }
            launch { methods = runApi { container.auth.methods() } ?: methods }
            launch { if (runApi { container.likes.refresh() } != null) likedLoaded = true }
            launch { runApi { container.api.userPlaylists() }?.let { playlists = it.size } }
            launch { runApi { container.hobbies.hobbies() }?.let { list -> hobbies = list.count { it.id != null } } }
            launch { runApi { container.api.recent(50) }?.let { recent = it.size } }
            launch { runApi { container.api.recordings() }?.let { recordings = it.items.size } }
            launch {
                try {
                    val r = container.reference.get()
                    val p = container.api.preferences()
                    ref = r
                    prefs = p
                } catch (e: ApiException) {
                    prefsError = e
                }
            }
        }
        statsLoading = false
        runApi { container.notifications.refresh() }
    }

    LaunchedEffect(loadKey) { load() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            navigator.openOverlay(
                Overlay.Sheet(tag = "avatar-crop") { dismiss ->
                    AvatarCropSheet(
                        uri = uri,
                        upload = { dataUrl ->
                            container.auth.setAvatar(dataUrl)
                            toast.show("Photo updated", ToastKind.Ok)
                        },
                        dismiss = dismiss,
                    )
                }
            )
        }
    }
    val pickPhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    fun openPhotoOptions() {
        val hasPhoto = !user?.avatar.isNullOrBlank()
        if (!hasPhoto) {
            pickPhoto()
            return
        }
        navigator.openOverlay(
            Overlay.Sheet(tag = "avatar-options") { dismiss ->
                Column(Modifier.fillMaxWidth().padding(bottom = Spacing.x3)) {
                    Text(
                        "Profile photo",
                        style = MaterialTheme.typography.titleLarge,
                        color = TuneColors.Navy,
                        modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x2),
                    )
                    SheetRow("Choose a new photo", onClick = {
                        dismiss()
                        pickPhoto()
                    }, leading = { Icon(Icons.Rounded.PhotoCamera, null, tint = TuneColors.Navy) })
                    SheetRow("Remove photo", destructive = true, onClick = {
                        dismiss()
                        scope.launch {
                            try {
                                container.auth.removeAvatar()
                                toast.show("Photo removed", ToastKind.Ok)
                            } catch (e: ApiException) {
                                toast.show(e.message, ToastKind.Warn)
                            }
                        }
                    }, leading = { Icon(Icons.Rounded.DeleteOutline, null, tint = TuneColors.Danger) })
                }
            }
        )
    }

    val chrome = LocalChromePadding.current
    val listState = rememberLazyListState()

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader("Profile", actions = {
            TuneIconButton(Icons.Rounded.Settings, "Settings", onClick = { navigator.navigate(Route.Settings) })
        })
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
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + Spacing.x6),
                verticalArrangement = Arrangement.spacedBy(Spacing.section),
            ) {
                item(key = "hero") {
                    ProfileHero(user = user, toast = toast, onPhoto = ::openPhotoOptions)
                }
                item(key = "stats") {
                    StatsGrid(
                        liked = if (likedLoaded || liked.isNotEmpty()) liked.size else null,
                        playlists = playlists,
                        hobbies = hobbies,
                        recent = recent,
                        recordings = recordings,
                        downloads = downloads.size,
                        loading = statsLoading,
                        navigator = navigator,
                    )
                }
                if (methods?.phoneCode == true) {
                    item(key = "phone") {
                        SettingsGroup("Sign-in", modifier = Modifier.animateItem()) { PhoneRow(user) }
                    }
                }
                item(key = "prefs") {
                    MusicPreferences(
                        prefs = prefs,
                        ref = ref,
                        error = prefsError,
                        onRetry = { loadKey++ },
                        onEdit = { step ->
                            val r = ref
                            val p = prefs
                            if (r != null && p != null) {
                                navigator.openOverlay(
                                    Overlay.Sheet(tag = "prefs-${step.name}") { dismiss ->
                                        PrefEditSheet(step = step, ref = r, prefs = p, onSaved = { prefs = it }, dismiss = dismiss)
                                    }
                                )
                            }
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
                item(key = "links") {
                    SettingsGroup("More") {
                        SettingRow("Insights", icon = Icons.Rounded.Insights, subtitle = "Your listening, month by month", onClick = { navigator.navigate(Route.Insights) }, trailing = { Chevron() })
                        SettingsDivider()
                        SettingRow("Notifications", icon = Icons.Rounded.Notifications, onClick = { navigator.navigate(Route.Notifications) }, trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CountBadge(unread)
                                Spacer(Modifier.width(Spacing.x2))
                                Chevron()
                            }
                        })
                        SettingsDivider()
                        SettingRow("Downloads", icon = Icons.Rounded.Download, subtitle = "Songs saved on this phone", onClick = { navigator.navigate(Route.Downloads) }, trailing = { Chevron() })
                        SettingsDivider()
                        SettingRow("Recorded Songs", icon = Icons.Rounded.Mic, subtitle = "What you've captured with Record", onClick = { navigator.navigate(Route.RecordedSongs) }, trailing = { Chevron() })
                        SettingsDivider()
                        SettingRow("Settings", icon = Icons.Rounded.Settings, subtitle = "Reminders, privacy, player, sign out", onClick = { navigator.navigate(Route.Settings) }, trailing = { Chevron() })
                    }
                }
            }
        }
    }
}

/** Runs [block], returning null on an API failure (each stat fails on its own). */
private suspend fun <T> runApi(block: suspend () -> T): T? = try {
    block()
} catch (_: ApiException) {
    null
}

@Composable
private fun Chevron() {
    Icon(Icons.AutoMirrored.Rounded.ArrowForwardIos, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(14.dp))
}

// ------------------------------------------------------------------ hero

@Composable
private fun ProfileHero(user: UserOut?, toast: ToastController, onPhoto: () -> Unit) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }

    fun saveName() {
        val wanted = name.trim()
        if (wanted.isEmpty() || busy) return
        if (wanted == user?.displayName) {
            editing = false
            return
        }
        busy = true
        scope.launch {
            try {
                container.auth.updateProfile(displayName = wanted)
                editing = false
                toast.show("Profile updated", ToastKind.Ok)
            } catch (e: ApiException) {
                toast.show(e.message, ToastKind.Warn)
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x2), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            AvatarImage(
                avatar = user?.avatar,
                name = user?.displayName,
                email = user?.email,
                modifier = Modifier
                    .size(112.dp)
                    .pressScale(interaction)
                    .border(3.dp, TuneColors.Cream, TuneShapes.circle)
                    .clip(TuneShapes.circle)
                    .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClickLabel = "Change profile photo", onClick = onPhoto),
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-2).dp, y = (-2).dp)
                    .size(36.dp)
                    .clip(TuneShapes.circle)
                    .background(TuneColors.Fill)
                    .border(2.dp, TuneColors.Paper, TuneShapes.circle)
                    .clickable(role = Role.Button, onClickLabel = if (user?.avatar.isNullOrBlank()) "Add photo" else "Change photo", onClick = onPhoto),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PhotoCamera, null, tint = TuneColors.OnNavy, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(Spacing.x4))
        AnimatedContent(
            targetState = editing,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
            label = "nameEdit",
        ) { isEditing ->
            if (isEditing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TuneField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = "Your name",
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                        onImeAction = ::saveName,
                        maxLength = 80,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    )
                    TuneIconButton(Icons.Rounded.Check, "Save name", onClick = ::saveName, enabled = name.isNotBlank() && !busy)
                    TuneIconButton(Icons.Rounded.Close, "Cancel", onClick = { editing = false }, enabled = !busy)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (user == null) {
                        SkeletonBox(Modifier.width(160.dp).height(28.dp), TuneShapes.xs)
                    } else {
                        Text(
                            user.displayName?.takeIf { it.isNotBlank() } ?: "Listener",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TuneColors.Navy,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        TuneIconButton(Icons.Rounded.Edit, "Edit name", onClick = {
                            name = user.displayName.orEmpty()
                            editing = true
                        }, size = 40.dp, iconSize = 18.dp)
                    }
                }
            }
        }
        if (user != null) {
            Text(user.email, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val since = memberSince(user.createdAt)
            val phone = user.phone
            val line = listOfNotNull(phone, since?.let { "Member since $it" }).joinToString(" · ")
            if (line.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(line, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun memberSince(createdAt: String?): String? {
    val instant = Format.parseServerTime(createdAt) ?: return null
    return DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()).withZone(ZoneId.systemDefault()).format(instant)
}

// ------------------------------------------------------------------ stats

@Composable
private fun StatsGrid(
    liked: Int?,
    playlists: Int?,
    hobbies: Int?,
    recent: Int?,
    recordings: Int?,
    downloads: Int,
    loading: Boolean,
    navigator: Navigator,
) {
    data class Stat(val icon: ImageVector, val value: Int?, val label: String, val route: Route)
    val stats = listOf(
        Stat(Icons.Rounded.Favorite, liked, "Liked songs", Route.Liked),
        Stat(Icons.AutoMirrored.Rounded.QueueMusic, playlists, "Your playlists", Route.Library),
        Stat(Icons.Rounded.History, recent, "Recently played", Route.Recent),
        Stat(Icons.Rounded.AutoAwesome, hobbies, "Hobbies", Route.ForYou),
        Stat(Icons.Rounded.Mic, recordings, "Recordings", Route.RecordedSongs),
        Stat(Icons.Rounded.Download, downloads, "Downloads", Route.Downloads),
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
        stats.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                row.forEach { s ->
                    StatButton(
                        icon = s.icon,
                        value = s.value,
                        loading = loading,
                        label = s.label,
                        onClick = { navigator.navigate(s.route) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ music preferences

@Composable
private fun MusicPreferences(
    prefs: PreferencesOut?,
    ref: ReferenceOut?,
    error: ApiException?,
    onRetry: () -> Unit,
    onEdit: (PrefStep) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsGroup("Music preferences", modifier = modifier, footer = "These shape your mixes and suggestions.") {
        when {
            prefs != null && ref != null -> {
                val place = listOfNotNull(prefs.city?.takeIf { it.isNotBlank() }, ref.states.labelOf(prefs.regionCode)).joinToString(", ")
                val rows = listOf(
                    Triple(Icons.Rounded.Person, "Age group", ref.ageGroups.labelOf(prefs.ageGroup)) to PrefStep.About,
                    Triple(Icons.Rounded.LocationOn, "Location", place.ifEmpty { null }) to PrefStep.About,
                    Triple(Icons.Rounded.Translate, "Languages", ref.languages.labelsOf(prefs.languages).joinToString(", ").ifEmpty { null }) to PrefStep.Languages,
                    Triple(Icons.Rounded.MusicNote, "Genres", ref.genres.labelsOf(prefs.genres).joinToString(", ").ifEmpty { null }) to PrefStep.Sound,
                    Triple(Icons.Rounded.Public, "Regional music", ref.regionalStyles.labelsOf(prefs.regionalStyles).joinToString(", ").ifEmpty { null }) to PrefStep.Sound,
                    Triple(Icons.Rounded.AutoAwesome, "Favourite artists", prefs.artists.joinToString(", ").ifEmpty { null }) to PrefStep.Sound,
                    Triple(
                        Icons.Rounded.CalendarMonth,
                        "When you listen",
                        (ref.listeningTimes.labelsOf(prefs.listeningTimes) + ref.listeningContexts.labelsOf(prefs.listeningContexts)).joinToString(", ").ifEmpty { null },
                    ) to PrefStep.Times,
                )
                rows.forEachIndexed { i, (row, step) ->
                    val (icon, label, value) = row
                    if (i > 0) SettingsDivider()
                    SettingRow(
                        title = label,
                        icon = icon,
                        subtitle = value ?: "Not set",
                        onClick = { onEdit(step) },
                        trailing = { RowPillButton("Edit", onClick = { onEdit(step) }) },
                    )
                }
                SettingsDivider()
                SettingRow(title = "Listening time", icon = Icons.Rounded.Headphones, subtitle = listeningSummary(prefs.listening))
            }
            error != null -> ErrorState(error.message, onRetry = onRetry, offline = error.isOffline)
            else -> Column(Modifier.padding(Spacing.x4)) {
                repeat(4) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Spacing.x2)) {
                        SkeletonBox(Modifier.size(36.dp), TuneShapes.circle)
                        Spacer(Modifier.width(Spacing.x3))
                        Column(Modifier.weight(1f)) {
                            SkeletonBox(Modifier.fillMaxWidth(0.4f).height(14.dp), TuneShapes.xs)
                            Spacer(Modifier.height(6.dp))
                            SkeletonBox(Modifier.fillMaxWidth(0.7f).height(10.dp), TuneShapes.xs)
                        }
                    }
                }
            }
        }
    }
}

/** "3 h 20 min · 112 plays since 4 Jan 2026" (web formatListening). */
private fun listeningSummary(totals: ListeningTotals): String {
    val s = totals.seconds.coerceAtLeast(0)
    val time = when {
        s < 60 -> if (s > 0) "under a minute" else "nothing yet"
        s < 3600 -> "${(s + 30) / 60} min"
        else -> {
            val minutes = (s + 30) / 60
            val h = minutes / 60
            val m = minutes % 60
            if (m > 0) "$h h $m min" else "$h h"
        }
    }
    val plays = if (totals.plays > 0) " · ${totals.plays} ${if (totals.plays == 1) "play" else "plays"}" else ""
    val since = Format.parseServerTime(totals.since)?.let {
        " since " + DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()).withZone(ZoneId.systemDefault()).format(it)
    }.orEmpty()
    return time + plays + since
}
