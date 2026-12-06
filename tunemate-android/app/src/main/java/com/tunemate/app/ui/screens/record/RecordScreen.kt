package com.tunemate.app.ui.screens.record

import androidx.lifecycle.viewmodel.initializer
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import com.tunemate.app.navigation.Tab
import com.tunemate.app.ui.LightStatusBarIcons
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tunemate.app.navigation.BackGuard
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.record.RecordPhase
import com.tunemate.app.record.RecordUiState
import com.tunemate.app.core.data.Format
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.NumeralStyle
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes

/**
 * Record: capture a song playing nearby, clean it, then review and save (web Record.jsx).
 *
 *   idle → (permission) → countdown? → recording ⇄ paused → processing → review (RecordReview)
 *
 * Nothing is uploaded before Save; until then the recording is a draft on this device. Back while
 * recording stops and keeps it (BackGuard); leaving the screen does the same. Going to the
 * background pauses it.
 */
@Composable
fun RecordScreen() {
    val vm = rememberRecordViewModel() ?: return
    val state by vm.state.collectAsState()
    // elapsedMs / levels tick every 33 ms: collected inside the live meters only, so the whole
    // screen does not recompose 30 times a second while recording (review-security-ux #12).
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val context = LocalContext.current
    val chrome = LocalChromePadding.current

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.start() else vm.permissionDenied()
    }
    val requestStart: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.start()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val onRecordPressed: () -> Unit = {
        if (state.hasReviewableDraft) {
            navigator.showDialog(
                DialogSpec(
                    title = "Record a new song?",
                    message = "Your last recording hasn't been saved and will be thrown away.",
                    confirmLabel = "Record",
                    destructive = true,
                    onConfirm = { vm.discard(); requestStart() },
                ),
            )
        } else requestStart()
    }

    val guarding = state.live || state.phase == RecordPhase.Countdown || state.phase == RecordPhase.Starting
    BackGuard(enabled = guarding) {
        if (vm.state.value.live) vm.finish(null) else vm.cancelCountdown()
    }
    // Leaving the screen mid-recording stops and keeps what was recorded.
    DisposableEffect(vm) { onDispose { vm.leaveScreen() } }
    LaunchedEffect(vm) { vm.refreshSavedCount() }
    LaunchedEffect(vm) { vm.messages.collect { toast.show(it, ToastKind.Ok) } }
    LaunchedEffect(state.reviewReady) {
        if (state.reviewReady) {
            vm.consumeReviewReady()
            navigator.navigate(Route.RecordReview)
        }
    }

    // The saved recordings for the disc stack (same data as the Recorded Songs screen).
    val container = com.tunemate.app.ui.LocalAppContainer.current
    val recVm: com.tunemate.app.ui.screens.recordings.RecordedSongsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        key = "record-discs",
        factory = androidx.lifecycle.viewmodel.viewModelFactory {
            initializer { com.tunemate.app.ui.screens.recordings.RecordedSongsViewModel(container) }
        },
    )
    val recState by recVm.state.collectAsState()
    // A recording saved meanwhile shows up as a new disc.
    LaunchedEffect(state.savedCount, state.phase == RecordPhase.Saved) { if (!recState.loading) recVm.load(pull = false) }
    val player = com.tunemate.app.ui.LocalPlayer.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val playRecording: (com.tunemate.app.core.net.RecordingOut) -> Unit = { rec ->
        scope.launch {
            val list = recVm.freshItems().filter { it.playable != null }
            val index = list.indexOfFirst { it.id == rec.id }
            if (index >= 0) player.playRecordings(list, index)
        }
    }
    val discs = recState.items.filter { it.playable != null }

    val live = guarding || state.phase == RecordPhase.Processing
    val bottom = chrome.calculateBottomPadding()
    androidx.compose.animation.AnimatedContent(
        targetState = live,
        transitionSpec = {
            (fadeIn(tween(Motion.MEDIUM)) + scaleIn(initialScale = 0.97f)) togetherWith fadeOut(tween(Motion.SHORT))
        },
        label = "recordMode",
    ) { isLive ->
        if (isLive) {
            LiveRecorder(
                state = state,
                elapsedFlow = vm.elapsedMs,
                levelsFlow = vm.levels,
                onPauseResume = vm::pauseOrResume,
                onDone = { vm.finish(null) },
                onDiscard = {
                    navigator.showDialog(
                        DialogSpec(
                            title = "Discard this recording?",
                            message = "What you've recorded so far will be thrown away.",
                            confirmLabel = "Discard",
                            destructive = true,
                            onConfirm = { vm.discard() },
                        ),
                    )
                },
                onCancelCountdown = vm::cancelCountdown,
                bottomPadding = bottom,
            )
        } else {
            RecordHome(
                state = state,
                recordings = discs,
                loading = recState.loading,
                topContent = {
                    AnimatedVisibility(
                        visible = state.notice != null && state.phase != RecordPhase.Idle && !state.hasReviewableDraft,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        NoticeCard(state.notice.orEmpty(), Modifier.padding(top = Spacing.x2))
                    }
                    val problem = state.problem
                    if (state.phase == RecordPhase.Error && problem != null) {
                        ProblemCard(
                            title = problem.title,
                            body = problem.body,
                            denied = problem.code == "denied",
                            onSettings = {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                runCatching { context.startActivity(intent) }
                            },
                            onRetry = if (problem.retry) ({ vm.retryCleaning() }) else null,
                            modifier = Modifier.padding(top = Spacing.x2),
                        )
                    }
                    if (state.hasReviewableDraft) {
                        Spacer(Modifier.height(Spacing.x2))
                        DraftCard(state, onReview = { navigator.navigate(Route.RecordReview) }, onDelete = {
                            navigator.showDialog(
                                DialogSpec(
                                    title = "Delete this recording?",
                                    message = "It hasn't been saved, so it can't be brought back.",
                                    confirmLabel = "Delete",
                                    destructive = true,
                                    onConfirm = { vm.discard() },
                                ),
                            )
                        })
                    }
                },
                onRecord = onRecordPressed,
                onPlay = playRecording,
                onMore = { navigator.navigate(Route.RecordedSongs) },
                onInfo = {
                    navigator.showDialog(
                        DialogSpec(
                            title = "About recording",
                            message = "Recording pauses if you leave the app. Recordings stay on this phone until you save them, and saved ones are " +
                                "private to your account. Music you record may be protected by copyright, so keep recordings for personal listening.\n\n" +
                                "3-second countdown before recording: " + (if (state.countdownOn) "on" else "off") + ".",
                            confirmLabel = if (state.countdownOn) "Turn countdown off" else "Turn countdown on",
                            onConfirm = { vm.setCountdown(!state.countdownOn) },
                            dismissLabel = "Close",
                        ),
                    )
                },
                bottomPadding = bottom,
            )
        }
    }
}

// ---------------------------------------------------------------------- device panel

@Composable
private fun DevicePanel(state: RecordUiState, elapsedFlow: StateFlow<Long>, levelsFlow: StateFlow<FloatArray>) {
    val live = state.live
    val recording = state.phase == RecordPhase.Recording
    val bg by animateColorAsState(if (recording) TuneColors.NavyPressed else TuneColors.Navy, tween(Motion.LONG), label = "panelBg")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
            .background(Brush.verticalGradient(listOf(bg, TuneColors.Navy)))
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = Spacing.gutter, vertical = Spacing.x5),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("RECORD", style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavyMuted, modifier = Modifier.weight(1f))
            if (live) RecBadge(recording)
        }
        Spacer(Modifier.height(Spacing.x2))
        val title = when (state.phase) {
            RecordPhase.Countdown -> "Get ready"
            RecordPhase.Recording -> "Recording"
            RecordPhase.Paused -> "Paused"
            RecordPhase.Processing -> "Cleaning it up"
            RecordPhase.Starting -> "Opening the microphone"
            else -> "Record a song"
        }
        Text(title, style = MaterialTheme.typography.headlineMedium, color = TuneColors.OnNavy)
        if (state.phase == RecordPhase.Idle || state.phase == RecordPhase.Error || state.phase == RecordPhase.Review || state.phase == RecordPhase.Saved) {
            Spacer(Modifier.height(Spacing.x1))
            Text(
                "Capture music playing around you. TuneMate cleans it up, and you choose what to keep.",
                style = MaterialTheme.typography.bodyMedium, color = TuneColors.OnNavyMuted,
            )
        }
        Spacer(Modifier.height(Spacing.x5))
        val mode = when (state.phase) {
            RecordPhase.Countdown -> 1
            RecordPhase.Recording, RecordPhase.Paused -> 2
            RecordPhase.Processing -> 3
            else -> 0
        }
        AnimatedContent(
            targetState = mode,
            transitionSpec = { (fadeIn(tween(Motion.MEDIUM)) + scaleIn(initialScale = 0.96f)) togetherWith fadeOut(tween(Motion.SHORT)) },
            label = "panel",
            modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp),
        ) { m ->
            Box(Modifier.fillMaxWidth().heightIn(min = 220.dp), contentAlignment = Alignment.Center) {
                when (m) {
                    1 -> CountdownNumber(state.count)
                    2 -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        val elapsed by elapsedFlow.collectAsState()
                        val levels by levelsFlow.collectAsState()
                        // A soft glow behind the time that swells with the live input level.
                        val level = if (recording) levels.lastOrNull() ?: 0f else 0f
                        val glow by animateFloatAsState(level, tween(120), label = "recGlow")
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.size(150.dp).scale(0.7f + 0.5f * glow).alpha(0.18f + 0.5f * glow)
                                    .clip(CircleShape)
                                    .background(Brush.radialGradient(listOf(TuneColors.Record.copy(alpha = 0.55f), Color.Transparent))),
                            )
                            Text(
                                clock(elapsed), style = BigClock,
                                color = TuneColors.OnNavy,
                                modifier = Modifier.semantics { contentDescription = "Recorded ${clock(elapsed)}" },
                            )
                        }
                        Text(
                            "up to ${clock(state.limits.maxMinutes * 60_000L)}",
                            style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavyMuted,
                        )
                        Spacer(Modifier.height(Spacing.x3))
                        LiveWave(levels, active = recording)
                    }
                    3 -> ProcessingView(state.stage, state.progress, onDark = true)
                    else -> IdleWave()
                }
            }
        }
    }
}

@Composable
internal fun RecBadge(recording: Boolean) {
    val transition = rememberInfiniteTransition(label = "rec")
    val pulse by transition.animateFloat(1f, 0.4f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "recDot")
    Row(
        Modifier.clip(TuneShapes.pill).background(if (recording) TuneColors.Record else TuneColors.OnNavy.copy(alpha = 0.15f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).alpha(if (recording) pulse else 1f).clip(CircleShape).background(TuneColors.OnNavy))
        Spacer(Modifier.width(6.dp))
        Text(if (recording) "REC" else "PAUSED", style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavy)
    }
}

@Composable
internal fun CountdownNumber(count: Int) {
    AnimatedContent(
        targetState = count,
        transitionSpec = { (scaleIn(initialScale = 1.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) },
        label = "count",
    ) { n ->
        Text(
            "$n", style = NumeralStyle.copy(fontSize = NumeralStyle.fontSize * 2, lineHeight = NumeralStyle.lineHeight * 2),
            color = TuneColors.OnNavy,
            modifier = Modifier.semantics { contentDescription = "Starting in $n" },
        )
    }
}

/** The big recording clock (voice-memo style). */
private val BigClock = NumeralStyle.copy(fontSize = NumeralStyle.fontSize * 1.35f, lineHeight = NumeralStyle.lineHeight * 1.35f)

/** Before recording: the clock at zero and the empty dotted line (no invented waveform). */
@Composable
private fun IdleWave() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text("00:00", style = BigClock, color = TuneColors.OnNavy.copy(alpha = 0.45f))
        Spacer(Modifier.height(Spacing.x3))
        IdleLine()
    }
}

// ---------------------------------------------------------------------- controls

@Composable
private fun Controls(
    state: RecordUiState,
    levelsFlow: StateFlow<FloatArray>,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    onPauseResume: () -> Unit,
    onDiscard: () -> Unit,
    onCancelCountdown: () -> Unit,
) {
    when (state.phase) {
        RecordPhase.Loading -> Box(Modifier.size(88.dp).clip(CircleShape).background(TuneColors.SurfaceDim))
        RecordPhase.Countdown -> SecondaryButton("Cancel", onCancelCountdown)
        RecordPhase.Recording, RecordPhase.Paused -> {
            val recording = state.phase == RecordPhase.Recording
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Voice-memo layout: discard on the left, pause / resume in the middle, done on the right.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    SideKey(icon = Icons.Rounded.Delete, label = "Discard recording", onClick = onDiscard, tint = TuneColors.Record)
                    LiveButton(recording = recording, levelsFlow = levelsFlow, onClick = onPauseResume)
                    SideKey(icon = Icons.Rounded.Check, label = "Done: stop and keep the recording", onClick = onStop, filled = true)
                }
                Spacer(Modifier.height(Spacing.x3))
                Text(
                    if (recording) "Tap the tick when the song ends" else "Paused: nothing is being recorded",
                    style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                )
            }
        }
        RecordPhase.Processing -> Unit
        else -> {
            val starting = state.phase == RecordPhase.Starting
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                RecordButton(enabled = !starting && state.phase != RecordPhase.Saving, onClick = onRecord, label = "Start recording")
                Spacer(Modifier.height(Spacing.x3))
                Text(
                    if (starting) "Waiting for the microphone..." else "Tap to record",
                    style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                )
            }
        }
    }
}

/**
 * 88 dp record-red button with a mic, inside a slowly turning dotted ring (the voice-memo
 * reference). The ring breathes so the button reads as ready.
 */
@Composable
internal fun RecordButton(enabled: Boolean, onClick: () -> Unit, label: String) {
    val interaction = remember { MutableInteractionSource() }
    val transition = rememberInfiniteTransition(label = "recReady")
    val turn by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "ringTurn")
    val breathe by transition.animateFloat(1f, 1.06f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "ringBreathe")
    Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(116.dp).scale(if (enabled) breathe else 1f).rotate(turn)) {
            val r = size.minDimension / 2f - 2.dp.toPx()
            val dots = 40
            for (i in 0 until dots) {
                val a = (i.toFloat() / dots) * 2f * Math.PI.toFloat()
                val p = Offset(center.x + r * kotlin.math.cos(a), center.y + r * kotlin.math.sin(a))
                drawCircle(TuneColors.Record.copy(alpha = if (enabled) 0.55f else 0.25f), radius = 1.8.dp.toPx(), center = p)
            }
        }
        Box(
            Modifier
                .size(88.dp)
                .pressScale(interaction)
                .alpha(if (enabled) 1f else 0.5f)
                .clip(CircleShape)
                .background(TuneColors.Record)
                .clickable(interaction, indication = androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Mic, null, tint = TuneColors.OnNavy, modifier = Modifier.size(40.dp))
        }
    }
}

/**
 * The middle button while live: pause (recording) or resume (paused). While recording, a ring
 * around it grows and fades with the real input level; the shape morphs between a rounded square
 * (recording) and a circle (paused).
 */
@Composable
internal fun LiveButton(recording: Boolean, levelsFlow: StateFlow<FloatArray>, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val levels by levelsFlow.collectAsState()
    val level = if (recording) levels.lastOrNull() ?: 0f else 0f
    val ring by animateFloatAsState(level, tween(90), label = "liveRing")
    val corner by animateIntAsState(if (recording) 32 else 50, tween(Motion.SHORT), label = "liveCorner")
    Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(88.dp).scale(1f + 0.38f * ring).alpha(if (recording) 0.15f + 0.45f * ring else 0f)
                .clip(CircleShape).background(TuneColors.Record.copy(alpha = 0.5f)),
        )
        Box(
            Modifier
                .size(88.dp)
                .pressScale(interaction)
                .clip(RoundedCornerShape(percent = corner))
                .background(TuneColors.Record)
                .clickable(interaction, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
                .semantics { contentDescription = if (recording) "Pause recording" else "Resume recording" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (recording) Icons.Rounded.Pause else Icons.Rounded.Mic, null, tint = TuneColors.OnNavy, modifier = Modifier.size(36.dp))
        }
    }
}

@Composable
private fun SideKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = TuneColors.Navy,
    filled: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(56.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .background(if (filled) TuneColors.Primary else TuneColors.Cream)
            .clickable(interaction, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (filled) TuneColors.OnNavy else tint, modifier = Modifier.size(26.dp))
    }
}

// ---------------------------------------------------------------------- cards and rows

@Composable
internal fun NoticeCard(text: String, modifier: Modifier = Modifier) {
    SurfaceCard(modifier.fillMaxWidth(), color = TuneColors.Sage.copy(alpha = 0.35f)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TuneColors.Navy)
    }
}

@Composable
internal fun ProblemCard(
    title: String,
    body: String,
    denied: Boolean,
    onSettings: () -> Unit,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    SurfaceCard(modifier.fillMaxWidth(), outlined = true) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Icon(if (denied) Icons.Rounded.MicOff else Icons.Rounded.ErrorOutline, null, tint = TuneColors.Danger, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                    Spacer(Modifier.height(4.dp))
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
                }
            }
            if (denied || onRetry != null) {
                Spacer(Modifier.height(Spacing.x3))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.x2)) {
                    if (denied) SecondaryButton("Open settings", onSettings)
                    if (onRetry != null) SecondaryButton("Try cleaning again", onRetry)
                }
            }
        }
    }
}

@Composable
internal fun DraftCard(state: RecordUiState, onReview: () -> Unit, onDelete: () -> Unit) {
    val draft = state.draft ?: return
    SurfaceCard(Modifier.fillMaxWidth(), outlined = true) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RecordingCover(id = draft.id.hashCode().toLong(), peaks = draft.peaks(draft.preferred), size = 56.dp)
                Spacer(Modifier.width(Spacing.x3))
                Column(Modifier.weight(1f)) {
                    Text("Your last recording wasn't saved yet", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                    Text(
                        "${state.title.ifBlank { draft.title.orEmpty() }} · ${Format.duration(draft.durationOf(draft.preferred))}",
                        style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(Spacing.x3))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton("Review and save", onReview, Modifier.weight(1f), loading = state.phase == RecordPhase.Saving)
                Spacer(Modifier.width(Spacing.x2))
                TuneTextButton("Delete", onDelete, color = TuneColors.Danger, enabled = state.phase != RecordPhase.Saving)
            }
        }
    }
}

@Composable
internal fun CountdownRow(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(TuneShapes.md).background(TuneColors.Surface)
            .clickable(role = Role.Switch) { onChange(!on) }
            .padding(horizontal = Spacing.x4, vertical = Spacing.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Timer, null, tint = TuneColors.Navy, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(Spacing.x3))
        Text("3-second countdown", style = MaterialTheme.typography.bodyLarge, color = TuneColors.Navy, modifier = Modifier.weight(1f))
        Switch(
            checked = on,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TuneColors.OnNavy,
                checkedTrackColor = TuneColors.Primary,
                uncheckedThumbColor = TuneColors.TextSecondary,
                uncheckedTrackColor = TuneColors.SurfaceDim,
                uncheckedBorderColor = TuneColors.Taupe,
            ),
        )
    }
}

@Composable
private fun RecordedSongsLink(count: Int?, onClick: () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth(), onClick = onClick, padding = Spacing.x4) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(TuneShapes.sm).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.GraphicEq, null, tint = TuneColors.OnNavy, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(Spacing.x3))
            Text(
                "Recorded Songs" + if (count != null && count > 0) " · $count" else "",
                style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TuneColors.TextSecondary)
        }
    }
}
