package com.tunemate.app.ui.screens.hobby

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import java.time.LocalTime
import java.util.Locale
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Shared vocabulary of the hobby screens (mirrors frontend/src/api.js MOODS and DAY_CODES). */
internal object HobbyVocab {
    val MOODS = listOf("energetic", "focus", "calm", "calm-creative", "uplifting", "melancholic", "neutral")
    val DAY_CODES = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
    const val DAILY = "DAILY"
    const val ACTIVITY_MAX = 120

    private val DAY_LABEL = mapOf(
        "MON" to "Mon", "TUE" to "Tue", "WED" to "Wed", "THU" to "Thu",
        "FRI" to "Fri", "SAT" to "Sat", "SUN" to "Sun",
    )

    fun dayLabel(code: String): String = DAY_LABEL[code] ?: code

    fun moodLabel(mood: String): String = when (mood) {
        "calm-creative" -> "Calm & creative"
        else -> mood.replaceFirstChar { it.uppercase() }
    }

    /** Fill and text colour for a mood chip (theme tokens only). */
    fun moodColors(mood: String): Pair<Color, Color> = when (mood) {
        "energetic" -> TuneColors.Danger to TuneColors.OnNavy
        "uplifting" -> TuneColors.Warning to TuneColors.OnNavy
        "calm" -> TuneColors.Teal to TuneColors.OnNavy
        "focus" -> TuneColors.Fill to TuneColors.OnNavy
        "calm-creative" -> TuneColors.Plum to TuneColors.OnNavy
        "melancholic" -> TuneColors.Ocean to TuneColors.OnNavy
        else -> TuneColors.Sage to TuneColors.Navy
    }

    fun isEveryDay(days: List<String>): Boolean = days.isEmpty() || DAILY in days || days.toSet().containsAll(DAY_CODES)

    /** Toggles [code]; all seven collapse to DAILY and an empty selection becomes DAILY (F-020). */
    fun toggleDay(days: List<String>, code: String): List<String> {
        var next = if (isEveryDay(days)) DAY_CODES.toMutableList() else days.toMutableList()
        if (code in next) next.remove(code) else next.add(code)
        next = DAY_CODES.filter { it in next }.toMutableList()
        return if (next.size == 7 || next.isEmpty()) listOf(DAILY) else next
    }

    fun daysText(days: List<String>): String {
        if (isEveryDay(days)) return "Every day"
        val set = days.toSet()
        return when (set) {
            setOf("MON", "TUE", "WED", "THU", "FRI") -> "Weekdays"
            setOf("SAT", "SUN") -> "Weekends"
            else -> DAY_CODES.filter { it in set }.joinToString(", ") { dayLabel(it) }
        }
    }

    /** "18:30" → localised short time ("6:30 PM" or "18:30"); null/blank stays null. */
    fun timeText(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return runCatching { LocalTime.parse(value).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)) }.getOrDefault(value)
    }

    fun windowText(start: String?, end: String?): String? {
        val s = timeText(start) ?: return null
        val e = timeText(end)
        return if (e != null) "$s – $e" else s
    }

    fun hhmm(hour: Int, minute: Int): String = String.format(Locale.ROOT, "%02d:%02d", hour, minute)
}

/** Colours for text fields on the light screens. */
@Composable
internal fun tuneFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = TuneColors.Navy,
    unfocusedBorderColor = TuneColors.Taupe,
    focusedLabelColor = TuneColors.Navy,
    unfocusedLabelColor = TuneColors.TextSecondary,
    cursorColor = TuneColors.Navy,
    focusedTextColor = TuneColors.Navy,
    unfocusedTextColor = TuneColors.Navy,
    focusedContainerColor = TuneColors.Surface,
    unfocusedContainerColor = TuneColors.Surface,
)

/** A small filled mood pill. */
@Composable
internal fun MoodPill(mood: String, modifier: Modifier = Modifier) {
    val (fill, text) = HobbyVocab.moodColors(mood)
    Box(
        modifier.clip(TuneShapes.pill).background(fill).padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(HobbyVocab.moodLabel(mood), style = MaterialTheme.typography.labelMedium, color = text, maxLines = 1)
    }
}

/** Seven mood chips (single choice). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MoodChips(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HobbyVocab.MOODS.forEach { mood ->
            TuneChip(HobbyVocab.moodLabel(mood), selected = mood == selected, onClick = { onSelect(mood) })
        }
    }
}

/** Day chips; every day lights all seven. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayChips(days: List<String>, onChange: (List<String>) -> Unit, modifier: Modifier = Modifier) {
    val everyDay = HobbyVocab.isEveryDay(days)
    Column(modifier) {
        Text(
            if (everyDay) "Days · every day" else "Days · ${HobbyVocab.daysText(days)}",
            style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HobbyVocab.DAY_CODES.forEach { code ->
                val on = everyDay || code in days
                DayDot(HobbyVocab.dayLabel(code), on) { onChange(HobbyVocab.toggleDay(days, code)) }
            }
        }
    }
}

@Composable
private fun DayDot(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(TuneShapes.circle)
            .background(if (on) TuneColors.Primary else TuneColors.Surface)
            .then(if (on) Modifier else Modifier.border(1.dp, TuneColors.Taupe, TuneShapes.circle))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label.take(2), style = MaterialTheme.typography.labelLarge, color = if (on) TuneColors.OnNavy else TuneColors.Navy)
    }
}

/**
 * A time row ("Starts · 6:30 PM") that expands into an inline TimeInput (no window dialogs).
 * [allowClear] = false when the server cannot clear the value (PATCH quirk, F-023).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeField(
    label: String,
    value: String?,
    onChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    allowClear: Boolean = true,
    emptyText: String = "Not set",
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    Column(modifier.animateContentSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(TuneShapes.md)
                .background(TuneColors.SurfaceDim)
                .clickable { open = !open }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Schedule, null, tint = TuneColors.Navy, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = TuneColors.Navy, modifier = Modifier.weight(1f))
            Text(
                HobbyVocab.timeText(value) ?: emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (value.isNullOrBlank()) TuneColors.TextSecondary else TuneColors.Navy,
            )
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            val initial = value?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.of(18, 0)
            val state = rememberTimePickerState(
                initialHour = initial.hour,
                initialMinute = initial.minute,
                is24Hour = android.text.format.DateFormat.is24HourFormat(context),
            )
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TimeInput(
                    state = state,
                    colors = TimePickerDefaults.colors(
                        timeSelectorSelectedContainerColor = TuneColors.Cream,
                        timeSelectorSelectedContentColor = TuneColors.Navy,
                        timeSelectorUnselectedContainerColor = TuneColors.SurfaceDim,
                        timeSelectorUnselectedContentColor = TuneColors.Navy,
                        periodSelectorSelectedContainerColor = TuneColors.Primary,
                        periodSelectorSelectedContentColor = TuneColors.OnNavy,
                        periodSelectorUnselectedContentColor = TuneColors.Navy,
                    ),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (allowClear && !value.isNullOrBlank()) {
                        TuneTextButton("Clear", { onChange(null); open = false }, color = TuneColors.Danger)
                    }
                    TuneTextButton("Cancel", { open = false })
                    Spacer(Modifier.width(8.dp))
                    PrimaryButton("Set", { onChange(HobbyVocab.hhmm(state.hour, state.minute)); open = false })
                }
            }
        }
    }
}

/** A labelled switch row. */
@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            // Accessible name (QA playback D4: the "Remind me" toggle had none).
            modifier = Modifier.semantics { contentDescription = title },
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
