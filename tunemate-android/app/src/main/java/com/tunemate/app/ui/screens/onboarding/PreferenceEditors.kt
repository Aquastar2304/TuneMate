package com.tunemate.app.ui.screens.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.PreferencesOut
import com.tunemate.app.core.net.RefOption
import com.tunemate.app.core.net.ReferenceOut
import com.tunemate.app.core.net.TuneJson
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.screens.settings.RowPillButton
import com.tunemate.app.ui.screens.settings.TuneField
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/*
 * The preference questions, shared by first-run onboarding and Profile > Music preferences.
 * The server's reference (GET /reference) says onboarding has 4 steps (ONBOARDING_STEPS = 4),
 * so the questions are split into four pages; Profile edits one page at a time and never sends
 * onboarding_step.
 */

/** Server limits (backend preferences.py). */
const val MAX_ARTISTS = 20
const val MAX_TEXT = 80
const val MINOR_AGE_GROUP = "under_18"

/** One onboarding page and the server fields it owns. */
enum class PrefStep(val title: String, val fields: List<String>) {
    About("About you", listOf("age_group", "region_code", "city")),
    Languages("Your languages", listOf("languages")),
    Sound("Your sound", listOf("genres", "regional_styles", "artists")),
    Times("When you listen", listOf("listening_times", "listening_contexts")),
}

/** The answers being edited (a local copy of PreferencesOut's answer fields). */
@Serializable
data class PrefsDraft(
    val ageGroup: String? = null,
    val regionCode: String? = null,
    val city: String = "",
    val languages: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val regionalStyles: List<String> = emptyList(),
    val artists: List<String> = emptyList(),
    val listeningTimes: List<String> = emptyList(),
    val listeningContexts: List<String> = emptyList(),
) {
    val isMinor: Boolean get() = ageGroup == MINOR_AGE_GROUP

    /** The fields of [step] as a raw PATCH body (explicit nulls clear an answer). */
    fun patchFor(step: PrefStep, extra: JsonObjectExtras = JsonObjectExtras()): JsonObject = buildJsonObject {
        for (field in step.fields) putField(field)
        extra.onboardingStep?.let { put("onboarding_step", it) }
        if (extra.complete) put("complete", true)
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putField(field: String) {
        when (field) {
            "age_group" -> put("age_group", ageGroup)
            "region_code" -> put("region_code", regionCode)
            "city" -> put("city", city.trim().ifBlank { null })
            "languages" -> putJsonArray("languages") { languages.forEach { add(it) } }
            "genres" -> putJsonArray("genres") { genres.forEach { add(it) } }
            "regional_styles" -> putJsonArray("regional_styles") { regionalStyles.forEach { add(it) } }
            "artists" -> putJsonArray("artists") { artists.forEach { add(it) } }
            "listening_times" -> putJsonArray("listening_times") { listeningTimes.forEach { add(it) } }
            "listening_contexts" -> putJsonArray("listening_contexts") { listeningContexts.forEach { add(it) } }
        }
    }

    companion object {
        fun from(p: PreferencesOut) = PrefsDraft(
            ageGroup = p.ageGroup,
            regionCode = p.regionCode,
            city = p.city.orEmpty(),
            languages = p.languages,
            genres = p.genres,
            regionalStyles = p.regionalStyles,
            artists = p.artists,
            listeningTimes = p.listeningTimes,
            listeningContexts = p.listeningContexts,
        )

        /** Saves the draft across process death / configuration changes as JSON. */
        val Saver: Saver<PrefsDraft?, String> = Saver(
            save = { it?.let { d -> TuneJson.encodeToString(serializer(), d) } ?: "" },
            restore = { s -> if (s.isEmpty()) null else runCatching { TuneJson.decodeFromString(serializer(), s) }.getOrNull() },
        )

        /** "Remove profile details" (F-017): every answer cleared, the account stays. */
        fun clearedPatch(): JsonObject = buildJsonObject {
            put("age_group", null as String?)
            put("country", null as String?)
            put("region_code", null as String?)
            put("city", null as String?)
            for (key in listOf("languages", "genres", "artists", "regional_styles", "listening_times", "listening_contexts")) {
                putJsonArray(key) { }
            }
        }
    }
}

/** Onboarding-only fields added to a step's PATCH body. */
data class JsonObjectExtras(val onboardingStep: Int? = null, val complete: Boolean = false)

private fun <T> List<T>.toggled(item: T): List<T> = if (item in this) this - item else this + item

/** Label lookup for a reference list. */
fun List<RefOption>.labelOf(value: String?): String? = value?.let { v -> firstOrNull { it.value == v }?.label ?: v }

fun List<RefOption>.labelsOf(values: List<String>): List<String> = values.map { v -> firstOrNull { it.value == v }?.label ?: v }

/** The states and union territories of India from the reference. */
val ReferenceOut.states: List<RefOption> get() = regions["IN"].orEmpty()

private val TIME_HINTS = mapOf(
    "morning" to "6 am to noon",
    "afternoon" to "noon to 5 pm",
    "evening" to "5 pm to 10 pm",
    "late_night" to "after 10 pm",
)

private val TIME_ICONS: Map<String, ImageVector> = mapOf(
    "morning" to Icons.Rounded.WbTwilight,
    "afternoon" to Icons.Rounded.WbSunny,
    "evening" to Icons.Rounded.WbTwilight,
    "late_night" to Icons.Rounded.Bedtime,
)

private val CONTEXT_ICONS: Map<String, ImageVector> = mapOf(
    "study" to Icons.AutoMirrored.Rounded.MenuBook,
    "workout" to Icons.Rounded.FitnessCenter,
    "relax" to Icons.Rounded.Spa,
    "travel" to Icons.Rounded.Flight,
)

// ------------------------------------------------------------------ question layout

/** A question block: title, optional help line, the answer control. */
@Composable
fun Question(title: String, modifier: Modifier = Modifier, help: String? = null, optional: Boolean = false, icon: ImageVector? = null, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(bottom = Spacing.section)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = TuneColors.Navy, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
            if (optional) {
                Spacer(Modifier.width(Spacing.x2))
                Text("optional", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
            }
        }
        if (help != null) {
            Spacer(Modifier.height(2.dp))
            Text(help, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
        }
        Spacer(Modifier.height(Spacing.x3))
        content()
    }
}

/** "Because you are under 18…" note (F-014). */
@Composable
fun MinorNote(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(TuneShapes.sm).background(TuneColors.Sage.copy(alpha = 0.45f)).padding(Spacing.x3),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Rounded.Shield, null, tint = TuneColors.Navy, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Spacing.x2))
        Text(text, style = MaterialTheme.typography.bodySmall, color = TuneColors.Navy)
    }
}

// ------------------------------------------------------------------ controls

/** Big tappable cards for small fixed sets (age groups, times, activities). */
@Composable
fun OptionCards(
    options: List<RefOption>,
    selected: List<String>,
    onToggle: (String) -> Unit,
    columns: Int,
    modifier: Modifier = Modifier,
    icons: Map<String, ImageVector> = emptyMap(),
    hints: Map<String, String> = emptyMap(),
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
        options.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                row.forEach { option ->
                    OptionCard(
                        option = option,
                        on = option.value in selected,
                        icon = icons[option.value],
                        hint = hints[option.value],
                        onClick = { onToggle(option.value) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun OptionCard(option: RefOption, on: Boolean, icon: ImageVector?, hint: String?, onClick: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (on) TuneColors.Primary else TuneColors.Surface, tween(Motion.SHORT), label = "cardBg")
    val fg by animateColorAsState(if (on) TuneColors.OnNavy else TuneColors.Navy, tween(Motion.SHORT), label = "cardFg")
    Box(
        modifier
            .pressScale(interaction)
            .clip(TuneShapes.md)
            .background(bg)
            .then(if (on) Modifier else Modifier.border(1.dp, TuneColors.Taupe, TuneShapes.md))
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Checkbox, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = Spacing.x3, vertical = Spacing.x3),
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (icon != null) {
                Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(6.dp))
            }
            Text(option.label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hint != null) Text(hint, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.75f))
        }
        AnimatedVisibility(on, modifier = Modifier.align(Alignment.TopEnd), enter = scaleIn(Motion.likePop()) + fadeIn(), exit = scaleOut() + fadeOut()) {
            Box(Modifier.size(18.dp).clip(TuneShapes.circle).background(TuneColors.Sage), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, null, tint = TuneColors.Navy, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** Wrapped chips for many-choice lists (genres, regional styles). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(options: List<RefOption>, selected: List<String>, onToggle: (String) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.x2), verticalArrangement = Arrangement.spacedBy(Spacing.x2)) {
        options.forEach { option ->
            TuneChip(option.label, selected = option.value in selected, onClick = { onToggle(option.value) })
        }
    }
}

/**
 * A searchable list: one choice (state) or many (languages). With [ordered], the position of each
 * pick is shown (the first language counts most).
 */
@Composable
fun SearchPick(
    label: String,
    options: List<RefOption>,
    selected: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    ordered: Boolean = false,
) {
    var term by rememberSaveable { mutableStateOf("") }
    val shown = remember(options, term) {
        val q = term.trim().lowercase()
        if (q.isEmpty()) options
        else options.filter { "${it.label} ${it.native.orEmpty()} ${it.value}".lowercase().contains(q) }
    }
    Column(modifier.fillMaxWidth()) {
        TuneField(
            value = term,
            onValueChange = { term = it },
            placeholder = placeholder,
            leading = Icons.Rounded.Search,
            imeAction = ImeAction.Search,
            trailing = {
                if (term.isNotEmpty()) {
                    TuneIconButton(Icons.Rounded.Close, "Clear search", onClick = { term = "" }, tint = TuneColors.TextSecondary, iconSize = 20.dp)
                }
            },
        )
        Spacer(Modifier.height(Spacing.x2))
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp)
                .clip(TuneShapes.md)
                .background(TuneColors.Surface)
                .verticalScroll(rememberScrollState())
                .animateContentSize(),
        ) {
            if (shown.isEmpty()) {
                Text(
                    "Nothing matches “$term”",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TuneColors.TextSecondary,
                    modifier = Modifier.padding(Spacing.x4),
                )
            }
            shown.forEach { option ->
                val index = selected.indexOf(option.value)
                PickRow(option, index, ordered, label) { onPick(option.value) }
            }
        }
    }
}

@Composable
private fun PickRow(option: RefOption, index: Int, ordered: Boolean, group: String, onClick: () -> Unit) {
    val on = index >= 0
    val bg by animateColorAsState(if (on) TuneColors.Cream.copy(alpha = 0.6f) else TuneColors.Surface, tween(Motion.SHORT), label = "pickBg")
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(role = Role.Checkbox, onClickLabel = "$group: ${option.label}", onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = Spacing.x4, vertical = Spacing.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(option.label, style = MaterialTheme.typography.bodyLarge, color = TuneColors.Navy)
            val native = option.native
            if (!native.isNullOrBlank() && native != option.label) {
                Text(native, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
            }
        }
        val scale by animateFloatAsState(if (on) 1f else 0.85f, Motion.likePop(), label = "tick")
        Box(
            Modifier
                .size(24.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(TuneShapes.circle)
                .background(if (on) TuneColors.Primary else TuneColors.Surface)
                .then(if (on) Modifier else Modifier.border(1.5.dp, TuneColors.Taupe, TuneShapes.circle)),
            contentAlignment = Alignment.Center,
        ) {
            if (on) {
                if (ordered) Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavy)
                else Icon(Icons.Rounded.Check, null, tint = TuneColors.OnNavy, modifier = Modifier.size(14.dp))
            }
        }
    }
}

/** Favourite artists: type a name, add it (max 20, case-insensitive de-duplication). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtistInput(value: List<String>, onChange: (List<String>) -> Unit, modifier: Modifier = Modifier) {
    var draft by rememberSaveable { mutableStateOf("") }
    val full = value.size >= MAX_ARTISTS
    val add = {
        val name = draft.trim().replace(Regex("\\s+"), " ")
        if (name.isNotEmpty() && !full) {
            if (value.none { it.equals(name, ignoreCase = true) }) onChange(value + name)
            draft = ""
        }
    }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TuneField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = if (full) "That's 20, the most you can add" else "Type a name",
                leading = Icons.Rounded.Person,
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
                onImeAction = add,
                maxLength = MAX_TEXT,
                enabled = !full,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.x2))
            RowPillButton("Add", onClick = add, enabled = draft.isNotBlank() && !full, filled = true)
        }
        AnimatedVisibility(value.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            FlowRow(
                Modifier.fillMaxWidth().padding(top = Spacing.x3).animateContentSize(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.x2),
                verticalArrangement = Arrangement.spacedBy(Spacing.x2),
            ) {
                value.forEach { name ->
                    Row(
                        Modifier.height(36.dp).clip(TuneShapes.pill).background(TuneColors.Fill).padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, style = MaterialTheme.typography.labelLarge, color = TuneColors.OnNavy, maxLines = 1)
                        Box(
                            Modifier.size(28.dp).clip(TuneShapes.circle).clickable(onClickLabel = "Remove $name") { onChange(value - name) },
                            contentAlignment = Alignment.Center,
                        ) {
                            // Named once, by the clickable's label (it was announced twice).
                            Icon(Icons.Rounded.Close, null, tint = TuneColors.OnNavy, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ the four pages

/**
 * Page content for [step]. [name]/[onName] are shown on the About page during first-run
 * onboarding only (Profile edits the name in its header).
 */
@Composable
fun PrefStepContent(
    step: PrefStep,
    ref: ReferenceOut,
    draft: PrefsDraft,
    onDraft: (PrefsDraft) -> Unit,
    modifier: Modifier = Modifier,
    name: String? = null,
    onName: ((String) -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        when (step) {
            PrefStep.About -> {
                if (name != null && onName != null) {
                    Question("What should we call you?") {
                        TuneField(
                            value = name,
                            onValueChange = onName,
                            placeholder = "Your name",
                            leading = Icons.Rounded.Person,
                            capitalization = KeyboardCapitalization.Words,
                            maxLength = MAX_TEXT,
                            autofill = androidx.compose.ui.autofill.ContentType.PersonFullName,
                        )
                    }
                }
                Question("Your age group", help = "Only the group, never your birthday.") {
                    OptionCards(
                        options = ref.ageGroups,
                        selected = listOfNotNull(draft.ageGroup),
                        onToggle = { key -> onDraft(draft.copy(ageGroup = if (draft.ageGroup == key) null else key)) },
                        columns = 3,
                    )
                    AnimatedVisibility(draft.isMinor, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        MinorNote(
                            "Because you are under 18, TuneMate won't record what you listen to. Suggestions will use only the answers you give here.",
                            Modifier.padding(top = Spacing.x3),
                        )
                    }
                }
                Question("Where are you from?", help = "Your state helps us find music from home.", optional = true, icon = Icons.Rounded.LocationOn) {
                    SearchPick(
                        label = "State or union territory",
                        options = ref.states,
                        selected = listOfNotNull(draft.regionCode),
                        onPick = { key -> onDraft(draft.copy(regionCode = if (draft.regionCode == key) null else key)) },
                        placeholder = "Search states",
                    )
                    Spacer(Modifier.height(Spacing.x3))
                    TuneField(
                        value = draft.city,
                        onValueChange = { onDraft(draft.copy(city = it)) },
                        placeholder = "City (optional)",
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                        maxLength = MAX_TEXT,
                    )
                }
            }
            PrefStep.Languages -> {
                Question("Languages you listen in", help = "Pick as many as you like. The first one counts most.") {
                    SearchPick(
                        label = "Languages",
                        options = ref.languages,
                        selected = draft.languages,
                        onPick = { key -> onDraft(draft.copy(languages = draft.languages.toggled(key))) },
                        placeholder = "Search languages",
                        ordered = true,
                    )
                }
            }
            PrefStep.Sound -> {
                Question("Genres you love") {
                    ChipFlow(ref.genres, draft.genres, { key -> onDraft(draft.copy(genres = draft.genres.toggled(key))) })
                }
                Question("Regional and traditional music") {
                    ChipFlow(ref.regionalStyles, draft.regionalStyles, { key -> onDraft(draft.copy(regionalStyles = draft.regionalStyles.toggled(key))) })
                }
                Question("Favourite artists", optional = true, help = "Up to $MAX_ARTISTS.") {
                    ArtistInput(draft.artists, { onDraft(draft.copy(artists = it)) })
                }
            }
            PrefStep.Times -> {
                Question("When do you usually listen?") {
                    OptionCards(
                        options = ref.listeningTimes,
                        selected = draft.listeningTimes,
                        onToggle = { key -> onDraft(draft.copy(listeningTimes = draft.listeningTimes.toggled(key))) },
                        columns = 2,
                        icons = TIME_ICONS,
                        hints = TIME_HINTS,
                    )
                }
                Question("What do you play music for?") {
                    OptionCards(
                        options = ref.listeningContexts,
                        selected = draft.listeningContexts,
                        onToggle = { key -> onDraft(draft.copy(listeningContexts = draft.listeningContexts.toggled(key))) },
                        columns = 2,
                        icons = CONTEXT_ICONS,
                    )
                }
            }
        }
    }
}
