package com.tunemate.app.ui.screens.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.AuthMethods
import com.tunemate.app.core.net.ServerWake
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.screens.settings.TuneField
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.TimeZone

private val MOMENTS = listOf("morning run", "study session", "Sunday cooking", "late-night drive", "gym hour", "slow evening")

private const val VIEW_FORM = "form"
private const val VIEW_VERIFY = "verify"
private const val VIEW_CHOOSE = "choose"
private const val VIEW_CODE = "code"

/**
 * Sign in (F-003), create an account with an emailed code (F-001), or sign in with a one-time
 * code by email, text or call (F-004), with the options the server reports (F-002). The screen
 * never navigates: a stored session moves the gate to Onboarding or Home by itself.
 *
 * The API has no password-reset route; "Forgot password?" leads to code sign-in when the server
 * offers codes.
 */
@Composable
fun AuthScreen() {
    val container = LocalAppContainer.current
    val auth = container.auth
    val scope = rememberCoroutineScope()
    val wake by container.serverWake.state.collectAsState()

    var view by rememberSaveable { mutableStateOf(VIEW_FORM) }
    var register by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }

    // Registration code step.
    var pendingEmail by rememberSaveable { mutableStateOf("") }
    var registerResendAfter by rememberSaveable { mutableIntStateOf(30) }

    // Passwordless code.
    var via by rememberSaveable { mutableStateOf("email") }
    var codeEmail by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var codeChannel by rememberSaveable { mutableStateOf("email") }
    var sentTo by rememberSaveable { mutableStateOf("") }
    var codeResendAfter by rememberSaveable { mutableIntStateOf(30) }

    var countdownKey by rememberSaveable { mutableIntStateOf(0) }
    var methods by remember { mutableStateOf<AuthMethods?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorKey by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }
    var reason by remember { mutableStateOf(container.session.consumeSignOutReason()) }
    var fieldErrors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(Unit) {
        methods = try {
            auth.methods()
        } catch (_: ApiException) {
            null
        }
    }
    val m = methods
    val codesOffered = m != null && (m.emailCode || m.phoneCode)

    fun fail(e: ApiException) {
        error = e.message
        errorKey++
    }

    fun clearMessages() {
        error = null
        notice = null
        reason = null
        fieldErrors = emptyMap()
    }

    fun launchAuth(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        notice = null
        reason = null
        scope.launch {
            try {
                block()
            } catch (e: ApiException) {
                fail(e)
            } finally {
                busy = false
            }
        }
    }

    fun submitForm() {
        val problems = buildMap {
            if (register && name.isBlank()) put("name", "Enter your name.")
            if (!email.trim().matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) put("email", "Enter a valid email address.")
            if (password.isEmpty()) put("password", "Enter your password.")
            else if (register && password.length < 8) put("password", "Use at least 8 characters.")
            else if (password.length > 128) put("password", "Use at most 128 characters.")
        }
        fieldErrors = problems
        if (problems.isNotEmpty()) {
            errorKey++
            return
        }
        launchAuth {
            if (register) {
                val started = auth.registerStart(email, password, name)
                if (started.verificationRequired) {
                    pendingEmail = started.email.ifBlank { email.trim().lowercase() }
                    registerResendAfter = started.resendAfter ?: 30
                    countdownKey++
                    view = VIEW_VERIFY
                }
                // Otherwise the server answered with a token: the session gate moves on.
            } else {
                auth.login(email, password)
            }
        }
    }

    fun sendCode(channel: String) {
        val byEmail = channel == "email"
        if (byEmail && !codeEmail.trim().contains("@")) {
            fieldErrors = mapOf("codeEmail" to "Enter your email.")
            errorKey++
            return
        }
        if (!byEmail && phone.trim().length < 8) {
            fieldErrors = mapOf("phone" to "Enter your phone number.")
            errorKey++
            return
        }
        fieldErrors = emptyMap()
        launchAuth {
            val sent = if (byEmail) auth.codeStart("email", email = codeEmail) else auth.codeStart(channel, phone = phone)
            codeChannel = channel
            sentTo = sent.sentTo
            codeResendAfter = sent.resendAfter
            countdownKey++
            view = VIEW_CODE
        }
    }

    Box(Modifier.fillMaxSize().background(TuneColors.Surface)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val heroHeight = (maxHeight * 0.36f).coerceIn(220.dp, 340.dp)
            val screenHeight = maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()) {
                AuthHero(Modifier.fillMaxWidth().height(heroHeight))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = screenHeight - heroHeight + 32.dp)
                        .offset(y = (-32).dp)
                        .clip(TuneShapes.sheet)
                        .background(TuneColors.Surface)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = Spacing.gutter)
                        .padding(top = Spacing.x6, bottom = Spacing.x8),
                ) {
                    Column(Modifier.widthIn(max = 480.dp).align(Alignment.CenterHorizontally)) {
                        AnimatedVisibility(wake == ServerWake.State.Waking, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            InfoNote("Waking up the server. The first sign-in can take up to a minute.", Modifier.padding(bottom = Spacing.x3))
                        }
                        AnimatedVisibility(reason != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            InfoNote(reason.orEmpty(), Modifier.padding(bottom = Spacing.x3))
                        }
                        AnimatedContent(
                            targetState = view,
                            transitionSpec = {
                                val deeper = order(targetState) > order(initialState)
                                val dir = if (deeper) 1 else -1
                                (slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 4 * dir } + fadeIn(tween(Motion.MEDIUM))) togetherWith
                                    (slideOutHorizontally(tween(Motion.SHORT)) { -it / 4 * dir } + fadeOut(tween(Motion.SHORT)))
                            },
                            label = "authView",
                        ) { v ->
                            when (v) {
                                VIEW_VERIFY -> CodeStep(
                                    icon = Icons.Rounded.MarkEmailRead,
                                    title = "Check your email",
                                    detailPrefix = "We sent a 6-digit code to ",
                                    detailTarget = pendingEmail,
                                    detailSuffix = "",
                                    fine = "Check your spam folder too. The code works for 10 minutes.",
                                    resendAfter = registerResendAfter,
                                    countdownKey = countdownKey,
                                    busy = busy,
                                    error = error,
                                    errorKey = errorKey,
                                    notice = notice,
                                    backLabel = "Back",
                                    onBack = {
                                        clearMessages()
                                        view = VIEW_FORM
                                    },
                                    onVerify = { code -> launchAuth { auth.registerVerify(pendingEmail, code) } },
                                    onResend = {
                                        launchAuth {
                                            val again = auth.registerResend(pendingEmail)
                                            registerResendAfter = again.resendAfter ?: 30
                                            countdownKey++
                                            notice = "A new code is on its way."
                                        }
                                    },
                                )
                                VIEW_CODE -> CodeStep(
                                    icon = when (codeChannel) {
                                        "email" -> Icons.Rounded.MarkEmailRead
                                        "call" -> Icons.Rounded.Call
                                        else -> Icons.Rounded.Sms
                                    },
                                    title = when (codeChannel) {
                                        "email" -> "Check your email"
                                        "call" -> "Answer the call"
                                        else -> "Check your messages"
                                    },
                                    detailPrefix = if (codeChannel == "call") "We're calling " else "If ",
                                    detailTarget = sentTo,
                                    detailSuffix = if (codeChannel == "call") " to read out a 6-digit code." else " has an account, a 6-digit code is on its way.",
                                    fine = if (codeChannel == "email") "Check your spam folder too. The code works for 10 minutes."
                                    else "Phone sign-in works once your number is added in Profile.",
                                    resendAfter = codeResendAfter,
                                    countdownKey = countdownKey,
                                    busy = busy,
                                    error = error,
                                    errorKey = errorKey,
                                    notice = notice,
                                    backLabel = "Back",
                                    onBack = {
                                        clearMessages()
                                        view = VIEW_CHOOSE
                                    },
                                    onVerify = { code ->
                                        launchAuth {
                                            if (codeChannel == "email") auth.codeVerify(code, email = codeEmail)
                                            else auth.codeVerify(code, phone = phone)
                                        }
                                    },
                                    onResend = {
                                        launchAuth {
                                            val sent = if (codeChannel == "email") auth.codeStart("email", email = codeEmail)
                                            else auth.codeStart(codeChannel, phone = phone)
                                            sentTo = sent.sentTo
                                            codeResendAfter = sent.resendAfter
                                            countdownKey++
                                            notice = "A new code is on its way."
                                        }
                                    },
                                )
                                VIEW_CHOOSE -> CodeChooser(
                                    methods = m ?: AuthMethods(),
                                    via = via,
                                    onVia = {
                                        clearMessages()
                                        via = it
                                    },
                                    email = codeEmail,
                                    onEmail = { codeEmail = it },
                                    phone = phone,
                                    onPhone = { phone = it },
                                    busy = busy,
                                    error = error,
                                    errorKey = errorKey,
                                    fieldErrors = fieldErrors,
                                    onSend = ::sendCode,
                                    onBack = {
                                        clearMessages()
                                        view = VIEW_FORM
                                    },
                                )
                                else -> PasswordForm(
                                    register = register,
                                    onMode = { r ->
                                        if (r != register) {
                                            clearMessages()
                                            register = r
                                        }
                                    },
                                    name = name,
                                    onName = { name = it },
                                    email = email,
                                    onEmail = { email = it },
                                    password = password,
                                    onPassword = { password = it },
                                    showPassword = showPassword,
                                    onShowPassword = { showPassword = !showPassword },
                                    busy = busy,
                                    error = error,
                                    errorKey = errorKey,
                                    fieldErrors = fieldErrors,
                                    codesOffered = codesOffered,
                                    onSubmit = ::submitForm,
                                    onUseCode = {
                                        clearMessages()
                                        if (codeEmail.isBlank()) codeEmail = email
                                        via = if (m?.emailCode == true) "email" else "phone"
                                        view = VIEW_CHOOSE
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun order(view: String): Int = when (view) {
    VIEW_FORM -> 0
    VIEW_CHOOSE -> 1
    else -> 2
}

// ------------------------------------------------------------------ hero

@Composable
private fun AuthHero(modifier: Modifier) {
    Box(modifier.background(TuneColors.Cream)) {
        AuthBackdrop()
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = Spacing.gutter)
                .padding(bottom = Spacing.x10),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TuneLogo(size = 76.dp, live = true)
            Spacer(Modifier.height(Spacing.x2))
            Text("TuneMate", style = MaterialTheme.typography.displaySmall, color = TuneColors.Navy)
            Spacer(Modifier.height(Spacing.x1))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Music for your ", style = MaterialTheme.typography.headlineMedium, color = TuneColors.TextSecondary)
            }
            RotatingWord(MOMENTS)
        }
    }
}

// ------------------------------------------------------------------ shared bits

@Composable
private fun InfoNote(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(TuneShapes.sm).background(TuneColors.Ocean.copy(alpha = 0.12f)).padding(Spacing.x3),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Rounded.Info, null, tint = TuneColors.Ocean, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Spacing.x2))
        Text(text, style = MaterialTheme.typography.bodySmall, color = TuneColors.Navy)
    }
}

/** Error card that shakes every time [shakeKey] changes (a new error, even with the same text). */
@Composable
private fun AuthError(message: String?, shakeKey: Int, modifier: Modifier = Modifier) {
    val shake = remember { Animatable(0f) }
    LaunchedEffect(shakeKey) {
        if (message == null) return@LaunchedEffect
        for (x in listOf(12f, -10f, 7f, -4f, 0f)) shake.animateTo(x, tween(45))
    }
    AnimatedVisibility(message != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Text(
            message.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = TuneColors.Danger,
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = Spacing.x3)
                .graphicsLayer { translationX = shake.value * density }
                .clip(TuneShapes.sm)
                .background(TuneColors.Danger.copy(alpha = 0.08f))
                .padding(Spacing.x3),
        )
    }
}

/** Two-segment pill with a sliding navy thumb ("Sign in" / "Create account", "Email" / "Phone"). */
@Composable
private fun SegmentedPill(left: String, right: String, rightSelected: Boolean, onSelect: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(TuneShapes.pill)
            .background(TuneColors.SurfaceDim)
            .padding(4.dp),
    ) {
        val half = maxWidth / 2
        val x by animateDpAsState(if (rightSelected) half else 0.dp, Motion.navPill(), label = "segThumb")
        Box(Modifier.offset(x = x).width(half).fillMaxHeight().clip(TuneShapes.pill).background(TuneColors.Navy))
        Row(Modifier.fillMaxSize()) {
            listOf(left to false, right to true).forEach { (label, isRight) ->
                val selected = isRight == rightSelected
                val color by animateColorAsState(if (selected) TuneColors.OnNavy else TuneColors.Navy, tween(Motion.SHORT), label = "segText")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(TuneShapes.pill)
                        .clickable(role = Role.Tab) { onSelect(isRight) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = color)
                }
            }
        }
    }
}

@Composable
private fun BackLink(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(TuneShapes.pill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.x2, vertical = Spacing.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = TuneColors.Navy, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = TuneColors.Navy)
    }
}

// ------------------------------------------------------------------ password form

@Composable
private fun PasswordForm(
    register: Boolean,
    onMode: (Boolean) -> Unit,
    name: String,
    onName: (String) -> Unit,
    email: String,
    onEmail: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    showPassword: Boolean,
    onShowPassword: () -> Unit,
    busy: Boolean,
    error: String?,
    errorKey: Int,
    fieldErrors: Map<String, String>,
    codesOffered: Boolean,
    onSubmit: () -> Unit,
    onUseCode: () -> Unit,
) {
    val emailFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    Column(Modifier.fillMaxWidth()) {
        SegmentedPill("Sign in", "Create account", rightSelected = register, onSelect = onMode)
        Spacer(Modifier.height(Spacing.x5))
        AuthError(error, errorKey)
        AnimatedVisibility(register, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            TuneField(
                value = name,
                onValueChange = onName,
                label = "Your name",
                placeholder = "What should we call you?",
                leading = Icons.Rounded.Person,
                capitalization = KeyboardCapitalization.Words,
                error = fieldErrors["name"],
                maxLength = 80,
                autofill = ContentType.PersonFullName,
                onImeAction = { runCatching { emailFocus.requestFocus() } },
                modifier = Modifier.padding(bottom = Spacing.x4),
            )
        }
        TuneField(
            value = email,
            onValueChange = onEmail,
            label = "Email",
            placeholder = "you@example.com",
            leading = Icons.Rounded.Email,
            keyboardType = KeyboardType.Email,
            error = fieldErrors["email"],
            maxLength = 254,
            autofill = ContentType.EmailAddress,
            focusRequester = emailFocus,
            onImeAction = { runCatching { passwordFocus.requestFocus() } },
        )
        Spacer(Modifier.height(Spacing.x4))
        TuneField(
            value = password,
            onValueChange = onPassword,
            label = "Password",
            placeholder = if (register) "Choose a password" else "Your password",
            leading = Icons.Rounded.Lock,
            password = !showPassword,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            onImeAction = onSubmit,
            error = fieldErrors["password"],
            hint = if (register) "At least 8 characters." else null,
            maxLength = 128,
            autofill = if (register) ContentType.NewPassword else ContentType.Password,
            focusRequester = passwordFocus,
            trailing = {
                // 48 dp touch target around the 22 dp icon (review-security-ux #4).
                TuneIconButton(
                    if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    if (showPassword) "Hide password" else "Show password",
                    onClick = onShowPassword, tint = TuneColors.TextSecondary, iconSize = 22.dp,
                )
            },
        )
        AnimatedVisibility(register, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(
                "Timezone: ${com.tunemate.app.core.data.Format.canonicalZone(TimeZone.getDefault().id).replace('_', ' ')} (from this phone; change it later in Settings).",
                style = MaterialTheme.typography.bodySmall,
                color = TuneColors.TextSecondary,
                modifier = Modifier.padding(top = Spacing.x3, start = Spacing.x1),
            )
        }
        Spacer(Modifier.height(Spacing.x5))
        PrimaryButton(
            if (register) "Create account" else "Sign in",
            onClick = onSubmit,
            loading = busy,
            icon = Icons.AutoMirrored.Rounded.ArrowForward,
            modifier = Modifier.fillMaxWidth(),
        )
        AnimatedVisibility(!register && codesOffered, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.fillMaxWidth().padding(top = Spacing.x3), horizontalAlignment = Alignment.CenterHorizontally) {
                SecondaryButton("Sign in with a code instead", onClick = onUseCode, icon = Icons.Rounded.Key, modifier = Modifier.fillMaxWidth())
                TuneTextButton("Forgot your password? Use a code", onClick = onUseCode, color = TuneColors.TextSecondary, modifier = Modifier.padding(top = Spacing.x2))
            }
        }
        // Only when the server actually sends codes (locally it signs up at once; QA screens D14).
        AnimatedVisibility(register && codesOffered, enter = fadeIn(), exit = fadeOut()) {
            Text(
                "We'll email you a code to confirm it's you.",
                style = MaterialTheme.typography.bodySmall,
                color = TuneColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.x3),
            )
        }
    }
}

// ------------------------------------------------------------------ code chooser

@Composable
private fun CodeChooser(
    methods: AuthMethods,
    via: String,
    onVia: (String) -> Unit,
    email: String,
    onEmail: (String) -> Unit,
    phone: String,
    onPhone: (String) -> Unit,
    busy: Boolean,
    error: String?,
    errorKey: Int,
    fieldErrors: Map<String, String>,
    onSend: (String) -> Unit,
    onBack: () -> Unit,
) {
    val both = methods.emailCode && methods.phoneCode
    val usePhone = if (both) via == "phone" else !methods.emailCode
    Column(Modifier.fillMaxWidth()) {
        BackLink("Password instead", onBack)
        Spacer(Modifier.height(Spacing.x3))
        Text("Sign in with a code", style = MaterialTheme.typography.headlineSmall, color = TuneColors.Navy)
        Spacer(Modifier.height(Spacing.x1))
        Text("No password needed. We'll send you a 6-digit code.", style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
        Spacer(Modifier.height(Spacing.x5))
        if (both) {
            SegmentedPill("Email", "Phone", rightSelected = usePhone, onSelect = { onVia(if (it) "phone" else "email") })
            Spacer(Modifier.height(Spacing.x5))
        }
        AuthError(error, errorKey)
        AnimatedContent(targetState = usePhone, transitionSpec = { fadeIn(tween(Motion.SHORT)) togetherWith fadeOut(tween(Motion.SHORT)) }, label = "codeVia") { phoneMode ->
            if (!phoneMode) {
                Column {
                    TuneField(
                        value = email,
                        onValueChange = onEmail,
                        label = "Email",
                        placeholder = "you@example.com",
                        leading = Icons.Rounded.Email,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Send,
                        onImeAction = { onSend("email") },
                        error = fieldErrors["codeEmail"],
                        maxLength = 254,
                        autofill = ContentType.EmailAddress,
                    )
                    Spacer(Modifier.height(Spacing.x5))
                    PrimaryButton("Email me a code", onClick = { onSend("email") }, loading = busy, icon = Icons.AutoMirrored.Rounded.ArrowForward, modifier = Modifier.fillMaxWidth())
                }
            } else {
                Column {
                    TuneField(
                        value = phone,
                        onValueChange = { v -> onPhone(v.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' }) },
                        label = "Phone number",
                        placeholder = "+91 98765 43210",
                        leading = Icons.Rounded.PhoneIphone,
                        keyboardType = KeyboardType.Phone,
                        imeAction = ImeAction.Send,
                        onImeAction = { onSend("sms") },
                        error = fieldErrors["phone"],
                        hint = "Works once you've added this number in Profile.",
                        maxLength = 24,
                        autofill = ContentType.PhoneNumber,
                    )
                    Spacer(Modifier.height(Spacing.x5))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.x2)) {
                        PrimaryButton("Text me", onClick = { onSend("sms") }, loading = busy, icon = Icons.Rounded.Sms, modifier = Modifier.weight(1f))
                        SecondaryButton("Call me", onClick = { onSend("call") }, enabled = !busy, icon = Icons.Rounded.Call, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ code step

/**
 * The 6-digit code step (F-005): auto-submit once all six are in (never the same code twice in a
 * row), a wrong code clears the boxes, resend countdown from the server's resend_after.
 */
@Composable
private fun CodeStep(
    icon: ImageVector,
    title: String,
    detailPrefix: String,
    detailTarget: String,
    detailSuffix: String,
    fine: String,
    resendAfter: Int,
    countdownKey: Int,
    busy: Boolean,
    error: String?,
    errorKey: Int,
    notice: String?,
    backLabel: String,
    onBack: () -> Unit,
    onVerify: (String) -> Unit,
    onResend: () -> Unit,
) {
    var code by rememberSaveable(countdownKey) { mutableStateOf("") }
    var wait by rememberSaveable(countdownKey) { mutableIntStateOf(resendAfter.coerceAtLeast(0)) }
    var tried by remember { mutableStateOf("") }
    var seenErrorKey by remember { mutableIntStateOf(errorKey) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(350)
        runCatching { focus.requestFocus() }
    }
    LaunchedEffect(countdownKey) {
        while (wait > 0) {
            delay(1000)
            wait -= 1
        }
    }
    LaunchedEffect(errorKey) {
        if (errorKey != seenErrorKey) {
            seenErrorKey = errorKey
            code = ""
            runCatching { focus.requestFocus() }
        }
    }
    LaunchedEffect(code, busy) {
        if (code.length < 6) {
            tried = ""
            return@LaunchedEffect
        }
        if (!busy && tried != code) {
            tried = code
            onVerify(code)
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth()) { BackLink(backLabel, onBack) }
        Spacer(Modifier.height(Spacing.x3))
        Box(Modifier.size(64.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = TuneColors.Navy, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(Spacing.x4))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TuneColors.Navy, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.x2))
        Text(
            buildAnnotatedString {
                append(detailPrefix)
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = TuneColors.Navy)) { append(detailTarget) }
                append(detailSuffix)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = TuneColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.x5))
        AuthError(error, errorKey)
        AnimatedVisibility(error == null && notice != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(
                notice.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = TuneColors.Success,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.x3).clip(TuneShapes.sm).background(TuneColors.Success.copy(alpha = 0.1f)).padding(Spacing.x3),
            )
        }
        CodeBoxes(
            code = code,
            onCodeChange = { code = it },
            enabled = !busy,
            checking = busy,
            focusRequester = focus,
            onDone = { if (code.length == 6 && !busy) onVerify(code) },
        )
        Spacer(Modifier.height(Spacing.x5))
        AnimatedContent(targetState = wait > 0, label = "resend") { waiting ->
            if (waiting) {
                Text(
                    "Didn't get it? You can ask again in ${wait}s",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TuneColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.heightIn(min = 40.dp).padding(top = Spacing.x2),
                )
            } else {
                TuneTextButton("Send a new code", onClick = onResend, enabled = !busy)
            }
        }
        Spacer(Modifier.height(Spacing.x2))
        Text(fine, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary, textAlign = TextAlign.Center)
    }
}
