package com.tunemate.app.ui.screens.onboarding

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.PreferencesOut
import com.tunemate.app.core.net.ReferenceOut
import com.tunemate.app.navigation.BackGuard
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.screens.auth.TuneLogo
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * First-run onboarding (F-012). Four pages, as the server reference says (onboarding_steps = 4):
 * About you, Your languages, Your sound, When you listen; then "You're all set".
 *
 * Every page is saved when the listener moves on (PATCH /me/preferences with onboarding_step), so
 * the app resumes at the same page. "Skip" saves only the position; "Skip for now" finishes now.
 * Back goes to the previous page through [BackGuard]. Finishing sends `complete = true`, then
 * "Start listening" refreshes /auth/me and the session gate moves to Home by itself.
 */
@Composable
fun OnboardingScreen() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val steps = PrefStep.entries

    var ref by remember { mutableStateOf<ReferenceOut?>(null) }
    var loadError by remember { mutableStateOf<ApiException?>(null) }
    var loadKey by remember { mutableIntStateOf(0) }

    var step by rememberSaveable { mutableIntStateOf(-1) }
    var draft by rememberSaveable(stateSaver = PrefsDraft.Saver) { mutableStateOf<PrefsDraft?>(null) }
    var name by rememberSaveable { mutableStateOf(container.session.current?.user?.displayName.orEmpty()) }
    var finished by rememberSaveable { mutableStateOf(false) }
    var lockedMinor by rememberSaveable { mutableStateOf(false) }
    var forward by rememberSaveable { mutableStateOf(true) }

    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(loadKey) {
        loadError = null
        try {
            coroutineScope {
                val r = async { container.reference.get() }
                val p = async { container.api.preferences() }
                val prefs = p.await()
                ref = r.await()
                if (draft == null) draft = PrefsDraft.from(prefs)
                if (step < 0) step = prefs.onboardingStep.coerceIn(0, steps.size - 1)
            }
        } catch (e: ApiException) {
            loadError = e
        }
    }

    BackGuard(enabled = !finished && step > 0) {
        if (!busy) {
            problem = null
            forward = false
            step -= 1
        }
    }

    suspend fun save(body: kotlinx.serialization.json.JsonObject): PreferencesOut? = try {
        container.api.updatePreferencesRaw(body)
    } catch (e: ApiException) {
        problem = e.message
        null
    }

    fun refreshUserAndLeave() {
        busy = true
        problem = null
        scope.launch {
            try {
                container.auth.me()
            } catch (e: ApiException) {
                problem = e.message
            } finally {
                busy = false
            }
        }
    }

    val serverSteps = (ref?.onboardingSteps ?: steps.size).coerceAtLeast(1)

    fun next(skip: Boolean) {
        val current = draft ?: return
        if (busy || step < 0) return
        val page = steps[step]
        val last = step == steps.size - 1
        busy = true
        problem = null
        scope.launch {
            try {
                if (!skip && page == PrefStep.About) {
                    val wanted = name.trim()
                    if (wanted.isNotEmpty() && wanted != container.session.current?.user?.displayName) {
                        try {
                            container.auth.updateProfile(displayName = wanted)
                        } catch (e: ApiException) {
                            problem = e.message
                            return@launch
                        }
                    }
                }
                val extras = JsonObjectExtras(onboardingStep = minOf(step + 1, serverSteps), complete = last)
                val body = if (skip) {
                    kotlinx.serialization.json.buildJsonObject {
                        extras.onboardingStep?.let { put("onboarding_step", kotlinx.serialization.json.JsonPrimitive(it)) }
                        if (last) put("complete", kotlinx.serialization.json.JsonPrimitive(true))
                    }
                } else {
                    current.patchFor(page, extras)
                }
                val saved = save(body) ?: return@launch
                if (last) {
                    lockedMinor = saved.personalisationLocked == "minor"
                    finished = true
                } else {
                    forward = true
                    step += 1
                }
            } finally {
                busy = false
            }
        }
    }

    fun skipAll() {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                val saved = save(kotlinx.serialization.json.buildJsonObject { put("complete", kotlinx.serialization.json.JsonPrimitive(true)) })
                if (saved != null) container.auth.me()
            } catch (e: ApiException) {
                problem = e.message
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Backdrop.page)) {
        AnimatedContent(
            targetState = finished,
            transitionSpec = { fadeIn(tween(Motion.LONG)) togetherWith fadeOut(tween(Motion.SHORT)) },
            label = "onboardingDone",
        ) { done ->
            if (done) {
                AllSetScreen(
                    name = name,
                    summary = summaryOf(draft, ref),
                    lockedMinor = lockedMinor,
                    busy = busy,
                    problem = problem,
                    onStart = ::refreshUserAndLeave,
                )
            } else {
                Column(Modifier.fillMaxSize()) {
                    OnboardingHeader(
                        step = step.coerceAtLeast(0),
                        total = steps.size,
                        title = steps[step.coerceIn(0, steps.size - 1)].title,
                        showBack = step > 0,
                        busy = busy,
                        loaded = ref != null && draft != null,
                        onBack = {
                            problem = null
                            forward = false
                            step -= 1
                        },
                        onSkipAll = ::skipAll,
                    )
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val r = ref
                        val d = draft
                        when {
                            loadError != null && (r == null || d == null) -> ErrorState(
                                message = loadError?.message.orEmpty(),
                                offline = loadError?.isOffline == true,
                                onRetry = { loadKey++ },
                                modifier = Modifier.align(Alignment.Center),
                            )
                            r == null || d == null || step < 0 -> OnboardingSkeleton()
                            else -> AnimatedContent(
                                targetState = step,
                                transitionSpec = {
                                    val dir = if (forward) 1 else -1
                                    (slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 3 * dir } + fadeIn(tween(Motion.MEDIUM))) togetherWith
                                        (slideOutHorizontally(tween(Motion.SHORT)) { -it / 3 * dir } + fadeOut(tween(Motion.SHORT)))
                                },
                                label = "onboardingStep",
                            ) { s ->
                                Column(
                                    Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = Spacing.gutter)
                                        .padding(top = Spacing.x5, bottom = Spacing.x6),
                                ) {
                                    PrefStepContent(
                                        step = steps[s],
                                        ref = r,
                                        draft = d,
                                        onDraft = { draft = it },
                                        name = if (steps[s] == PrefStep.About) name else null,
                                        onName = if (steps[s] == PrefStep.About) ({ value: String -> name = value }) else null,
                                    )
                                }
                            }
                        }
                    }
                    OnboardingFooter(
                        last = step == steps.size - 1,
                        busy = busy,
                        enabled = ref != null && draft != null && step >= 0,
                        problem = problem,
                        onSkip = { next(skip = true) },
                        onNext = { next(skip = false) },
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingHeader(
    step: Int,
    total: Int,
    title: String,
    showBack: Boolean,
    busy: Boolean,
    loaded: Boolean,
    onBack: () -> Unit,
    onSkipAll: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
            .background(TuneColors.Cream)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(bottom = Spacing.x5),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = Spacing.x1), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp)) {
                androidx.compose.animation.AnimatedVisibility(showBack, enter = fadeIn(), exit = fadeOut()) {
                    TuneIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Previous step", onClick = onBack, enabled = !busy)
                }
            }
            Text(
                "Step ${step + 1} of $total · $title",
                style = MaterialTheme.typography.labelLarge,
                color = TuneColors.Navy,
                modifier = Modifier.weight(1f),
            )
            TuneTextButton("Skip for now", onClick = onSkipAll, enabled = !busy && loaded)
        }
        StepProgress(step = step, total = total, modifier = Modifier.padding(horizontal = Spacing.gutter))
        AnimatedVisibility(step == 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.x5)) {
                Text("Make TuneMate yours", style = MaterialTheme.typography.headlineMedium, color = TuneColors.Navy)
                Spacer(Modifier.height(Spacing.x1))
                Text(
                    "A few quick questions so the music fits your world. Skip anything you like.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TuneColors.TextSecondary,
                )
            }
        }
    }
}

/** Segmented progress: one pill per page, filled up to the current one. */
@Composable
private fun StepProgress(step: Int, total: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            val color by animateColorAsState(
                if (i <= step) TuneColors.Navy else TuneColors.Taupe.copy(alpha = 0.6f),
                tween(Motion.MEDIUM, easing = Motion.Standard),
                label = "seg$i",
            )
            Box(Modifier.weight(1f).height(6.dp).clip(TuneShapes.pill).background(color))
        }
    }
}

@Composable
private fun OnboardingFooter(
    last: Boolean,
    busy: Boolean,
    enabled: Boolean,
    problem: String?,
    onSkip: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(TuneColors.Paper)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = Spacing.gutter, vertical = Spacing.x3),
    ) {
        AnimatedVisibility(problem != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            ProblemCard(problem.orEmpty(), Modifier.padding(bottom = Spacing.x3))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TuneTextButton("Skip", onClick = onSkip, enabled = enabled && !busy, color = TuneColors.TextSecondary)
            Spacer(Modifier.weight(1f))
            PrimaryButton(
                if (last) "Finish" else "Next",
                onClick = onNext,
                enabled = enabled,
                loading = busy,
                modifier = Modifier.width(160.dp),
            )
        }
    }
}

/** Warning card with a short shake each time the message changes. */
@Composable
fun ProblemCard(message: String, modifier: Modifier = Modifier) {
    val shake = remember { Animatable(0f) }
    LaunchedEffect(message) {
        if (message.isEmpty()) return@LaunchedEffect
        for (x in listOf(10f, -8f, 6f, -4f, 0f)) shake.animateTo(x, tween(50))
    }
    Text(
        message,
        style = MaterialTheme.typography.bodyMedium,
        color = TuneColors.Danger,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationX = shake.value * density }
            .clip(TuneShapes.sm)
            .background(TuneColors.Danger.copy(alpha = 0.08f))
            .padding(Spacing.x3),
    )
}

@Composable
private fun OnboardingSkeleton() {
    Column(Modifier.fillMaxSize().padding(Spacing.gutter)) {
        SkeletonBox(Modifier.fillMaxWidth(0.55f).height(20.dp), TuneShapes.xs)
        Spacer(Modifier.height(Spacing.x3))
        SkeletonBox(Modifier.fillMaxWidth().height(52.dp), TuneShapes.md)
        Spacer(Modifier.height(Spacing.section))
        SkeletonBox(Modifier.fillMaxWidth(0.4f).height(20.dp), TuneShapes.xs)
        Spacer(Modifier.height(Spacing.x3))
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                repeat(3) { SkeletonBox(Modifier.weight(1f).height(64.dp), TuneShapes.md) }
            }
            Spacer(Modifier.height(Spacing.gridGap))
        }
        Spacer(Modifier.height(Spacing.section))
        SkeletonBox(Modifier.fillMaxWidth().height(200.dp), TuneShapes.md)
    }
}

private fun summaryOf(draft: PrefsDraft?, ref: ReferenceOut?): String {
    if (draft == null || ref == null) return ""
    val langs = ref.languages.labelsOf(draft.languages).take(3)
    val place = ref.states.labelOf(draft.regionCode)
    return listOfNotNull(
        if (langs.isNotEmpty()) "${langs.joinToString(", ")} music" else null,
        place?.let { "from $it" },
    ).joinToString(" ")
}

/** "You're all set": a big check popping in, the summary, and "Start listening". */
@Composable
private fun AllSetScreen(name: String, summary: String, lockedMinor: Boolean, busy: Boolean, problem: String?, onStart: () -> Unit) {
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, Motion.likePop()) }
    val first = name.trim().split(" ").firstOrNull().orEmpty()
    Column(
        Modifier
            .fillMaxSize()
            .background(TuneColors.Cream)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars))
            .padding(Spacing.gutter),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            TuneLogo(size = 72.dp, live = true)
        }
        Spacer(Modifier.height(Spacing.x6))
        Box(
            Modifier
                .size(88.dp)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = pop.value.coerceIn(0f, 1f) }
                .clip(TuneShapes.circle)
                .background(TuneColors.Fill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Check, null, tint = TuneColors.OnNavy, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(Spacing.x6))
        Text(
            if (first.isNotEmpty()) "You're all set, $first" else "You're all set",
            style = MaterialTheme.typography.headlineMedium,
            color = TuneColors.Navy,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.x2))
        Text(
            (if (summary.isNotEmpty()) "$summary. " else "") + "We'll keep learning as you listen.",
            style = MaterialTheme.typography.bodyLarge,
            color = TuneColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        if (lockedMinor) {
            Spacer(Modifier.height(Spacing.x4))
            MinorNote("Listening history is off for under-18 accounts.")
        }
        Spacer(Modifier.height(Spacing.x3))
        Text(
            "You can change any of this in Profile, under Music preferences.",
            style = MaterialTheme.typography.bodySmall,
            color = TuneColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.x8))
        AnimatedVisibility(problem != null) { ProblemCard(problem.orEmpty(), Modifier.padding(bottom = Spacing.x3)) }
        PrimaryButton("Start listening", onClick = onStart, loading = busy, modifier = Modifier.fillMaxWidth())
    }
}
