package com.tunemate.app.ui.screens.hobby

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.ServerWake
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LIMIT = 5000
private const val MIN_CHARS = 5

private const val PLACEHOLDER =
    "For example: I go running early in the morning, study for two hours after dinner, and paint on Sunday afternoons."

private val EXAMPLES = listOf(
    "I go running every morning around 6.",
    "I study for about two hours after dinner.",
    "On Sunday evenings I like to sketch.",
    "I practise guitar on Saturday afternoons.",
    "I meditate for 20 minutes before bed.",
    "I go to the gym on weekday evenings.",
)

private val PROGRESS_LINES = listOf(
    "Reading your week…",
    "Finding your activities…",
    "Working out the times…",
    "Matching a mood to each one…",
)

/** A shown problem: title + message (the text is never cleared on failure, F-018). */
private data class InputProblem(val title: String, val message: String, val offline: Boolean = false)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HobbyInputScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current

    var text by rememberSaveable { mutableStateOf("") }
    var prefilled by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problemTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var problemMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var problemOffline by rememberSaveable { mutableStateOf(false) }
    var hasSaved by remember { mutableStateOf(false) }
    val wake by container.serverWake.state.collectAsState()

    val problem = problemTitle?.let { InputProblem(it, problemMessage.orEmpty(), problemOffline) }
    fun setProblem(p: InputProblem?) {
        problemTitle = p?.title
        problemMessage = p?.message
        problemOffline = p?.offline ?: false
    }

    // A review in progress (saved to a file): offer to continue it and keep its text.
    LaunchedEffect(Unit) {
        val saved = withContext(Dispatchers.IO) { container.hobbies.savedReview() }
        hasSaved = saved != null
        if (!prefilled) {
            prefilled = true
            if (saved != null && text.isBlank()) text = saved.text.take(LIMIT)
        }
    }

    val ready = text.trim().length >= MIN_CHARS && !busy

    fun analyze() {
        if (!ready) return
        val input = text.trim()
        busy = true
        setProblem(null)
        scope.launch {
            try {
                val result = container.hobbies.analyze(input)
                if (result.hobbies.isEmpty()) {
                    withContext(Dispatchers.IO) { container.hobbies.clearReview() }
                    hasSaved = false
                    setProblem(
                        InputProblem(
                            "We could not find any hobbies in that.",
                            if (result.unresolved.isNotEmpty()) "Try saying what you do and when, one activity per sentence."
                            else "Try describing an activity, like \"I go running every morning\".",
                        )
                    )
                } else {
                    hasSaved = true
                    navigator.navigate(Route.HobbyReview)
                }
            } catch (e: ApiException) {
                setProblem(
                    when {
                        e.isOffline -> InputProblem("You're offline", "Connect to the internet and try again. Your text is kept.", offline = true)
                        e.isWaking -> InputProblem("That took longer than usual.", "The server was waking up. Try again in a moment; your text is kept.")
                        else -> InputProblem("That didn't work", e.message)
                    }
                )
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader("Your routine")
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.ime)
                .padding(start = Spacing.gutter, end = Spacing.gutter, top = 4.dp, bottom = chrome.calculateBottomPadding() + Spacing.x6),
        ) {
            Text("FOR YOUR HOBBIES", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
            Spacer(Modifier.height(6.dp))
            Text("What does your week look like?", style = MaterialTheme.typography.headlineMedium, color = TuneColors.Navy)
            Spacer(Modifier.height(6.dp))
            Text(
                "Describe what you do and when. TuneMate turns each activity into a playlist and can remind you when it's time.",
                style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
            )

            AnimatedVisibility(hasSaved && !busy, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                SurfaceCard(Modifier.fillMaxWidth().padding(top = Spacing.x4), color = TuneColors.Cream, onClick = { navigator.navigate(Route.HobbyReview) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.EditNote, null, tint = TuneColors.Navy)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Hobbies waiting for review", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                            Text("Pick up where you left off.", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
                        }
                        TuneTextButton("Continue", { navigator.navigate(Route.HobbyReview) })
                    }
                }
            }

            AnimatedVisibility(problem != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                val p = problem ?: InputProblem("", "")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.x4)
                        .clip(TuneShapes.md)
                        .background(TuneColors.Surface)
                        .padding(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Rounded.WarningAmber, null, tint = if (p.offline) TuneColors.Navy else TuneColors.Warning, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                        Spacer(Modifier.height(2.dp))
                        Text(p.message, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(Spacing.x4))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(LIMIT) },
                placeholder = { Text(PLACEHOLDER, style = MaterialTheme.typography.bodyLarge, color = TuneColors.TextSecondary) },
                textStyle = MaterialTheme.typography.bodyLarge,
                enabled = !busy,
                shape = TuneShapes.md,
                colors = tuneFieldColors(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val left = text.trim().length
                Text(
                    if (left in 1 until MIN_CHARS) "A few more words…" else "Nothing is saved until you confirm.",
                    style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, modifier = Modifier.weight(1f),
                )
                Text(
                    "%,d / %,d".format(text.length, LIMIT),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (text.length >= LIMIT) TuneColors.Danger else TuneColors.TextSecondary,
                )
            }

            Spacer(Modifier.height(Spacing.x4))
            AnalyzeProgress(busy, wake == ServerWake.State.Waking)
            PrimaryButton(
                text = if (busy) "Finding your hobbies…" else "Find my hobbies",
                onClick = { analyze() },
                enabled = ready,
                loading = busy,
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(Spacing.section))
            Text("NEED A START? TAP TO ADD", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EXAMPLES.forEach { sentence ->
                    TuneChip("+ $sentence", selected = false, onClick = {
                        if (!busy) {
                            val base = text.trim()
                            text = ((if (base.isNotEmpty()) "$base " else "") + sentence).take(LIMIT)
                        }
                    })
                }
            }

            Spacer(Modifier.height(Spacing.section))
            Tip(Icons.Rounded.Schedule, "Say when.", "\"after dinner\", \"around 6\" or \"on Sunday evenings\" all work.")
            Tip(Icons.Rounded.EditNote, "One activity per sentence", "gives the cleanest results.")
            Tip(Icons.Rounded.Check, "Nothing is saved yet.", "You can review and fix everything next.")
        }
    }
}

/** While analysing: a progress bar with rotating lines, or the waking message. */
@Composable
private fun AnalyzeProgress(busy: Boolean, waking: Boolean) {
    var line by remember { mutableIntStateOf(0) }
    LaunchedEffect(busy) {
        line = 0
        while (busy) {
            delay(1_800)
            line = (line + 1) % PROGRESS_LINES.size
        }
    }
    AnimatedVisibility(busy, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.fillMaxWidth().padding(bottom = Spacing.x4)) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(TuneShapes.pill),
                color = TuneColors.Navy,
                trackColor = TuneColors.SurfaceDim,
            )
            Spacer(Modifier.height(8.dp))
            val message = if (waking) "Waking up the server… this can take up to a minute." else PROGRESS_LINES[line]
            AnimatedContent(message, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "analyzeLine") { m ->
                Text(m, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun Tip(icon: ImageVector, strong: String, rest: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = TuneColors.Navy, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(
            buildTip(strong, rest),
            style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
        )
    }
}

private fun buildTip(strong: String, rest: String) = androidx.compose.ui.text.buildAnnotatedString {
    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold, color = TuneColors.Navy))
    append(strong)
    pop()
    append(" ")
    append(rest)
}

