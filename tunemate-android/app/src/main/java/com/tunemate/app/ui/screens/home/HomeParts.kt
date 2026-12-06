package com.tunemate.app.ui.screens.home

import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.Mix
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.net.RecentItem
import com.tunemate.app.navigation.HashLinks
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Navigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.navigation.Tab
import com.tunemate.app.notifications.openExactAlarmSettings
import com.tunemate.app.notifications.rememberNotificationPermission
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.HorizontalRail
import com.tunemate.app.ui.components.MixCard
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TonalButton
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.animation.core.tween

/* Pieces shared by Home, For You, Recently played and Notifications (all owned by the home area). */

/** Pull-to-refresh wrapper with the indicator below the status bar, in theme colours. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TuneRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    /** True when the box starts under the status bar (no header above it). */
    insetIndicator: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    TunePullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = { shown ->
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = shown,
                modifier = Modifier.align(Alignment.TopCenter)
                    .then(if (insetIndicator) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier),
                containerColor = TuneColors.Surface,
                color = TuneColors.Navy,
            )
        },
        content = content,
    )
}

/** The current time, ticking every [everyMs] so countdowns and the 4.5-hour window stay fresh. */
@Composable
fun rememberNowMs(everyMs: Long = 15_000L): State<Long> = produceState(System.currentTimeMillis(), everyMs) {
    while (true) {
        delay(everyMs)
        value = System.currentTimeMillis()
    }
}

/** (current track id, is playing), without recomposing on every position tick. */
@Composable
fun rememberPlayingTrack(): State<Pair<Long?, Boolean>> {
    val player = LocalPlayer.current
    val flow = remember(player) {
        player.state
            .map { s -> (if (s.item?.isRecording == true) null else s.item?.trackId) to s.isPlaying }
            .distinctUntilChanged()
    }
    return flow.collectAsState(initial = null to false)
}

/**
 * Opens a server link ("#/mix/reco:x", "#/hobby/12", "#/"...) as a screen. Tab roots switch tabs
 * instead of pushing a duplicate.
 */
fun openServerLink(navigator: Navigator, link: String, hasSavedReview: Boolean) {
    when (val route = HashLinks.toRoute(link, hasSavedReview)) {
        Route.Home -> navigator.selectTab(Tab.Home)
        Route.ForYou -> navigator.selectTab(Tab.ForYou)
        Route.Library -> navigator.selectTab(Tab.Library)
        Route.Record -> navigator.selectTab(Tab.Record)
        is Route.Search -> if (route.query.isBlank()) navigator.selectTab(Tab.Search) else navigator.navigate(route)
        else -> navigator.navigate(route)
    }
}

/** Bell with an unread badge (navy circle, "9+" cap). */
@Composable
fun NotificationBell(unread: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        TuneIconButton(
            if (unread > 0) Icons.Rounded.Notifications else Icons.Rounded.NotificationsNone,
            if (unread > 0) "Notifications, $unread unread" else "Notifications",
            onClick = onClick,
        )
        if (unread > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-6).dp, y = 6.dp)
                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(TuneShapes.pill)
                    .background(TuneColors.Fill)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (unread > 9) "9+" else "$unread", style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavy)
            }
        }
    }
}

/**
 * "Turn on reminders" (F-035): shown while notifications are not allowed, unless the user closed it
 * (persisted) or turned reminders off. When notifications are allowed but exact alarms are not, it
 * offers the exact-times setting instead (only when there are timed hobbies).
 */
@Composable
fun RemindersCard(hasTimedHobbies: Boolean, modifier: Modifier = Modifier) {
    val container = LocalAppContainer.current
    val toast = LocalToast.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hidden by container.settings.hideRemindersCard.collectAsState(initial = true)
    val off by container.settings.remindersOff.collectAsState(initial = true)
    val permission = rememberNotificationPermission()
    val exactState = produceState(container.reminders.canScheduleExact(), permission.granted) {
        value = container.reminders.canScheduleExact()
    }
    LifecycleResumeEffect(permission) {
        permission.refresh()
        onPauseOrDispose { }
    }
    val needsPermission = !permission.granted
    val needsExact = permission.granted && hasTimedHobbies && !exactState.value
    val visible = !hidden && !off && (needsPermission || needsExact)

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(Motion.SHORT)) + expandVertically(tween(Motion.MEDIUM)),
        exit = fadeOut(tween(Motion.SHORT)) + shrinkVertically(tween(Motion.MEDIUM)),
    ) {
        Box(Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x2)) {
            SurfaceCard(Modifier.fillMaxWidth(), outlined = true) {
                Column {
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier.size(44.dp).clip(TuneShapes.circle).background(TuneColors.Cream),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (needsExact) Icons.Rounded.Schedule else Icons.Rounded.NotificationsActive,
                                null, tint = TuneColors.Navy,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (needsExact) "Allow exact reminder times" else "Turn on reminders",
                                style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                if (needsExact) "So TuneMate can nudge you right when a hobby window opens, not a few minutes late."
                                else "TuneMate can nudge you when a hobby window opens.",
                                style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
                            )
                        }
                        TuneIconButton(
                            Icons.Rounded.Close, "Close", size = 36.dp, iconSize = 18.dp,
                            onClick = { scope.launch { container.settings.setHideRemindersCard(true) } },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (needsExact) {
                        TonalButton("Open settings", onClick = { openExactAlarmSettings(context) })
                    } else {
                        PrimaryButton(
                            if (permission.permanentlyDenied) "Open notification settings" else "Enable notifications",
                            onClick = {
                                if (permission.permanentlyDenied) {
                                    permission.openSettings()
                                } else {
                                    permission.request { ok ->
                                        if (ok) {
                                            toast.show("Reminders are on", ToastKind.Ok)
                                            scope.launch { container.hobbies.syncReminders() }
                                        } else if (permission.permanentlyDenied) {
                                            toast.show("Notifications are blocked. You can allow them in system settings.", ToastKind.Warn)
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * A reminder that was due within the last hour but never reached the phone (RM-03: a force-stop
 * cancels the app's alarms without a broadcast). Found at app start; "Play now" opens the hobby
 * playlist and starts it, Close forgets it. It disappears by itself an hour after its time.
 */
@Composable
fun MissedReminderCard(modifier: Modifier = Modifier) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val missed by container.reminders.missed.collectAsState()
    val nowMs by rememberNowMs()
    val m = missed
    val visible = m != null && nowMs - m.atMs <= com.tunemate.app.notifications.ReminderMath.MISSED_WINDOW_MS
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(Motion.SHORT)) + expandVertically(tween(Motion.MEDIUM)),
        exit = fadeOut(tween(Motion.SHORT)) + shrinkVertically(tween(Motion.MEDIUM)),
    ) {
        val item = m ?: return@AnimatedVisibility
        val time = remember(item.atMs) {
            java.time.Instant.ofEpochMilli(item.atMs).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                .format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))
        }
        Box(Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x2)) {
            SurfaceCard(Modifier.fillMaxWidth(), outlined = true) {
                Column {
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier.size(44.dp).clip(TuneShapes.circle).background(TuneColors.Cream),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.NotificationsActive, null, tint = TuneColors.Navy) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "MISSED REMINDER · $time",
                                style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary,
                            )
                            Text(
                                item.activity.replaceFirstChar { it.titlecase() }.ifBlank { "Your hobby" },
                                style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "TuneMate was closed, so this reminder could not appear.",
                                style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
                            )
                        }
                        TuneIconButton(
                            Icons.Rounded.Close, "Close", size = 36.dp, iconSize = 18.dp,
                            onClick = { container.reminders.clearMissed() },
                        )
                    }
                    if (item.playlistId > 0) {
                        Spacer(Modifier.height(12.dp))
                        PrimaryButton("Play now", onClick = {
                            container.reminders.clearMissed()
                            navigator.navigate(Route.HobbyPlaylist(item.playlistId))
                            navigator.requestAutoplay(item.playlistId)
                        })
                    }
                }
            }
        }
    }
}

/** "Up next": the nearest timed hobby with a live countdown and "Open playlist". */
@Composable
fun UpNextCard(hobby: HobbyOut, minutes: Int, playlist: PlaylistOut?, onOpen: (PlaylistOut) -> Unit, modifier: Modifier = Modifier) {
    SurfaceCard(modifier.fillMaxWidth(), color = TuneColors.Cream, onClick = playlist?.let { p -> { onOpen(p) } }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(playlist?.coverUrl, playlist?.id ?: (hobby.id ?: 0L), Modifier.size(56.dp), shape = TuneShapes.sm)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "UP NEXT · " + HobbyTime.formatGap(minutes).uppercase(),
                    style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary,
                )
                Text(
                    hobby.activity.replaceFirstChar { it.titlecase() },
                    style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    // Two lines with an ellipsis: at large font sizes one line cut the mood off with
                    // no hint (QA screens D15). Mood shown by name, not as a slug.
                    listOf(HobbyTime.window(hobby), com.tunemate.app.ui.screens.hobby.HobbyVocab.moodLabel(hobby.mood))
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (playlist != null) {
                Spacer(Modifier.width(8.dp))
                PrimaryButton("Open", onClick = { onOpen(playlist) })
            }
        }
    }
}

/** The tint of the n-th mix card. */
fun mixTint(index: Int): Color = listOf(TuneColors.Fill, TuneColors.Ocean, TuneColors.Teal, TuneColors.Plum)[index % 4]

/** A row of mix cards; tap opens Route.Mix("$prefix:<key>"), the play circle plays the mix. */
@Composable
fun MixRail(mixes: List<Mix>, prefix: String, modifier: Modifier = Modifier, tintOffset: Int = 0) {
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    HorizontalRail(modifier) {
        items(mixes.size, key = { "$prefix:${mixes[it].key}" }) { i ->
            val mix = mixes[i]
            MixCard(
                title = mix.title,
                subtitle = if (mix.now) "Now · ${mix.subtitle}" else mix.subtitle,
                covers = mixCovers(mix),
                tint = mixTint(i + tintOffset),
                onClick = { navigator.navigate(Route.Mix("$prefix:${mix.key}")) },
                onPlay = {
                    val playable = mix.tracks.filter { it.canPlay }
                    if (playable.isEmpty()) toast.show("Nothing playable in this mix yet", ToastKind.Warn)
                    else player.playTracks(playable, 0, mixContext(mix))
                },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

/** Skeleton for a mix rail. */
@Composable
fun MixRailSkeleton() {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), horizontalArrangement = Arrangement.spacedBy(Spacing.railGap)) {
        SkeletonBox(Modifier.size(280.dp, 180.dp), TuneShapes.lg)
        SkeletonBox(Modifier.size(280.dp, 180.dp), TuneShapes.lg)
    }
}

/** Skeleton for a rail of square tiles. */
@Composable
fun TileRailSkeleton(size: Dp = 128.dp) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), horizontalArrangement = Arrangement.spacedBy(Spacing.railGap)) {
        repeat(3) {
            Column(Modifier.width(size)) {
                SkeletonBox(Modifier.size(size), TuneShapes.md)
                Spacer(Modifier.height(8.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.8f).height(12.dp), TuneShapes.xs)
            }
        }
    }
}

private fun recentIcon(kind: String?): ImageVector = when (kind) {
    "liked" -> Icons.Rounded.Favorite
    "mix" -> Icons.Rounded.AutoAwesome
    "regional" -> Icons.Rounded.Place
    "downloads" -> Icons.Rounded.Download
    "mood" -> Icons.Rounded.MusicNote
    else -> Icons.AutoMirrored.Rounded.QueueMusic
}

/** One "Jump back in" tile: a song (plays) or a collection (opens its link). */
@Composable
fun JumpBackTile(item: RecentItem, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 128.dp) {
    val interaction = remember { MutableInteractionSource() }
    val track = item.track
    val title = track?.title ?: item.title.orEmpty()
    val subtitle = track?.artist ?: item.subtitle
    Column(modifier.width(size).pressScale(interaction).clickable(interaction, null, onClick = onClick)) {
        Box(Modifier.size(size)) {
            when {
                track != null -> Artwork(track.coverUrl, track.id, Modifier.fillMaxSize(), style = track.styles.firstOrNull(), shape = TuneShapes.md)
                item.coverUrl != null -> Artwork(item.coverUrl, DisplayOrder.hashString(item.key ?: title), Modifier.fillMaxSize(), shape = TuneShapes.md)
                else -> Box(
                    Modifier.fillMaxSize().clip(TuneShapes.md).background(if (item.icon == "liked") TuneColors.Primary else TuneColors.Sage),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        recentIcon(item.icon), null,
                        tint = if (item.icon == "liked") TuneColors.OnNavy else TuneColors.Navy,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Activity tiles from the web Browse page (id, label, mood). */
data class Activity(val id: String, val label: String, val mood: String)

val ACTIVITIES: List<Activity> = listOf(
    Activity("studying", "Studying", "focus"),
    Activity("coding", "Coding", "focus"),
    Activity("working", "Working", "focus"),
    Activity("gym", "Gym", "energetic"),
    Activity("running", "Running", "energetic"),
    Activity("walking", "Walking", "uplifting"),
    Activity("meditation", "Meditation", "calm"),
    Activity("sleeping", "Sleeping", "calm"),
    Activity("creating", "Creating", "calm-creative"),
)

/** A wide shortcut row (Explore India, monthly recap, Recently played). */
@Composable
fun ShortcutCard(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = TuneColors.Surface,
    contentColor: Color = TuneColors.Navy,
    secondaryColor: Color = TuneColors.TextSecondary,
) {
    SurfaceCard(modifier.fillMaxWidth(), onClick = onClick, color = color, outlined = color == TuneColors.Surface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(TuneShapes.circle).background(if (color == TuneColors.Fill) TuneColors.OnNavy.copy(alpha = 0.14f) else TuneColors.Cream),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = contentColor) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = secondaryColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = contentColor)
        }
    }
}
