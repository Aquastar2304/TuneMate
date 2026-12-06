package com.tunemate.app.ui.screens.insights

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.RecapOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.screens.library.hourLabel
import com.tunemate.app.ui.screens.library.listenTime
import com.tunemate.app.ui.screens.library.rememberRemote
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.NumeralStyle
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay

/**
 * Monthly recap story (F-100): a full-bleed navy page. The current month waits until its 28th
 * day, like the server's "recap ready" notification (a "Peek at it so far" button still shows
 * the numbers). A month with fewer than 5 plays (404 NO_RECAP) gets a friendly empty state.
 */
@Composable
fun RecapScreen(route: Route.Recap) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val zone = remember { userZone(container) }
    val valid = MONTH_PATTERN.matches(route.month)
    val waiting = valid && recapWaiting(route.month, zone)
    var peek by rememberSaveable { mutableStateOf(false) }

    // Light status-bar icons on this navy page are set by AppScaffold (route is Route.Recap).

    fun allInsights() {
        val entries = navigator.current.entries
        if (entries.getOrNull(entries.size - 2)?.route == Route.Insights) navigator.pop()
        else navigator.replace(Route.Insights)
    }

    Column(Modifier.fillMaxSize().background(TuneColors.Navy)) {
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuneIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = { navigator.pop() }, tint = TuneColors.OnNavy)
            Spacer(Modifier.weight(1f))
            TuneTextButton("All insights", { allInsights() }, color = TuneColors.Cream)
        }
        when {
            !valid -> NavyMessage(
                Icons.Rounded.CalendarMonth, "No recap for that month", "That doesn't look like a month.",
                "All insights", { allInsights() },
            )
            waiting && !peek -> NavyMessage(
                Icons.Rounded.HourglassTop,
                "Your ${monthName(route.month)} in Music is still being written",
                "This month isn't over yet. Your recap will be ready on ${monthName(route.month)} 28. Keep listening!",
                "Peek at it so far", { peek = true },
                secondaryLabel = "All insights", onSecondary = { allInsights() },
            )
            else -> RecapContent(route.month, soFar = waiting, onAllInsights = { allInsights() })
        }
    }
}

@Composable
private fun RecapContent(month: String, soFar: Boolean, onAllInsights: () -> Unit) {
    val container = LocalAppContainer.current
    val player = LocalPlayer.current
    val chrome = LocalChromePadding.current
    val listState = rememberLazyListState()
    val remote = rememberRemote("recap:$month") { container.api.recap(month) }
    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val data = remote.data
    val error = remote.error

    when {
        data == null && error != null -> {
            if (error.isNotFound) {
                NavyMessage(
                    Icons.Rounded.CalendarMonth, "Listen a bit more this month to get a recap",
                    "There isn't enough listening in ${monthName(month)} for a recap yet. It takes at least 5 plays.",
                    "All insights", onAllInsights,
                )
            } else {
                NavyMessage(
                    if (error.isOffline) Icons.Rounded.CloudOff else Icons.Rounded.ErrorOutline,
                    if (error.isOffline) "You're offline" else "Something went wrong",
                    error.message, "Try again", { remote.reload() },
                )
            }
        }
        data == null -> RecapSkeleton()
        else -> LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Spacing.gutter, end = Spacing.gutter, bottom = chrome.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.gridGap),
        ) {
            item(key = "hero") { RecapHero(data, soFar) }
            item(key = "minutes") {
                Reveal(0) {
                    Column(Modifier.padding(vertical = 12.dp)) {
                        Text("YOU LISTENED FOR", style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavyMuted)
                        Text(listenTime(data.totals.seconds), style = NumeralStyle, color = TuneColors.OnNavy)
                    }
                }
            }
            val facts = recapFacts(data)
            facts.chunked(2).forEachIndexed { row, pair ->
                item(key = "facts-$row") {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                        pair.forEachIndexed { i, (label, value) ->
                            Reveal(row * 2 + i + 1, Modifier.weight(1f)) { Fact(label, value) }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            data.topTracks.firstOrNull()?.let { top ->
                item(key = "top-song") {
                    Reveal(facts.size + 1) {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 12.dp).clip(TuneShapes.lg).background(TuneColors.OnNavy.copy(alpha = 0.08f)).padding(16.dp),
                        ) {
                            Text("YOUR SONG OF THE MONTH", style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavyMuted)
                            Spacer(Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Artwork(top.track.coverUrl, top.track.id, Modifier.size(104.dp), style = top.track.styles.firstOrNull(), shape = TuneShapes.md)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(top.track.title, style = MaterialTheme.typography.titleLarge, color = TuneColors.OnNavy, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(top.track.artist, style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavyMuted, maxLines = 1)
                                    Text("${top.plays} ${if (top.plays == 1) "play" else "plays"}", style = MaterialTheme.typography.labelMedium, color = TuneColors.Sage)
                                }
                            }
                            if (top.track.canPlay) {
                                Spacer(Modifier.height(12.dp))
                                PrimaryButton("Play your top songs", { player.playTracks(data.topTracks.map { it.track }, 0, "insights") }, icon = Icons.Rounded.PlayArrow)
                            }
                        }
                    }
                }
            }
            if (data.newArtists.isNotEmpty()) {
                item(key = "new") {
                    Section("New to you") {
                        NewArtists(data.newArtists, data.newArtistCount)
                    }
                }
            }
            if (data.topTracks.isNotEmpty()) {
                item(key = "songs") {
                    Section("Top songs") {
                        TopSongs(data.topTracks, playerState.item?.trackId, onNavy = true) { list, i -> player.playTracks(list, i, "insights") }
                    }
                }
            }
            if (data.topArtists.isNotEmpty()) {
                item(key = "artists") {
                    Section("Top artists") {
                        val max = data.topArtists.maxOf { it.seconds }.coerceAtLeast(1)
                        ShareBars(
                            data.topArtists.map { ShareRow(it.name, it.seconds.toFloat() / max, "${it.plays} plays") },
                            colors = ChartColors.OnNavy, summaryTitle = "Top artists",
                        )
                    }
                }
            }
            if (data.hours.isNotEmpty()) {
                item(key = "hours") {
                    Section("When you listened") {
                        BarChart(data.hours, data.hours.indices.map { hourLabel(it) }, "Listening by hour of the day", ::listenTime, every = 6, colors = ChartColors.OnNavy)
                    }
                }
            }
            if (data.weekdays.isNotEmpty()) {
                item(key = "weekdays") {
                    Section("Days of the week") {
                        BarChart(data.weekdays, WEEKDAYS.take(data.weekdays.size), "Listening by day of the week", ::listenTime, height = 100.dp, colors = ChartColors.OnNavy)
                    }
                }
            }
            if (data.genres.isNotEmpty()) {
                item(key = "genres") {
                    Section("Genres") {
                        StackedShareBar(data.genres.map { it.label.ifBlank { it.key } to it.share }, onNavy = true)
                    }
                }
            }
            if (data.languages.isNotEmpty()) {
                item(key = "languages") { Section("Languages") { Shares(data.languages, "Languages", onNavy = true) } }
            }
            if (data.regions.isNotEmpty()) {
                item(key = "regions") { Section("States") { Shares(data.regions, "States", onNavy = true) } }
            }
            item(key = "end") {
                Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = TuneColors.Sage)
                    Spacer(Modifier.height(8.dp))
                    val monthLabel = data.label.ifBlank { monthName(month) }
                    // The month is still running: "so far", not "that was" (QA screens D14).
                    Text(if (soFar) "Your $monthLabel so far." else "That was your $monthLabel.", style = MaterialTheme.typography.titleMedium, color = TuneColors.OnNavy, textAlign = TextAlign.Center)
                    TuneTextButton("All insights", onAllInsights, color = TuneColors.Cream)
                }
            }
        }
    }
}

private fun recapFacts(d: RecapOut): List<Pair<String, String>> = listOfNotNull(
    d.topTrackTitle?.let { "Your top song" to it },
    d.topArtist?.let { "Your top artist" to it },
    d.topGenre?.let { "Your top genre" to it },
    d.topLanguage?.let { "Your top language" to it },
    d.newArtistCount.takeIf { it > 0 }?.let { "Artists new to you" to "$it" },
    d.busiestWeekday?.let { "Your busiest day" to it },
    d.peakHour?.let { "You listened most at" to hourLabel(it) },
    "Songs you played" to "${d.totals.tracks}",
)

@Composable
private fun RecapHero(d: RecapOut, soFar: Boolean) {
    Reveal(0) {
        Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
            Text(d.label.uppercase(), style = MaterialTheme.typography.labelSmall, color = TuneColors.Sage)
            Spacer(Modifier.height(4.dp))
            Text(d.title.ifBlank { "Your ${monthName(d.month)} in Music" }, style = MaterialTheme.typography.displaySmall, color = TuneColors.OnNavy)
            Spacer(Modifier.height(8.dp))
            Text(
                "${d.totals.plays} plays · ${d.totals.tracks} songs · ${d.totals.daysActive} ${if (d.totals.daysActive == 1) "day" else "days"}",
                style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavyMuted,
            )
            if (soFar) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.clip(TuneShapes.pill).background(TuneColors.OnNavy.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.HourglassTop, null, tint = TuneColors.Sage, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("So far · the full recap is ready on the 28th", style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavy)
                }
            }
        }
    }
}

/** Fades and lifts its content in, [index] × 70 ms after the page appears. */
@Composable
private fun Reveal(index: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index.coerceAtMost(10) * 70L)
        anim.animateTo(1f, tween(Motion.LONG, easing = Motion.EmphasizedDecelerate))
    }
    Box(modifier.graphicsLayer { alpha = anim.value; translationY = (1f - anim.value) * 24.dp.toPx() }) { content() }
}

@Composable
private fun Fact(label: String, value: String) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(TuneShapes.md).background(TuneColors.OnNavy.copy(alpha = 0.08f)).padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavyMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, color = TuneColors.OnNavy, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = TuneColors.OnNavy)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewArtists(names: List<String>, count: Int) {
    val navigator = LocalNavigator.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { name ->
            TuneTextButton(name, { navigator.navigate(Route.Artist(name)) }, color = TuneColors.OnNavy,
                modifier = Modifier.clip(TuneShapes.pill).background(TuneColors.OnNavy.copy(alpha = 0.12f)))
        }
        if (count > names.size) {
            Text("+${count - names.size} more", style = MaterialTheme.typography.labelLarge, color = TuneColors.OnNavyMuted, modifier = Modifier.padding(10.dp))
        }
    }
}

@Composable
private fun NavyMessage(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(96.dp).clip(TuneShapes.circle).background(TuneColors.OnNavy.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = TuneColors.Sage, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TuneColors.OnNavy, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = TuneColors.OnNavyMuted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Box(Modifier.clip(TuneShapes.pill).background(TuneColors.Cream)) {
            TuneTextButton(actionLabel, onAction, color = TuneColors.Navy, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(8.dp))
            TuneTextButton(secondaryLabel, onSecondary, color = TuneColors.Cream)
        }
        Spacer(Modifier.height(64.dp))
    }
}

@Composable
private fun RecapSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
        SkeletonBox(Modifier.fillMaxWidth(0.3f).height(12.dp), TuneShapes.xs, dark = true)
        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(40.dp), TuneShapes.xs, dark = true)
        SkeletonBox(Modifier.fillMaxWidth(0.5f).height(52.dp), TuneShapes.xs, dark = true)
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                SkeletonBox(Modifier.weight(1f).height(96.dp), TuneShapes.md, dark = true)
                SkeletonBox(Modifier.weight(1f).height(96.dp), TuneShapes.md, dark = true)
            }
        }
    }
}
