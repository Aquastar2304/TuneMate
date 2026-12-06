package com.tunemate.app.ui.screens.insights

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.AppContainer
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.InsightsOut
import com.tunemate.app.core.net.Share
import com.tunemate.app.core.net.TrackPlays
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.screens.library.hourLabel
import com.tunemate.app.ui.screens.library.listenTime
import com.tunemate.app.ui.screens.library.rememberRemote
import com.tunemate.app.ui.theme.NumeralStyle
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val PERIODS = listOf("7d" to "7 days", "30d" to "30 days", "365d" to "Year", "all" to "All time")
internal val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
internal val MONTH_PATTERN = Regex("^\\d{4}-(0[1-9]|1[0-2])$")

/** The account's timezone (insights are in local time), falling back to the phone's. */
internal fun userZone(container: AppContainer): ZoneId =
    container.session.current?.user?.timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

/**
 * The server announces a month's recap only once that month is over or on its 28th day
 * ("this month is still going: wait for its end"). The app follows the same rule.
 */
internal fun recapWaiting(month: String, zone: ZoneId, now: ZonedDateTime = ZonedDateTime.now(zone)): Boolean =
    month == now.format(DateTimeFormatter.ofPattern("yyyy-MM")) && now.dayOfMonth < 28

internal fun monthName(month: String, style: TextStyle = TextStyle.FULL): String = runCatching {
    LocalDate.parse("$month-01").month.getDisplayName(style, Locale.getDefault())
}.getOrDefault(month)

internal fun monthYear(month: String): String = month.take(4)

/**
 * Listening insights (F-099): period chips, totals (time, plays, songs, artists, days, finished vs
 * skipped), top artist and top song cards, top songs (tap to play) and artists, charts by hour /
 * weekday / month (Canvas), genre / language / state shares with untagged notes, recap cards
 * (All time) → Recap(month), and a notice when personalisation is off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val chrome = LocalChromePadding.current
    var period by rememberSaveable { mutableStateOf("all") }
    val listState = rememberLazyListState()

    val prefs = rememberRemote("insights:prefs") { container.api.preferences() }
    val remote = rememberRemote("insights:$period") { container.api.insights(period) }
    val data = remote.data
    val zone = remember { userZone(container) }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader("Insights")
        TunePullToRefreshBox(
            isRefreshing = remote.refreshing,
            onRefresh = { remote.reload(pull = true); prefs.reload() },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + 16.dp),
            ) {
                item(key = "hero") {
                    Column(Modifier.padding(horizontal = Spacing.gutter)) {
                        Text("Your listening", style = MaterialTheme.typography.displaySmall, color = TuneColors.Navy)
                        val since = Format.parseServerTime(data?.since)
                        if (since != null && data != null) {
                            val date = since.atZone(zone).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
                            Text(
                                "Counted from $date · times in ${data.timezone.replace("_", " ")}",
                                style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                            )
                        }
                    }
                }
                item(key = "periods") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = Spacing.gutter, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(PERIODS, key = { it.first }) { (key, label) ->
                            TuneChip(label, period == key, { period = key })
                        }
                    }
                }
                item(key = "notice") {
                    val p = prefs.data
                    androidx.compose.animation.AnimatedVisibility(p != null && !p.personalisationEffective) {
                        Notice(
                            if (p?.personalisationLocked == "minor") "Listening isn't recorded for under-18 accounts, so there is nothing to count."
                            else "Personalisation is off, so new plays aren't recorded. Turn it on in Settings to count them.",
                        )
                    }
                }

                when {
                    data == null && remote.error != null -> item(key = "error") {
                        ErrorState(remote.error!!.message, onRetry = { remote.reload() }, offline = remote.error!!.isOffline)
                    }
                    data == null -> item(key = "skeleton") { InsightsSkeleton() }
                    else -> {
                        if (period == "all" && data.recapMonths.isNotEmpty()) {
                            item(key = "recaps") {
                                RecapRow(data.recapMonths.take(6), zone) { navigator.navigate(Route.Recap(it)) }
                            }
                        }
                        if (data.totals.plays == 0) {
                            item(key = "empty") {
                                EmptyState(
                                    Icons.Rounded.BarChart,
                                    if (period == "all") "Nothing counted yet" else "Nothing in this period",
                                    if (period == "all") "Play some music. Every song you play is counted here, from now on." else "Try a longer period.",
                                    if (period == "all") null else "Show all time",
                                    if (period == "all") null else ({ period = "all" }),
                                )
                            }
                        } else {
                            item(key = "content-$period") {
                                AnimatedContent(data, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }, label = "insights") { d ->
                                    InsightsBody(d)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Notice(text: String) {
    Row(
        Modifier.padding(horizontal = Spacing.gutter).padding(bottom = 16.dp).fillMaxWidth()
            .clip(TuneShapes.md).background(TuneColors.Cream).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Info, null, tint = TuneColors.Navy, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TuneColors.Navy)
    }
}

@Composable
private fun RecapRow(months: List<String>, zone: ZoneId, onOpen: (String) -> Unit) {
    Column(Modifier.padding(bottom = 20.dp)) {
        Text("Monthly recaps", style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, modifier = Modifier.padding(horizontal = Spacing.gutter))
        Spacer(Modifier.height(Spacing.headerToContent))
        LazyRow(contentPadding = PaddingValues(horizontal = Spacing.gutter), horizontalArrangement = Arrangement.spacedBy(Spacing.railGap)) {
            items(months, key = { it }) { m ->
                val waiting = recapWaiting(m, zone)
                val interaction = remember { MutableInteractionSource() }
                Column(
                    Modifier.width(200.dp).height(120.dp).pressScale(interaction).clip(TuneShapes.lg)
                        .background(if (waiting) TuneColors.Ocean else TuneColors.Navy)
                        .clickable(interaction, androidx.compose.material3.ripple()) { onOpen(m) }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (waiting) Icons.Rounded.HourglassTop else Icons.Rounded.AutoAwesome, null, tint = TuneColors.Sage, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TuneColors.OnNavyMuted)
                    }
                    Column {
                        Text("Your ${monthName(m)} in Music", style = MaterialTheme.typography.titleMedium, color = TuneColors.OnNavy, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (waiting) "In progress · ready on the 28th" else "${monthName(m)} ${monthYear(m)} recap",
                            style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavyMuted, maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightsBody(d: InsightsOut) {
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val t = d.totals
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
        // Big tile: listened time.
        SurfaceCard(Modifier.fillMaxWidth(), padding = 20.dp) {
            Column {
                Text("LISTENED", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
                Text(listenTime(t.seconds), style = NumeralStyle, color = TuneColors.Navy)
                Text(
                    "${t.plays} plays across ${t.daysActive} ${if (t.daysActive == 1) "day" else "days"}",
                    style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
            SmallStat("${t.tracks}", "different songs", Modifier.weight(1f))
            SmallStat("${t.artists}", "artists", Modifier.weight(1f))
            SmallStat("${t.daysActive}", "days you listened", Modifier.weight(1f))
        }
        // Finished vs skipped ring + top artist card (masonry pair).
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
            val ended = t.completes + t.skips
            SurfaceCard(Modifier.weight(1f).fillMaxHeight()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("PLAYED TO THE END", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    val frac = if (ended > 0) t.completes.toFloat() / ended else 0f
                    RingStat(frac, if (ended > 0) "${Math.round(frac * 100)}%" else "–")
                    Spacer(Modifier.height(8.dp))
                    Text("${t.completes} finished · ${t.skips} skipped", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 2)
                }
            }
            val topArtist = d.topArtists.firstOrNull()
            SurfaceCard(Modifier.weight(1f).fillMaxHeight(), onClick = topArtist?.let { a -> { navigator.navigate(Route.Artist(a.name)) } }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("TOP ARTIST", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    if (topArtist != null) {
                        Artwork(null, topArtist.name.hashCode().toLong(), Modifier.size(88.dp), shape = TuneShapes.circle)
                        Spacer(Modifier.height(8.dp))
                        Text(topArtist.name, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${topArtist.plays} plays", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
                    } else {
                        Text("Nothing yet", style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
                    }
                }
            }
        }
        // Top song hero card.
        d.topTracks.firstOrNull()?.let { top ->
            val playable = d.topTracks.map { it.track }
            SurfaceCard(Modifier.fillMaxWidth(), onClick = if (top.track.canPlay) ({ player.playTracks(playable, 0, "insights") }) else null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(top.track.coverUrl, top.track.id, Modifier.size(88.dp), style = top.track.styles.firstOrNull(), shape = TuneShapes.sm)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("TOP SONG", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
                        Text(top.track.title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${top.track.artist} · ${top.plays} plays", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        Card("Top songs") {
            TopSongs(d.topTracks.take(5), playerState.item?.trackId) { list, i -> player.playTracks(list, i, "insights") }
        }
        Card("Top artists") {
            if (d.topArtists.isEmpty()) Muted("Nothing yet.")
            else {
                val max = d.topArtists.maxOf { it.seconds }.coerceAtLeast(1)
                ShareBars(
                    d.topArtists.map { a -> ShareRow(a.name, a.seconds.toFloat() / max, "${a.plays} plays") { navigator.navigate(Route.Artist(a.name)) } },
                    summaryTitle = "Top artists",
                )
            }
        }
        if (d.hours.isNotEmpty()) {
            Card("When you listen") {
                BarChart(d.hours, d.hours.indices.map { hourLabel(it) }, "Listening by hour of the day", ::listenTime, every = 6)
            }
        }
        if (d.weekdays.isNotEmpty()) {
            Card("Days of the week") {
                BarChart(d.weekdays, WEEKDAYS.take(d.weekdays.size), "Listening by day of the week", ::listenTime, height = 100.dp)
            }
        }
        if (d.months.size > 1) {
            Card("Month by month") {
                BarChart(
                    d.months.map { it.seconds }, d.months.map { monthName(it.month, TextStyle.SHORT) },
                    "Listening by month", ::listenTime, height = 100.dp,
                    every = if (d.months.size > 8) 2 else 1,
                )
            }
        }
        Card("Genres") {
            if (d.genres.isEmpty()) Muted("Nothing yet.")
            else {
                StackedShareBar(d.genres.map { it.label.ifBlank { it.key } to it.share })
                Spacer(Modifier.height(14.dp))
                Shares(d.genres, "Genres")
            }
        }
        Card("Languages") {
            Shares(d.languages, "Languages")
            UntaggedNote(d.untaggedLanguageSeconds, t.seconds, "language")
        }
        Card("States") {
            Shares(d.regions, "States")
            UntaggedNote(d.untaggedRegionSeconds, t.seconds, "state")
        }
    }
}

@Composable
internal fun TopSongs(items: List<TrackPlays>, currentId: Long?, onNavy: Boolean = false, onPlay: (List<com.tunemate.app.core.net.TrackOut>, Int) -> Unit) {
    if (items.isEmpty()) {
        Muted("Nothing yet.", onNavy)
        return
    }
    val tracks = items.map { it.track }
    Column {
        items.forEachIndexed { i, item ->
            TrackRow(
                track = item.track,
                onClick = { onPlay(tracks, i) },
                isCurrent = currentId == item.track.id,
                meta = "#${i + 1} · ${item.track.artist} · ${item.plays} ${if (item.plays == 1) "play" else "plays"}",
                textColor = if (onNavy) TuneColors.OnNavy else TuneColors.Navy,
                secondaryColor = if (onNavy) TuneColors.OnNavyMuted else TuneColors.TextSecondary,
            )
        }
    }
}

@Composable
internal fun Shares(rows: List<Share>, title: String, onNavy: Boolean = false) {
    if (rows.isEmpty()) {
        Muted("Nothing yet.", onNavy)
        return
    }
    val max = rows.maxOf { it.seconds }.coerceAtLeast(1)
    ShareBars(
        rows.map { ShareRow(it.label.ifBlank { it.key }, it.seconds.toFloat() / max, pct(it.share)) },
        colors = if (onNavy) ChartColors.OnNavy else ChartColors.Light,
        summaryTitle = title,
    )
}

@Composable
private fun UntaggedNote(untagged: Long, total: Long, what: String) {
    if (untagged <= 0) return
    Spacer(Modifier.height(10.dp))
    Muted("${listenTime(untagged)} of ${listenTime(total)} was music with no $what recorded, so it isn't counted here.")
}

@Composable
internal fun Muted(text: String, onNavy: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = if (onNavy) TuneColors.OnNavyMuted else TuneColors.TextSecondary)
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth().padding(top = 6.dp), padding = 16.dp) {
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SmallStat(value: String, label: String, modifier: Modifier) {
    SurfaceCard(modifier, padding = 14.dp) {
        Column {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = TuneColors.Navy, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 2)
        }
    }
}

@Composable
private fun InsightsSkeleton() {
    Column(Modifier.padding(horizontal = Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
        SkeletonBox(Modifier.fillMaxWidth().height(128.dp), TuneShapes.md)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
            repeat(3) { SkeletonBox(Modifier.weight(1f).height(84.dp), TuneShapes.md) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
            repeat(2) { SkeletonBox(Modifier.weight(1f).aspectRatio(0.9f), TuneShapes.md) }
        }
        SkeletonBox(Modifier.fillMaxWidth().height(180.dp), TuneShapes.md)
        Box(Modifier.height(8.dp))
    }
}
