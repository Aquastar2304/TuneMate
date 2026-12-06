package com.tunemate.app.ui.screens.playlist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.config.AppConfig
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.OutlineButton
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.screens.library.copyText
import com.tunemate.app.ui.screens.library.shareText
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Share a playlist (F-064): make a public link (sharing twice gives the same link), copy it,
 * send it with the system share sheet, or stop sharing (the link stops working).
 */
@Composable
internal fun PlaylistShareSheet(
    playlistId: Long,
    playlistName: String,
    initialToken: String?,
    onTokenChange: (String?) -> Unit,
    dismiss: () -> Unit,
) {
    val api = LocalAppContainer.current.api
    val toast = LocalToast.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(initialToken) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    fun create() {
        busy = true
        problem = null
        scope.launch {
            try {
                val t = api.sharePlaylist(playlistId).token
                token = t
                onTokenChange(t)
            } catch (e: ApiException) {
                problem = e.message
            } finally {
                busy = false
            }
        }
    }

    fun stop() {
        busy = true
        problem = null
        scope.launch {
            try {
                api.revokeShare(playlistId)
                token = null
                onTokenChange(null)
                toast.show("Sharing stopped. The old link no longer works.", ToastKind.Ok)
            } catch (e: ApiException) {
                problem = e.message
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter).padding(bottom = 16.dp)) {
        Text("Share “$playlistName”", style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(
            "Anyone with the link can listen. They can't change it.",
            style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
        )
        Spacer(Modifier.height(16.dp))
        AnimatedContent(token, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "share") { t ->
            if (t == null) {
                Column {
                    Text(
                        "This playlist is private. Make a link to share it.",
                        style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                    )
                    Spacer(Modifier.height(16.dp))
                    PrimaryButton("Make a link", { create() }, Modifier.fillMaxWidth(), loading = busy, icon = Icons.Rounded.Link)
                }
            } else {
                val link = AppConfig.shareLink(t)
                Column {
                    Row(
                        Modifier.fillMaxWidth().clip(TuneShapes.md).background(TuneColors.Paper).padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Link, null, tint = TuneColors.Ocean, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(link, style = MaterialTheme.typography.bodyMedium, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton(
                            if (copied) "Copied" else "Copy",
                            {
                                if (copyText(context, "Playlist link", link)) copied = true
                                else toast.show("Couldn't copy the link", ToastKind.Warn)
                            },
                            Modifier.weight(1f),
                            icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        )
                        PrimaryButton(
                            "Share",
                            { shareText(context, "Listen to “$playlistName” on TuneMate: $link", playlistName) },
                            Modifier.weight(1f),
                            icon = Icons.Rounded.Share,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.LinkOff, null, tint = TuneColors.Danger, modifier = Modifier.size(18.dp))
                        TuneTextButton("Stop sharing", { stop() }, color = TuneColors.Danger, enabled = !busy)
                    }
                }
            }
        }
        if (problem != null) {
            Spacer(Modifier.height(8.dp))
            Text(problem!!, style = MaterialTheme.typography.labelMedium, color = TuneColors.Danger)
        }
        Spacer(Modifier.height(8.dp))
        OutlineButton("Done", dismiss, Modifier.fillMaxWidth())
    }
}
