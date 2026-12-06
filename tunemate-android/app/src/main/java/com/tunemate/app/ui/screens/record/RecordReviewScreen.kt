package com.tunemate.app.ui.screens.record

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.tunemate.app.core.data.Format
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.record.DraftMeta
import com.tunemate.app.record.PreviewPlayer
import com.tunemate.app.record.RecordDrafts
import com.tunemate.app.record.RecordPhase
import com.tunemate.app.record.RecordUiState
import com.tunemate.app.record.RecordViewModel
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToLong

/**
 * Review a processed recording (web Record.jsx review): title, Cleaned | Original compare that
 * switches at the same moment, a waveform to seek, what cleaning did, then Save (upload with
 * progress), Re-record or Delete. After saving: "Open Recorded Songs" / "Record another".
 */
@Composable
fun RecordReviewScreen() {
    val vm = rememberRecordViewModel() ?: return
    val state by vm.state.collectAsState()
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val chrome = LocalChromePadding.current

    LaunchedEffect(vm) { vm.consumeReviewReady() }
    LaunchedEffect(vm) { vm.messages.collect { toast.show(it, ToastKind.Ok) } }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader(if (state.phase == RecordPhase.Saved) "Saved" else "Your recording")
        val mode = when {
            state.phase == RecordPhase.Saved -> 3
            state.phase == RecordPhase.Processing -> 2
            state.phase == RecordPhase.Loading -> 0
            state.draft?.isProcessed == true && (state.phase == RecordPhase.Review || state.phase == RecordPhase.Saving) -> 1
            else -> 4
        }
        AnimatedContent(
            targetState = mode,
            transitionSpec = { fadeIn(tween(Motion.MEDIUM)) togetherWith fadeOut(tween(Motion.SHORT)) },
            label = "review",
            modifier = Modifier.fillMaxSize(),
        ) { m ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter),
            ) {
                when (m) {
                    0 -> ReviewSkeleton()
                    1 -> state.draft?.let { ReviewContent(vm, state, it) }
                    2 -> Column(Modifier.fillMaxWidth().padding(top = Spacing.x8), horizontalAlignment = Alignment.CenterHorizontally) {
                        ProcessingView(state.stage, state.progress)
                        Spacer(Modifier.height(Spacing.x6))
                        ProcessingSteps(state.stage, Modifier.fillMaxWidth())
                    }
                    3 -> SavedContent(
                        title = state.savedTitle.orEmpty(),
                        note = state.savedNote,
                        onOpen = { navigator.replace(Route.RecordedSongs) },
                        onAnother = { vm.recordAnother(); if (!navigator.pop()) navigator.navigate(Route.Record) },
                    )
                    else -> EmptyState(
                        icon = Icons.Rounded.Mic,
                        title = state.problem?.title ?: "Nothing to review",
                        message = state.problem?.body ?: "Record a song and it will show up here before you save it.",
                        actionLabel = "Record a song",
                        onAction = { if (!navigator.pop()) navigator.navigate(Route.Record) },
                    )
                }
                Spacer(Modifier.height(chrome.calculateBottomPadding() + Spacing.x6))
            }
        }
    }
}

@Composable
private fun ReviewSkeleton() {
    Column(Modifier.fillMaxWidth().padding(top = Spacing.x4), verticalArrangement = Arrangement.spacedBy(Spacing.x4)) {
        SkeletonBox(Modifier.fillMaxWidth().height(56.dp), TuneShapes.sm)
        SkeletonBox(Modifier.fillMaxWidth(0.6f).height(14.dp), TuneShapes.xs)
        SkeletonBox(Modifier.fillMaxWidth().height(180.dp), TuneShapes.md)
        SkeletonBox(Modifier.fillMaxWidth().height(52.dp), TuneShapes.pill)
    }
}

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

@Composable
private fun ReviewContent(vm: RecordViewModel, state: RecordUiState, draft: DraftMeta) {
    val navigator = LocalNavigator.current
    val saving = state.phase == RecordPhase.Saving

    Column(Modifier.fillMaxWidth().animateContentSize()) {
        AnimatedVisibility(visible = state.notice != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            SurfaceCard(Modifier.fillMaxWidth().padding(bottom = Spacing.x3), color = TuneColors.Sage.copy(alpha = 0.35f), onClick = vm::dismissNotice) {
                Text(state.notice.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = TuneColors.Navy)
            }
        }

        OutlinedTextField(
            value = state.title,
            onValueChange = vm::setTitle,
            label = { Text("Title") },
            singleLine = true,
            enabled = !saving,
            isError = state.title.isBlank(),
            supportingText = { Text("${state.title.length}/120") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            shape = TuneShapes.sm,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = TuneColors.Navy,
                unfocusedBorderColor = TuneColors.Taupe,
                focusedLabelColor = TuneColors.Navy,
                cursorColor = TuneColors.Navy,
                focusedContainerColor = TuneColors.Surface,
                unfocusedContainerColor = TuneColors.Surface,
                disabledContainerColor = TuneColors.SurfaceDim,
            ),
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.x2),
        )

        val recorded = runCatching {
            DATE_FORMAT.format(OffsetDateTime.parse(draft.recordedAt).atZoneSameInstant(ZoneId.systemDefault()))
        }.getOrDefault("")
        val meta = buildString {
            append(recorded)
            if (isNotEmpty()) append(" · ")
            append(Format.duration(draft.durationMs))
            if (draft.hasCleaned && draft.cleanedDurationMs != draft.durationMs) append(" (cleaned ${Format.duration(draft.cleanedDurationMs)})")
        }
        Text(meta, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)

        Spacer(Modifier.height(Spacing.x4))
        ComparePlayer(vm, draft, state.version, onVersion = vm::setVersion)

        if (!draft.hasCleaned) {
            Spacer(Modifier.height(Spacing.x2))
            Text(
                "The cleaned version couldn't be kept, so only the original can be saved.",
                style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
            )
        }

        Spacer(Modifier.height(Spacing.x5))
        CleanSummary(draft.report)

        AnimatedVisibility(visible = state.saveError != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            SurfaceCard(Modifier.fillMaxWidth().padding(top = Spacing.x4), color = TuneColors.Danger.copy(alpha = 0.12f)) {
                Text(state.saveError.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = TuneColors.Danger)
            }
        }

        AnimatedVisibility(visible = saving, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            val progress by animateFloatAsState(state.saveProgress, tween(Motion.SHORT), label = "upload")
            Column(Modifier.fillMaxWidth().padding(top = Spacing.x4)) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(TuneShapes.pill),
                    color = TuneColors.Ocean,
                    trackColor = TuneColors.Cream,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Saving to your account… ${(progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(Spacing.x5))
        PrimaryButton(
            text = if (saving) "Saving…" else "Save to Recorded Songs",
            onClick = vm::save,
            enabled = !saving && state.title.isNotBlank(),
            loading = saving,
            icon = Icons.Rounded.CloudUpload,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Spacing.x3))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(
                text = "Re-record",
                icon = Icons.Rounded.Refresh,
                enabled = !saving,
                modifier = Modifier.weight(1f),
                onClick = {
                    navigator.showDialog(
                        DialogSpec(
                            title = "Record again?",
                            message = "This recording hasn't been saved and will be thrown away.",
                            confirmLabel = "Record again",
                            onConfirm = {
                                vm.discard()
                                if (!navigator.pop()) navigator.navigate(Route.Record)
                            },
                        ),
                    )
                },
            )
            Spacer(Modifier.width(Spacing.x2))
            TuneTextButton(
                text = "Delete",
                color = TuneColors.Danger,
                enabled = !saving,
                onClick = {
                    navigator.showDialog(
                        DialogSpec(
                            title = "Delete this recording?",
                            message = "It hasn't been saved, so it can't be brought back.",
                            confirmLabel = "Delete",
                            destructive = true,
                            onConfirm = {
                                vm.discard()
                                if (!navigator.pop()) navigator.navigate(Route.Record)
                            },
                        ),
                    )
                },
            )
        }
        Spacer(Modifier.height(Spacing.x3))
        val versionsBytes = draft.originalBytes + if (draft.hasCleaned) draft.cleanedBytes else 0
        Text(
            "Saving uploads ${if (draft.hasCleaned) "both versions" else "this recording"} (${megabytes(versionsBytes)}) to your TuneMate " +
                "account, where only you can play it. The ${state.version} version plays by default.",
            style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
        )
    }
}

/**
 * Cleaned | Original player. Switching keeps the same moment in the song: the cleaned copy starts
 * where the music starts, so the position moves by the trimmed lead-in.
 */
@Composable
private fun ComparePlayer(vm: RecordViewModel, draft: DraftMeta, version: String, onVersion: (String) -> Unit) {
    val mainPlayer = LocalPlayer.current
    var tick by remember { mutableIntStateOf(0) }
    val preview = remember { PreviewPlayer { tick++ } }
    var positionMs by remember { mutableLongStateOf(0L) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(preview) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) preview.pause() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            preview.release()
        }
    }
    // Load the shown version (first time, and when the draft changes).
    LaunchedEffect(draft.id, draft.hasCleaned) {
        preview.load(vm.draftFile(version), 0, play = false)
        positionMs = 0
    }
    // Position while playing.
    val playing = remember(tick) { preview.isPlaying }
    LaunchedEffect(playing) {
        while (playing) {
            positionMs = preview.positionMs
            delay(100)
        }
        positionMs = preview.positionMs
    }

    val total = preview.durationMs.takeIf { it > 0 } ?: draft.durationOf(version)
    val progress = if (total > 0) (positionMs.toFloat() / total).coerceIn(0f, 1f) else 0f

    fun switchTo(next: String) {
        if (next == version || !draft.has(next)) return
        val t = preview.positionMs
        val wasPlaying = preview.isPlaying
        val trimMs = (draft.trimSeconds * 1000).roundToLong()
        val at = (if (next == RecordDrafts.VERSION_CLEANED) t - trimMs else t + trimMs).coerceAtLeast(0)
        onVersion(next)
        preview.load(vm.draftFile(next), at, play = wasPlaying)
        positionMs = at
    }

    SurfaceCard(Modifier.fillMaxWidth(), padding = Spacing.x4) {
        Column {
            // Segmented pill.
            Row(
                Modifier.fillMaxWidth().clip(TuneShapes.pill).background(TuneColors.SurfaceDim).padding(4.dp),
            ) {
                listOf(RecordDrafts.VERSION_CLEANED, RecordDrafts.VERSION_ORIGINAL).forEach { v ->
                    val selected = v == version
                    val enabled = draft.has(v)
                    val bg by animateColorAsState(if (selected) TuneColors.Primary else TuneColors.SurfaceDim, tween(Motion.SHORT), label = "seg$v")
                    val fg by animateColorAsState(if (selected) TuneColors.OnNavy else TuneColors.Navy, tween(Motion.SHORT), label = "segFg$v")
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(TuneShapes.pill)
                            .background(bg)
                            .clickable(enabled = enabled, role = Role.RadioButton) { switchTo(v) }
                            .semantics { contentDescription = if (v == RecordDrafts.VERSION_CLEANED) "Cleaned version" else "Original version" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (v == RecordDrafts.VERSION_CLEANED) "Cleaned" else "Original",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (enabled) fg else TuneColors.TextDisabled,
                        )
                    }
                }
            }
            Spacer(Modifier.height(Spacing.x4))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val interaction = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .size(56.dp)
                        .pressScale(interaction)
                        .clip(CircleShape)
                        .background(TuneColors.Fill)
                        .clickable(interaction, indication = androidx.compose.material3.ripple(), role = Role.Button) {
                            if (preview.isPlaying) preview.pause()
                            else {
                                // One thing playing at a time.
                                if (mainPlayer.state.value.isPlaying) mainPlayer.pause()
                                if (total > 0 && positionMs >= total - 200) preview.seekTo(0)
                                preview.play()
                            }
                        }
                        .semantics { contentDescription = if (playing) "Pause" else "Play the $version version" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = TuneColors.OnNavy, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.width(Spacing.x3))
                Column(Modifier.weight(1f)) {
                    SeekWave(
                        peaks = draft.peaks(version),
                        progress = progress,
                        label = "Position in the $version version",
                        onSeek = { f ->
                            val ms = (f * total).toLong()
                            preview.seekTo(ms)
                            positionMs = ms
                        },
                    )
                    Row {
                        Text(clock(positionMs), style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, modifier = Modifier.weight(1f))
                        Text(clock(total), style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedContent(title: String, note: String?, onOpen: () -> Unit, onAnother: () -> Unit) {
    val pop = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, Motion.likePop()) }
    Column(Modifier.fillMaxWidth().padding(top = Spacing.x10), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(96.dp).scale(pop.value).clip(CircleShape).background(TuneColors.Success),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Check, null, tint = TuneColors.OnNavy, modifier = Modifier.size(52.dp))
        }
        Spacer(Modifier.height(Spacing.x5))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TuneColors.Navy, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.x1))
        Text("Saved to Recorded Songs", style = MaterialTheme.typography.bodyLarge, color = TuneColors.TextSecondary)
        if (note != null) {
            Spacer(Modifier.height(Spacing.x2))
            Text(note, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(Spacing.x8))
        PrimaryButton("Open Recorded Songs", onOpen, Modifier.fillMaxWidth(), icon = Icons.Rounded.GraphicEq)
        Spacer(Modifier.height(Spacing.x3))
        SecondaryButton("Record another", onAnother, Modifier.fillMaxWidth(), icon = Icons.Rounded.Mic)
    }
}
