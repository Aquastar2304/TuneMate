package com.tunemate.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.tunemate.app.ui.player.rememberAnimationsEnabled
import com.tunemate.app.ui.screens.auth.TuneLogo
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Whether the launch intro may still show in this process. It shows once per process (a return
 * from the background or a rotation never repeats it) and never when the app was opened from a
 * link or a notification, so it cannot delay a shared playlist or "Play now".
 */
object LaunchIntroGate {
    @Volatile
    var done: Boolean = false
        private set

    fun skip() {
        done = true
    }
}

/**
 * The launch intro after the system splash (F-112): the live TuneMate mark on paper for about
 * 900 ms, then it scales up and fades out. Skipped when the system "Remove animations" setting
 * is on. It draws above everything but takes no input, so the app is usable underneath at once.
 * (The animated phrases live on Home: HomePhrase.kt.)
 */
@Composable
fun LaunchIntro() {
    val animations = rememberAnimationsEnabled()
    var visible by remember { mutableStateOf(!LaunchIntroGate.done && animations) }
    if (!visible) return
    val alpha = remember { Animatable(1f) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        LaunchIntroGate.skip()
        delay(650)
        launch { scale.animateTo(1.25f, tween(Motion.MEDIUM, easing = Motion.EmphasizedAccelerate)) }
        alpha.animateTo(0f, tween(Motion.MEDIUM))
        visible = false
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }.background(TuneColors.Paper),
        contentAlignment = Alignment.Center,
    ) {
        TuneLogo(
            size = Spacing.launchLogo,
            live = true,
            modifier = Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        )
    }
}
