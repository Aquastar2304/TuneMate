package com.tunemate.app.ui.screens.record

import androidx.compose.foundation.border
import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.RecordingOut
import com.tunemate.app.record.RecordPhase
import com.tunemate.app.record.RecordUiState
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.player.rememberSpinAngle
import com.tunemate.app.ui.theme.Manrope
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Text, icons and the disc's tick marks: the theme's main text colour. */
private val Ink: Color get() = TuneColors.Navy

private val HeroTitle: TextStyle
    get() = TextStyle(fontFamily = Manrope.family, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-1).sp)

// ============================================================================ home (not recording)

/**
 * The Record tab when nothing is being recorded (the voice-memo reference): a big title, the
 * saved recordings as a stack of discs (swipe up for the next one; the playing disc turns), and
 * a dark dock at the bottom holding the record button.
 */
@Composable
internal fun RecordHome(
    state: RecordUiState,
    recordings: List<RecordingOut>,
    loading: Boolean,
    topContent: @Composable () -> Unit,
    onRecord: () -> Unit,
    onPlay: (RecordingOut) -> Unit,
    onMore: () -> Unit,
    onInfo: () -> Unit,
    bottomPadding: Dp,
) {
    Column(Modifier.fillMaxSize().background(Backdrop.page).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.x2, top = Spacing.x5, bottom = Spacing.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "RECORDED SONGS",
                style = HeroTitle.copy(color = Ink),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = 40.sp, stepSize = 1.sp),
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onInfo)
                    .semantics { contentDescription = "About recording" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Info, null, tint = TuneColors.TextSecondary) }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) { topContent() }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            DiscStack(recordings = recordings, loading = loading, onPlay = onPlay, onMore = onMore)
        }
        RecordDock(
            enabled = state.phase != RecordPhase.Saving && state.phase != RecordPhase.Loading,
            onRecord = onRecord,
            bottomPadding = bottomPadding,
        )
    }
}

/**
 * Saved recordings as discs, one under the other: the current one full size, the next two
 * peeking out below it, smaller and fainter. Swipe up to bring the next one forward.
 */
@Composable
private fun DiscStack(recordings: List<RecordingOut>, loading: Boolean, onPlay: (RecordingOut) -> Unit, onMore: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val disc = min(maxWidth * 0.84f, maxHeight * 0.74f)
        if (recordings.isEmpty()) {
            Box(Modifier.padding(top = ((maxHeight - disc) / 2).coerceAtLeast(0.dp)).size(disc), contentAlignment = Alignment.Center) {
                DiscFace(spin = 0f, peaks = emptyList(), ticksAlpha = 0.5f) {
                    Text(
                        if (loading) "Loading your recordings…" else "No recordings yet",
                        style = MaterialTheme.typography.titleMedium, color = Ink, textAlign = TextAlign.Center,
                    )
                    if (!loading) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Tap the red button to record\nmusic playing around you.",
                            style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            return@BoxWithConstraints
        }
        val pager = rememberPagerState { recordings.size }
        // A new recording (newest first in the list) comes to the front by itself.
        val newestId = recordings.first().id
        val shownNewest = remember { longArrayOf(newestId) }
        LaunchedEffect(newestId) {
            if (shownNewest[0] != newestId) {
                shownNewest[0] = newestId
                pager.animateScrollToPage(0)
            }
        }
        val titleSpace = 36.dp
        // Centre the whole group (name + front disc + the discs peeking below) vertically.
        val peeks = (recordings.size - 1).coerceIn(0, 2)
        val group = titleSpace + Spacing.x2 + disc * (1f + 0.11f * peeks)
        val topGap = ((maxHeight - group) / 2).coerceAtLeast(0.dp)
        val bottomPad = (maxHeight - topGap - titleSpace - Spacing.x2 - disc).coerceAtLeast(0.dp)
        // The name of the disc in front, above the stack (not on the disc face).
        val front = recordings.getOrNull(pager.currentPage)
        AnimatedContent(
            targetState = front?.title?.ifBlank { "Recording" }.orEmpty(),
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
            label = "discTitle",
            modifier = Modifier.fillMaxWidth().padding(top = topGap).height(titleSpace)
                .padding(horizontal = Spacing.gutter),
            contentAlignment = Alignment.Center,
        ) { title ->
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Ink, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().padding(top = topGap + titleSpace),
            contentPadding = PaddingValues(top = Spacing.x2, bottom = bottomPad),
            beyondViewportPageCount = 3,
            key = { recordings[it].id },
        ) { page ->
            val rec = recordings[page]
            Box(
                Modifier
                    .fillMaxWidth()
                    .zIndex(-abs((pager.currentPage - page).toFloat()))
                    .graphicsLayer {
                        // 0 = in front; negative = waiting below (-1 next, -2 after); positive = swiped away.
                        val o = (pager.currentPage - page) + pager.currentPageOffsetFraction
                        val discPx = disc.toPx()
                        if (o < 0f) {
                            val a = -o
                            // Each waiting disc peeks out a little further below the one in front
                            // (about 11% of a disc each), shrinking and fading with distance.
                            val s = 1f - 0.16f * a.coerceAtMost(2.6f)
                            val top = discPx * (0.5f + 0.11f * a - 0.5f * s)
                            translationY = top - a * discPx
                            scaleX = s
                            scaleY = s
                            alpha = (1f - 0.3f * a).coerceIn(0f, 1f)
                        } else {
                            alpha = (1f - o * 1.4f).coerceIn(0f, 1f)
                            val s = 1f + 0.06f * o
                            scaleX = s
                            scaleY = s
                        }
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                RecordingDisc(rec = rec, size = disc, front = page == pager.currentPage, onPlay = { onPlay(rec) }, onMore = onMore)
            }
        }
    }
}

/** One saved recording as a disc: title, play / pause with 10 s skips, time, and more. */
@Composable
private fun RecordingDisc(rec: RecordingOut, size: Dp, front: Boolean, onPlay: () -> Unit, onMore: () -> Unit) {
    val player = LocalPlayer.current
    val live by player.state.collectAsState()
    val item = live.item
    val isThis = item?.isRecording == true && item.recordingId == rec.id
    val playing = isThis && (live.isPlaying || (live.isBuffering && live.playWhenReady))
    val angle by rememberSpinAngle(playing, 40f)
    // Discs waiting behind show only their title (like the reference) and take no touches.
    Box(
        Modifier.size(size).then(if (front) Modifier else Modifier.clearAndSetSemantics { }),
        contentAlignment = Alignment.Center,
    ) {
        DiscFace(spin = angle, peaks = rec.peaks, ticksAlpha = if (front) 1f else 0.7f) {
            // Discs waiting behind are plain discs: no name, no buttons.
            if (!front) return@DiscFace
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                SkipKey(Icons.Rounded.Replay10, "Back 10 seconds", enabled = isThis) { player.seekTo(live.positionMs - 10_000) }
                val interaction = remember { MutableInteractionSource() }
                Box(
                    Modifier.size(72.dp).pressScale(interaction).clip(CircleShape).background(TuneColors.Primary)
                        .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button) {
                            if (isThis) player.toggle() else onPlay()
                        }
                        .semantics { contentDescription = if (playing) "Pause ${rec.title}" else "Play ${rec.title}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(36.dp))
                }
                SkipKey(Icons.Rounded.Forward10, "Forward 10 seconds", enabled = isThis) { player.seekTo(live.positionMs + 10_000) }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                Format.duration(if (isThis) live.positionMs else rec.durationMs),
                style = MaterialTheme.typography.labelLarge, color = TuneColors.TextSecondary,
            )
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onMore)
                    .semantics { contentDescription = "All recordings: rename, versions, delete" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.MoreHoriz, null, tint = Ink) }
        }
    }
}

@Composable
private fun SkipKey(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (enabled) Ink else Ink.copy(alpha = 0.3f), modifier = Modifier.size(26.dp))
    }
}

/**
 * The disc itself: a white face with a ring of tick marks and, inside it, a ring drawn from the
 * recording's own waveform peaks. The rings turn by [spin] degrees; the [content] stays upright.
 */
@Composable
private fun DiscFace(spin: Float, peaks: List<Double>, ticksAlpha: Float, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize()
            .shadow(18.dp, CircleShape, ambientColor = TuneColors.ShadowSpot, spotColor = TuneColors.ShadowSpot)
            .clip(CircleShape).background(TuneColors.Surface)
            .border(1.dp, TuneColors.Taupe, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = spin }) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f
            val ticks = 120
            for (i in 0 until ticks) {
                val a = (i.toFloat() / ticks) * 2f * Math.PI.toFloat()
                val long = i % 10 == 0
                val outer = r - 6.dp.toPx()
                val inner = outer - (if (long) 12.dp else 6.dp).toPx()
                drawLine(
                    Ink.copy(alpha = (if (long) 0.45f else 0.18f) * ticksAlpha),
                    Offset(c.x + cos(a) * inner, c.y + sin(a) * inner),
                    Offset(c.x + cos(a) * outer, c.y + sin(a) * outer),
                    strokeWidth = (if (long) 1.6f else 1f).dp.toPx(), cap = StrokeCap.Round,
                )
            }
            if (peaks.isNotEmpty()) {
                val bars = 90
                val base = r - 26.dp.toPx()
                val maxLen = 14.dp.toPx()
                for (i in 0 until bars) {
                    val v = peaks[(i * peaks.size / bars).coerceIn(0, peaks.lastIndex)].toFloat().coerceIn(0f, 1f)
                    val a = (i.toFloat() / bars) * 2f * Math.PI.toFloat()
                    val len = 2.dp.toPx() + v * maxLen
                    drawLine(
                        TuneColors.TextSecondary.copy(alpha = 0.7f * ticksAlpha),
                        Offset(c.x + cos(a) * base, c.y + sin(a) * base),
                        Offset(c.x + cos(a) * (base - len), c.y + sin(a) * (base - len)),
                        strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                    )
                }
            }
            // A small marker so the turning reads even on a quiet recording.
            drawCircle(Ink.copy(alpha = 0.6f * ticksAlpha), radius = 3.dp.toPx(), center = Offset(c.x, c.y - r + 22.dp.toPx()))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

/** The dark dock with a raised notch holding the red record button (the voice-memo reference). */
@Composable
private fun RecordDock(enabled: Boolean, onRecord: () -> Unit, bottomPadding: Dp) {
    val notch = 54.dp
    Box(Modifier.fillMaxWidth().height(150.dp + bottomPadding)) {
        Canvas(Modifier.fillMaxSize()) {
            val top = notch.toPx() * 0.62f
            val cx = size.width / 2f
            val bump = notch.toPx() * 1.25f
            val path = Path().apply {
                moveTo(0f, top + 24.dp.toPx())
                quadraticTo(0f, top, 24.dp.toPx(), top)
                lineTo(cx - bump * 1.35f, top)
                cubicTo(cx - bump * 0.75f, top, cx - bump * 0.85f, 0f, cx, 0f)
                cubicTo(cx + bump * 0.85f, 0f, cx + bump * 0.75f, top, cx + bump * 1.35f, top)
                lineTo(size.width - 24.dp.toPx(), top)
                quadraticTo(size.width, top, size.width, top + 24.dp.toPx())
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(path, TuneColors.Cream)
        }
        Column(Modifier.fillMaxWidth().offset(y = (-18).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            RecordButton(enabled = enabled, onClick = onRecord, label = "Record a new song")
            Spacer(Modifier.height(Spacing.x2))
            Text(
                "Tap to record a new song",
                style = MaterialTheme.typography.labelLarge, color = TuneColors.TextSecondary,
            )
        }
    }
}

// ============================================================================ live (recording)

/**
 * While recording (the second voice-memo reference): a light screen with the big clock, the live
 * waveform from the microphone, pause / resume in the middle, discard on the left and done (tick)
 * on the right. Also shows the countdown and the clean-up progress.
 */
@Composable
internal fun LiveRecorder(
    state: RecordUiState,
    elapsedFlow: StateFlow<Long>,
    levelsFlow: StateFlow<FloatArray>,
    onPauseResume: () -> Unit,
    onDone: () -> Unit,
    onDiscard: () -> Unit,
    onCancelCountdown: () -> Unit,
    bottomPadding: Dp,
) {
    val recording = state.phase == RecordPhase.Recording
    val bg by animateColorAsState(
        if (state.phase == RecordPhase.Paused) TuneColors.Surface else TuneColors.Paper, tween(400), label = "liveBg",
    )
    Column(
        Modifier.fillMaxSize().background(bg).windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = Spacing.gutter).padding(bottom = bottomPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = Spacing.x4), verticalAlignment = Alignment.CenterVertically) {
            val title = when (state.phase) {
                RecordPhase.Countdown -> "Get ready"
                RecordPhase.Starting -> "Opening the microphone"
                RecordPhase.Processing -> "Cleaning it up"
                RecordPhase.Paused -> "Paused"
                else -> "Recording"
            }
            Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Ink, modifier = Modifier.weight(1f))
            if (state.live) RecBadge(recording)
        }
        Spacer(Modifier.weight(1f))
        when (state.phase) {
            RecordPhase.Countdown, RecordPhase.Starting -> {
                Text(
                    if (state.phase == RecordPhase.Countdown) "${state.count}" else "…",
                    style = TextStyle(fontFamily = Manrope.family, fontWeight = FontWeight.ExtraBold, fontSize = 120.sp),
                    color = Ink,
                    modifier = Modifier.semantics { contentDescription = "Starting in ${state.count}" },
                )
                Spacer(Modifier.height(Spacing.x5))
                if (state.phase == RecordPhase.Countdown) SecondaryButton("Cancel", onCancelCountdown)
            }
            RecordPhase.Processing -> {
                ProcessingView(state.stage, state.progress)
                Spacer(Modifier.height(Spacing.x4))
                ProcessingSteps(state.stage, Modifier.fillMaxWidth())
            }
            else -> {
                val elapsed by elapsedFlow.collectAsState()
                val levels by levelsFlow.collectAsState()
                Text(
                    clock(elapsed),
                    style = TextStyle(fontFamily = Manrope.family, fontWeight = FontWeight.ExtraBold, fontSize = 76.sp, letterSpacing = (-1).sp),
                    color = Ink,
                    modifier = Modifier.semantics { contentDescription = "Recorded ${clock(elapsed)}" },
                )
                Text("up to ${clock(state.limits.maxMinutes * 60_000L)}", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
                Spacer(Modifier.height(Spacing.x5))
                LiveWave(levels, active = recording, color = Ink, accent = TuneColors.Record)
                Spacer(Modifier.height(Spacing.x5))
                LiveButton(recording = recording, levelsFlow = levelsFlow, onClick = onPauseResume)
                Text(
                    if (recording) "Tap to pause" else "Tap to resume",
                    style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (state.live) {
            Row(Modifier.fillMaxWidth().padding(bottom = Spacing.x5), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDiscard)
                        .semantics { contentDescription = "Discard recording" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Delete, null, tint = TuneColors.Record, modifier = Modifier.size(28.dp)) }
                Spacer(Modifier.weight(1f))
                val interaction = remember { MutableInteractionSource() }
                Box(
                    Modifier.size(64.dp).pressScale(interaction).clip(CircleShape).background(TuneColors.Primary)
                        .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onDone)
                        .semantics { contentDescription = "Done: stop and keep the recording" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
            }
        }
    }
}
