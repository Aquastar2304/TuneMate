package com.tunemate.app.ui.screens.profile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.PreferencesOut
import com.tunemate.app.core.net.ReferenceOut
import com.tunemate.app.core.net.UserOut
import com.tunemate.app.navigation.BackGuard
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.screens.auth.CodeBoxes
import com.tunemate.app.ui.screens.onboarding.PrefStep
import com.tunemate.app.ui.screens.onboarding.PrefStepContent
import com.tunemate.app.ui.screens.onboarding.PrefsDraft
import com.tunemate.app.ui.screens.onboarding.ProblemCard
import com.tunemate.app.ui.screens.settings.InlineActions
import com.tunemate.app.ui.screens.settings.RowPillButton
import com.tunemate.app.ui.screens.settings.SettingRow
import com.tunemate.app.ui.screens.settings.TuneField
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

// ------------------------------------------------------------------ stat tile

/** A tappable stat: icon, big number (skeleton while loading, "–" when unknown) and a label. */
@Composable
fun StatButton(icon: ImageVector, value: Int?, loading: Boolean, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SurfaceCard(modifier, onClick = onClick, padding = Spacing.x4) {
        Column {
            Icon(icon, null, tint = TuneColors.Ocean, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(Spacing.x2))
            Box(Modifier.height(34.dp), contentAlignment = Alignment.CenterStart) {
                if (loading && value == null) {
                    SkeletonBox(Modifier.width(44.dp).height(26.dp), TuneShapes.xs)
                } else {
                    AnimatedContent(
                        targetState = value?.toString() ?: "–",
                        transitionSpec = {
                            (slideInVertically(tween(Motion.MEDIUM)) { it / 2 } + fadeIn(tween(Motion.MEDIUM))) togetherWith
                                (slideOutVertically(tween(Motion.SHORT)) { -it / 2 } + fadeOut(tween(Motion.SHORT)))
                        },
                        label = "stat",
                    ) { text ->
                        Text(text, style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"), color = TuneColors.Navy)
                    }
                }
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ------------------------------------------------------------------ preference edit sheet

/**
 * Edits one page of the music preferences (F-013) in a sheet. Saves only that page's fields
 * (never onboarding_step). Back with unsaved changes asks first.
 */
@Composable
fun PrefEditSheet(step: PrefStep, ref: ReferenceOut, prefs: PreferencesOut, onSaved: (PreferencesOut) -> Unit, dismiss: () -> Unit) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val initial = remember(prefs) { PrefsDraft.from(prefs) }
    var draft by remember(prefs) { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val dirty = draft != initial

    BackGuard(enabled = dirty && !busy) {
        navigator.showDialog(
            DialogSpec(
                title = "Discard your changes?",
                message = "Your edits to ${step.title.lowercase()} won't be saved.",
                confirmLabel = "Discard",
                destructive = true,
                onConfirm = { dismiss() },
            )
        )
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.x1), verticalAlignment = Alignment.CenterVertically) {
            Text(step.title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, modifier = Modifier.weight(1f))
            TuneIconButton(Icons.Rounded.Close, "Close", onClick = dismiss)
        }
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.gutter)
                .padding(top = Spacing.x3),
        ) {
            PrefStepContent(step = step, ref = ref, draft = draft, onDraft = { draft = it })
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x3)) {
            AnimatedVisibility(problem != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                ProblemCard(problem.orEmpty(), Modifier.padding(bottom = Spacing.x3))
            }
            PrimaryButton(
                "Save",
                onClick = {
                    busy = true
                    problem = null
                    scope.launch {
                        try {
                            val saved = container.api.updatePreferencesRaw(draft.patchFor(step))
                            onSaved(saved)
                            toast.show("Preferences saved", ToastKind.Ok)
                            dismiss()
                        } catch (e: ApiException) {
                            problem = e.message
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = dirty,
                loading = busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ------------------------------------------------------------------ phone

/**
 * Phone on the account (F-008): add (text or call), verify with the 6-digit code, remove. Shown
 * only when the server can send phone codes (F-002).
 */
@Composable
fun PhoneRow(user: UserOut?) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var stage by rememberSaveable { mutableStateOf("idle") }
    var phone by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var sentTo by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tried by remember { mutableStateOf("") }

    fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: ApiException) {
                error = e.message
                code = ""
            } finally {
                busy = false
            }
        }
    }

    fun send(channel: String) {
        if (phone.trim().length < 8) {
            error = "Enter your phone number with the country code, like +91 98765 43210."
            return
        }
        work {
            val sent = container.auth.phoneStart(phone, channel)
            sentTo = sent.sentTo
            code = ""
            stage = "code"
        }
    }

    fun verify() {
        if (code.length < 6) return
        tried = code
        work {
            container.auth.phoneVerify(phone, code)
            stage = "idle"
            code = ""
            toast.show("Phone added. You can now sign in with a code by text or call.", ToastKind.Ok)
        }
    }

    LaunchedEffect(code, busy) {
        if (code.length < 6) tried = ""
        else if (stage == "code" && !busy && tried != code) verify()
    }

    val current = user?.phone
    SettingRow(
        title = "Phone number",
        icon = Icons.Rounded.PhoneIphone,
        subtitle = if (current != null) "$current, for signing in with a code by text or call." else "Add one to sign in with a code by text or call.",
        trailing = if (stage == "idle") {
            {
                if (current != null) {
                    RowPillButton("Remove", enabled = !busy, destructive = true, onClick = {
                        navigator.showDialog(
                            DialogSpec(
                                title = "Remove your phone?",
                                message = "You won't be able to sign in with a code by text or call until you add it again.",
                                confirmLabel = "Remove",
                                destructive = true,
                                onConfirm = {
                                    work {
                                        container.auth.removePhone()
                                        toast.show("Phone removed", ToastKind.Ok)
                                    }
                                },
                            )
                        )
                    })
                } else {
                    RowPillButton("Add", filled = true, onClick = {
                        error = null
                        stage = "enter"
                    })
                }
            }
        } else null,
        below = if (stage != "idle" || error != null) {
            {
                when (stage) {
                    "enter" -> {
                        TuneField(
                            value = phone,
                            onValueChange = { v -> phone = v.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' } },
                            placeholder = "+91 98765 43210",
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Send,
                            onImeAction = { send("sms") },
                            maxLength = 24,
                            autofill = ContentType.PhoneNumber,
                        )
                        InlineActions {
                            RowPillButton("Text me", filled = true, enabled = !busy && phone.isNotBlank(), onClick = { send("sms") })
                            RowPillButton("Call me", enabled = !busy && phone.isNotBlank(), onClick = { send("call") })
                            TuneTextButton("Cancel", onClick = {
                                error = null
                                stage = "idle"
                            })
                        }
                    }
                    "code" -> {
                        Text("Enter the 6-digit code sent to $sentTo.", style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
                        Spacer(Modifier.height(Spacing.x2))
                        CodeBoxes(code = code, onCodeChange = { code = it }, enabled = !busy, checking = busy, onDone = ::verify)
                        InlineActions {
                            RowPillButton("Verify", filled = true, enabled = !busy && code.length == 6, onClick = ::verify)
                            TuneTextButton("Change number", onClick = {
                                error = null
                                code = ""
                                stage = "enter"
                            })
                        }
                    }
                    else -> Unit
                }
                if (error != null) {
                    Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = TuneColors.Danger, modifier = Modifier.padding(top = Spacing.x2))
                }
            }
        } else null,
    )
}

/** Small unread badge for link rows. */
@Composable
fun CountBadge(count: Int) {
    if (count <= 0) return
    Box(
        Modifier.clip(TuneShapes.pill).background(TuneColors.Navy).padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 9) "9+" else count.toString(), style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavy)
    }
}
