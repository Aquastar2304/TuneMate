package com.tunemate.app.ui.screens.hobby

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.HobbyIn
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.TuneJson
import com.tunemate.app.navigation.BackGuard
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.navigation.Tab
import com.tunemate.app.notifications.rememberNotificationPermission
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.OutlineButton
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** One card under review. [original] is what the model extracted (null for a hobby added by hand). */
@Serializable
internal data class ReviewItem(val key: Int, val original: HobbyOut? = null, val current: HobbyOut)

/** The whole review, kept in saved state (survives process death next to the saved analysis file). */
@Serializable
internal data class ReviewDraft(
    val items: List<ReviewItem>,
    val nextKey: Int,
    val text: String,
    val unresolved: List<String> = emptyList(),
    val processingMs: Int = 0,
)

/** Fields the listener changed (each one is a labelled correction, F-020). Compared by card, not index. */
private fun changedFields(original: HobbyOut, current: HobbyOut): List<String> {
    val out = mutableListOf<String>()
    if (original.activity != current.activity) out += "activity"
    if (original.mood != current.mood) out += "mood"
    if (original.startTime.orEmpty() != current.startTime.orEmpty()) out += "start time"
    if (original.endTime.orEmpty() != current.endTime.orEmpty()) out += "end time"
    if (original.days != current.days) out += "days"
    return out
}

private fun HobbyOut.toConfirmInput(): HobbyIn = toInput().copy(
    activity = activity.trim(),
    startTime = startTime?.takeIf { it.isNotBlank() },
    endTime = endTime?.takeIf { it.isNotBlank() },
    days = days.ifEmpty { listOf(HobbyVocab.DAILY) },
)

@Composable
fun HobbyReviewScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current
    val permission = rememberNotificationPermission()

    var draftJson by rememberSaveable { mutableStateOf<String?>(null) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var maybeSaved by rememberSaveable { mutableStateOf(false) }

    val draft: ReviewDraft? = remember(draftJson) {
        draftJson?.let { runCatching { TuneJson.decodeFromString(ReviewDraft.serializer(), it) }.getOrNull() }
    }
    fun update(next: ReviewDraft) {
        draftJson = TuneJson.encodeToString(ReviewDraft.serializer(), next)
    }

    LaunchedEffect(Unit) {
        if (draftJson == null) {
            val saved = withContext(Dispatchers.IO) { container.hobbies.savedReview() }
            if (saved != null) {
                val items = saved.analysis.hobbies.mapIndexed { i, h -> ReviewItem(i, h, h) }
                update(ReviewDraft(items, items.size, saved.text, saved.analysis.unresolved, saved.analysis.processingMs))
            }
        }
        loaded = true
    }

    fun leave() {
        val below = navigator.current.entries.dropLast(1).lastOrNull()?.route
        if (below == Route.HobbyInput) navigator.pop() else navigator.replace(Route.HobbyInput)
    }

    fun askDiscard() {
        if (busy) {
            toast.show("Building your playlists…")
            return
        }
        navigator.showDialog(
            DialogSpec(
                title = "Discard your changes?",
                message = "These hobbies haven't been saved yet. Your text stays so you can edit it.",
                confirmLabel = "Discard",
                destructive = true,
                onConfirm = {
                    scope.launch {
                        withContext(Dispatchers.IO) { container.hobbies.clearReview() }
                        leave()
                    }
                },
            )
        )
    }

    BackGuard(enabled = draft != null) { askDiscard() }

    fun confirm() {
        val d = draft ?: return
        if (d.items.isEmpty()) return
        if (d.items.any { it.current.activity.isBlank() }) {
            error = "Give every hobby a name, or remove the empty card."
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                val result = container.hobbies.confirm(d.items.map { it.current.toConfirmInput() }, d.text)
                toast.show(
                    if (result.playlists.size == 1) "Your playlist is ready" else "Your ${result.playlists.size} playlists are ready",
                    ToastKind.Ok,
                )
                navigator.selectTab(Tab.ForYou)
                result.playlists.singleOrNull()?.let { navigator.navigate(Route.HobbyPlaylist(it.id)) }
            } catch (e: ApiException) {
                // A create that timed out after it was sent may already have been applied: say so.
                maybeSaved = e.isWaking
                error = when {
                    e.isWaking -> "The server was waking up. Your playlists may already have been made, so check For You before trying again."
                    e.isOffline -> "You're offline. Connect and try again; nothing was lost."
                    else -> e.message
                }
            } finally {
                busy = false
            }
        }
    }

    fun startConfirm() {
        val d = draft ?: return
        val wantsReminders = d.items.any { !it.current.startTime.isNullOrBlank() && it.current.notificationsOn }
        if (wantsReminders && !permission.granted) permission.request { confirm() } else confirm()
    }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        // Own header: the back arrow must go through the discard guard (ScreenHeader pops directly).
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuneIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = { if (draft != null) askDiscard() else navigator.pop() })
            Text("Review hobbies", style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, modifier = Modifier.weight(1f))
            if (draft != null) TuneTextButton("Edit text", { askDiscard() })
        }

        when {
            !loaded -> ReviewSkeleton()
            draft == null -> EmptyState(
                icon = Icons.Rounded.EditNote,
                title = "Nothing to review",
                message = "Describe your week and TuneMate will find your hobbies.",
                actionLabel = "Describe my routine",
                onAction = { leave() },
                modifier = Modifier.weight(1f),
            )
            else -> {
                val corrections = draft.items.sumOf { item -> item.original?.let { changedFields(it, item.current).size } ?: 0 }
                LazyColumn(
                    Modifier.weight(1f).windowInsetsPadding(WindowInsets.ime),
                    contentPadding = PaddingValues(start = Spacing.gutter, end = Spacing.gutter, top = 4.dp, bottom = Spacing.x6),
                    verticalArrangement = Arrangement.spacedBy(Spacing.x4),
                ) {
                    item(key = "head") {
                        Column {
                            Text(
                                "STEP 2 OF 2 · ${draft.items.size} ${if (draft.items.size == 1) "HOBBY" else "HOBBIES"}",
                                style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text("Did we get this right?", style = MaterialTheme.typography.headlineMedium, color = TuneColors.Navy)
                            Spacer(Modifier.height(6.dp))
                            val read = if (draft.processingMs > 0) " Read in %.1f s.".format(draft.processingMs / 1000.0) else ""
                            Text(
                                "This is what TuneMate understood from your words. Fix anything that's wrong; nothing is saved until you confirm.$read",
                                style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                            )
                        }
                    }
                    if (draft.unresolved.isNotEmpty()) {
                        item(key = "unresolved") {
                            Row(
                                Modifier.fillMaxWidth().clip(TuneShapes.md).background(TuneColors.Cream).padding(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(Icons.Rounded.Info, null, tint = TuneColors.Navy, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        if (draft.unresolved.size == 1) "No hobby found in this sentence:" else "No hobby found in these sentences:",
                                        style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                                    )
                                    draft.unresolved.forEach {
                                        Text(
                                            "“$it”", style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic,
                                            color = TuneColors.TextSecondary, modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(draft.items, key = { _, item -> item.key }) { index, item ->
                        ReviewCard(
                            index = index,
                            item = item,
                            enabled = !busy,
                            onChange = { next ->
                                update(draft.copy(items = draft.items.map { if (it.key == item.key) it.copy(current = next) else it }))
                            },
                            onRemove = {
                                val removed = item
                                val at = draft.items.indexOfFirst { it.key == item.key }
                                update(draft.copy(items = draft.items.filterNot { it.key == item.key }))
                                toast.showAction("Removed ${removed.current.activity.ifBlank { "hobby" }}", "Undo") {
                                    val now = draftJson?.let { runCatching { TuneJson.decodeFromString(ReviewDraft.serializer(), it) }.getOrNull() } ?: return@showAction
                                    if (now.items.any { it.key == removed.key }) return@showAction
                                    val list = now.items.toMutableList()
                                    list.add(at.coerceIn(0, list.size), removed)
                                    update(now.copy(items = list))
                                }
                            },
                            modifier = Modifier.animateItem(),
                        )
                    }
                    if (draft.items.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Rounded.EditNote,
                                title = "Every hobby was removed",
                                message = "Add one by hand, or go back and edit your text.",
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    item(key = "add") {
                        OutlineButton(
                            "Add a hobby",
                            onClick = {
                                val blank = HobbyOut(activity = "", mood = "neutral", days = listOf(HobbyVocab.DAILY), userConfirmed = true)
                                update(draft.copy(items = draft.items + ReviewItem(draft.nextKey, null, blank), nextKey = draft.nextKey + 1))
                            },
                            enabled = !busy,
                            icon = Icons.Rounded.Add,
                            modifier = Modifier.fillMaxWidth().animateItem(),
                        )
                    }
                }

                // Confirm bar, above the mini player and nav bar.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(TuneColors.Surface)
                        .animateContentSize()
                        .padding(start = Spacing.gutter, end = Spacing.gutter, top = 12.dp, bottom = 12.dp + chrome.calculateBottomPadding()),
                ) {
                    AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                            Text(error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = TuneColors.Danger)
                            if (maybeSaved) {
                                TuneTextButton("Check For You", {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { container.hobbies.clearReview() }
                                        container.hobbies.syncReminders()
                                        navigator.selectTab(Tab.ForYou)
                                    }
                                }, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    Text(
                        when (corrections) {
                            0 -> "No corrections yet"
                            1 -> "1 correction made"
                            else -> "$corrections corrections made"
                        },
                        style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(
                        text = if (busy) "Building your playlists…" else if (draft.items.size == 1) "Create playlist" else "Create playlists",
                        onClick = { startConfirm() },
                        enabled = draft.items.isNotEmpty() && !busy,
                        loading = busy,
                        icon = Icons.Rounded.AutoAwesome,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewCard(
    index: Int,
    item: ReviewItem,
    enabled: Boolean,
    onChange: (HobbyOut) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hobby = item.current
    val edited = item.original?.let { changedFields(it, hobby) }.orEmpty()
    val (fill, onFill) = HobbyVocab.moodColors(hobby.mood)
    Column(
        modifier
            .fillMaxWidth()
            .clip(TuneShapes.lg)
            .background(TuneColors.Surface)
            .animateContentSize()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(TuneShapes.sm).background(fill), contentAlignment = Alignment.Center) {
                Text("${index + 1}", style = MaterialTheme.typography.titleMedium, color = onFill)
            }
            Spacer(Modifier.width(12.dp))
            OutlinedTextField(
                value = hobby.activity,
                onValueChange = { onChange(hobby.copy(activity = it.take(HobbyVocab.ACTIVITY_MAX))) },
                label = { Text("Activity") },
                singleLine = true,
                enabled = enabled,
                isError = hobby.activity.isBlank(),
                textStyle = MaterialTheme.typography.titleMedium,
                shape = TuneShapes.md,
                colors = tuneFieldColors(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f),
            )
            TuneIconButton(Icons.Rounded.Close, "Remove", onClick = onRemove, enabled = enabled, tint = TuneColors.TextSecondary)
        }

        Spacer(Modifier.height(14.dp))
        Text("Mood", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        MoodChips(hobby.mood, onSelect = { if (enabled) onChange(hobby.copy(mood = it)) })

        Spacer(Modifier.height(14.dp))
        TimeField("Starts", hobby.startTime, onChange = { onChange(hobby.copy(startTime = it)) })
        Spacer(Modifier.height(8.dp))
        TimeField("Ends", hobby.endTime, onChange = { onChange(hobby.copy(endTime = it)) })

        Spacer(Modifier.height(14.dp))
        DayChips(hobby.days, onChange = { if (enabled) onChange(hobby.copy(days = it)) })

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = TuneColors.Divider)
        val hasTime = !hobby.startTime.isNullOrBlank()
        SwitchRow(
            title = "Remind me",
            subtitle = if (hasTime) "A notification at ${HobbyVocab.timeText(hobby.startTime)} · ${HobbyVocab.daysText(hobby.days)}"
            else "Set a start time to get a reminder",
            checked = hasTime && hobby.notificationsOn,
            enabled = enabled && hasTime,
            onChange = { onChange(hobby.copy(notificationsOn = it)) },
        )

        if (hobby.sourceSentence.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "From your text: “${hobby.sourceSentence}”",
                style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                color = TuneColors.TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        } else if (item.original == null) {
            Spacer(Modifier.height(6.dp))
            Text("Added by you", style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
        }
        AnimatedVisibility(edited.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Box(
                Modifier.padding(top = 8.dp).clip(TuneShapes.pill).background(TuneColors.Sage).padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text("Edited: ${edited.joinToString(", ")}", style = MaterialTheme.typography.labelMedium, color = TuneColors.Navy)
            }
        }
    }
}

@Composable
private fun ReviewSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) {
        SkeletonBox(Modifier.fillMaxWidth(0.4f).height(12.dp), TuneShapes.xs)
        Spacer(Modifier.height(10.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(28.dp), TuneShapes.xs)
        Spacer(Modifier.height(20.dp))
        repeat(2) {
            SkeletonBox(Modifier.fillMaxWidth().height(260.dp), TuneShapes.lg)
            Spacer(Modifier.height(Spacing.x4))
        }
    }
}
