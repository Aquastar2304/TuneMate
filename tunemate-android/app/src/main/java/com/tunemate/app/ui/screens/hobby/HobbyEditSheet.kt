package com.tunemate.app.ui.screens.hobby

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.HobbyPatch
import com.tunemate.app.core.net.TuneJson
import com.tunemate.app.navigation.BackGuard
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

/**
 * Edit a saved hobby: name, mood, days, reminder time and the reminder switch. Saves with
 * PATCH /hobbies/{id} (HobbyRepository.patch re-arms the reminders). The server cannot clear a
 * time once set (F-023), so the times here can be changed but not removed.
 */
@Composable
internal fun HobbyEditSheet(hobby: HobbyOut, onSaved: (before: HobbyOut, after: HobbyOut) -> Unit, dismiss: () -> Unit) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var json by rememberSaveable { mutableStateOf(TuneJson.encodeToString(HobbyOut.serializer(), hobby)) }
    val edit = remember(json) { TuneJson.decodeFromString(HobbyOut.serializer(), json) }
    fun set(next: HobbyOut) {
        json = TuneJson.encodeToString(HobbyOut.serializer(), next)
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val patch = HobbyPatch(
        activity = edit.activity.trim().takeIf { it != hobby.activity },
        mood = edit.mood.takeIf { it != hobby.mood },
        days = edit.days.takeIf { it != hobby.days },
        startTime = edit.startTime?.takeIf { it != hobby.startTime },
        endTime = edit.endTime?.takeIf { it != hobby.endTime },
        notificationsOn = edit.notificationsOn.takeIf { it != hobby.notificationsOn },
    )
    val dirty = patch != HobbyPatch()

    BackGuard(enabled = dirty && !busy) {
        navigator.showDialog(
            DialogSpec(
                title = "Discard your changes?",
                message = "Your edits to this hobby haven't been saved.",
                confirmLabel = "Discard",
                destructive = true,
                onConfirm = { dismiss() },
            )
        )
    }

    fun save() {
        val id = hobby.id ?: return
        if (edit.activity.isBlank()) {
            error = "Give the hobby a name."
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                val saved = container.hobbies.patch(id, patch)
                onSaved(hobby, saved)
                dismiss()
            } catch (e: ApiException) {
                error = if (e.isWaking) "The server was waking up. Check the hobby before saving again." else e.message
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.gutter)
            .padding(bottom = Spacing.x4),
    ) {
        Text("Edit hobby", style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy)
        Spacer(Modifier.height(Spacing.x4))
        OutlinedTextField(
            value = edit.activity,
            onValueChange = { set(edit.copy(activity = it.take(HobbyVocab.ACTIVITY_MAX))) },
            label = { Text("Activity") },
            singleLine = true,
            enabled = !busy,
            isError = edit.activity.isBlank(),
            colors = tuneFieldColors(),
            shape = TuneShapes.md,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Spacing.x4))
        Text("Mood", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        MoodChips(edit.mood, onSelect = { set(edit.copy(mood = it)) })
        Spacer(Modifier.height(Spacing.x4))
        DayChips(edit.days, onChange = { set(edit.copy(days = it)) })
        Spacer(Modifier.height(Spacing.x4))
        TimeField("Starts", edit.startTime, onChange = { set(edit.copy(startTime = it)) }, allowClear = false, emptyText = "Add a time")
        Spacer(Modifier.height(8.dp))
        TimeField("Ends", edit.endTime, onChange = { set(edit.copy(endTime = it)) }, allowClear = false, emptyText = "Optional")
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = TuneColors.Divider)
        val hasTime = !edit.startTime.isNullOrBlank()
        SwitchRow(
            title = "Remind me",
            subtitle = if (hasTime) "${HobbyVocab.timeText(edit.startTime)} · ${HobbyVocab.daysText(edit.days)}" else "Add a start time to get reminders",
            checked = hasTime && edit.notificationsOn,
            enabled = hasTime && !busy,
            onChange = { set(edit.copy(notificationsOn = it)) },
        )
        if (edit.mood != hobby.mood) {
            Text(
                "Tip: Refresh picks after saving to rebuild the playlist.",
                style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = TuneColors.Danger, modifier = Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(Spacing.x4))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton("Cancel", onClick = dismiss, modifier = Modifier.weight(1f), enabled = !busy)
            Spacer(Modifier.width(12.dp))
            PrimaryButton("Save", onClick = { save() }, modifier = Modifier.weight(1f), enabled = dirty, loading = busy)
        }
    }
}
