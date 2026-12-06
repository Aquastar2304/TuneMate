package com.tunemate.app.ui.screens.system

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tunemate.app.R
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.theme.TuneColors

/**
 * "Waking up the server" full screen (signed out, or nothing cached), shown only after a request
 * failed with a timeout / bare 502-504. Signed-in users get a banner instead (AppScaffold).
 * It swallows touches so nothing underneath is pressed while it is up.
 */
@Composable
fun WakingScreen(onPlayDownloads: (() -> Unit)? = null) {
    val pulse by rememberInfiniteTransition(label = "wake").animateFloat(
        0.85f, 1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "wakePulse",
    )
    Column(
        Modifier.fillMaxSize().background(Backdrop.page)
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painterResource(R.mipmap.ic_launcher_foreground), null,
            Modifier.size(140.dp).graphicsLayer { scaleX = pulse; scaleY = pulse; alpha = pulse },
        )
        Spacer(Modifier.height(16.dp))
        Text("Waking up the server", style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy)
        Text("This can take up to a minute", style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
        if (onPlayDownloads != null) {
            Spacer(Modifier.height(24.dp))
            SecondaryButton("Play your downloads", onPlayDownloads)
        }
    }
}

/** The server did not answer within 150 s. */
@Composable
fun ServerDownScreen(onRetry: () -> Unit, onPlayDownloads: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().background(Backdrop.page)
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.CloudOff, null, tint = TuneColors.Navy, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("The server is not answering", style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Try again", onRetry)
        if (onPlayDownloads != null) {
            Spacer(Modifier.height(12.dp))
            SecondaryButton("Play your downloads", onPlayDownloads)
        }
    }
}
