package com.tunemate.app.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tunemate.app.playback.SleepRequest
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.theme.PlayerColors

/** Sleep timer choices: 5, 15, 30, 45, 60 minutes, end of track, off (runs in the service). */
@Composable
fun SleepTimerSheet(dismiss: () -> Unit) {
    val player = LocalPlayer.current
    val state by player.state.collectAsState()
    Column(Modifier.padding(bottom = 12.dp)) {
        Text("Sleep timer", style = MaterialTheme.typography.titleLarge, color = PlayerColors.Text, modifier = Modifier.padding(horizontal = 20.dp))
        val sleep = state.sleep
        if (sleep != null) {
            val left = if (sleep.endOfTrack) "Stops at the end of this song" else "About ${sleep.minutesLeft(System.currentTimeMillis())} min left"
            Text(left, style = MaterialTheme.typography.labelMedium, color = PlayerColors.TextSecondary, modifier = Modifier.padding(horizontal = 20.dp))
        }
        Spacer(Modifier.height(8.dp))
        listOf(5, 15, 30, 45, 60).forEach { m ->
            SheetRow("$m minutes", { player.setSleepTimer(SleepRequest.Minutes(m)); dismiss() }, dark = true)
        }
        SheetRow("End of track", { player.setSleepTimer(SleepRequest.EndOfTrack); dismiss() }, dark = true)
        if (sleep != null) SheetRow("Turn off", { player.setSleepTimer(SleepRequest.Off); dismiss() }, dark = true, destructive = true)
    }
}
