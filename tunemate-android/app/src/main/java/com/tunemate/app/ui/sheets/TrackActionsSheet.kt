package com.tunemate.app.ui.sheets

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.offline.DownloadResult
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

/** Row "more" sheet: play next, add to queue, add to playlist, go to artist, download, share. */
@Composable
fun TrackActionsSheet(track: TrackOut, context: String?, dismiss: () -> Unit) {
    val player = LocalPlayer.current
    val navigator = LocalNavigator.current
    val container = LocalAppContainer.current
    val toast = LocalToast.current
    val androidContext = LocalContext.current
    val downloads by container.downloads.items.collectAsState()
    val downloaded = downloads.any { it.track.id == track.id }
    val progress by container.downloads.progress.collectAsState()
    val downloading = progress[track.id] != null
    Column(Modifier.padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.coverUrl, track.id, Modifier.size(48.dp), style = track.styles.firstOrNull(), shape = TuneShapes.sm)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1)
            }
        }
        val icon: @Composable (androidx.compose.ui.graphics.vector.ImageVector) -> Unit = { Icon(it, null, tint = TuneColors.Navy) }
        SheetRow("Play next", { player.playNext(track, context); toast.show("Playing next", ToastKind.Ok); dismiss() }, leading = { icon(Icons.AutoMirrored.Rounded.PlaylistPlay) })
        SheetRow("Add to queue", { player.addToQueue(track, context); toast.show("Added to queue", ToastKind.Ok); dismiss() }, leading = { icon(Icons.AutoMirrored.Rounded.QueueMusic) })
        SheetRow("Add to playlist", { dismiss(); navigator.openOverlay(Overlay.AddToPlaylist(listOf(track.id))) }, leading = { icon(Icons.AutoMirrored.Rounded.PlaylistAdd) })
        SheetRow("Go to artist", {
            dismiss()
            navigator.closeOverlay(Overlay.FullPlayer)
            navigator.navigate(Route.Artist(track.artist))
        }, leading = { icon(Icons.Rounded.Person) })
        if (track.canDownload && !downloaded && !downloading) {
            SheetRow("Download", {
                dismiss()
                // App scope: the sheet leaves the composition right away, the download must not.
                container.appScope.launch {
                    when (val r = container.downloads.download(track)) {
                        is DownloadResult.Saved -> toast.show("Saved on this phone", ToastKind.Ok)
                        is DownloadResult.NotAllowed -> toast.show(r.reason, ToastKind.Warn)
                        is DownloadResult.Failed -> toast.show(r.message, ToastKind.Warn)
                        DownloadResult.NoAccount -> Unit
                        DownloadResult.Cancelled -> Unit
                    }
                }
            }, leading = { icon(Icons.Rounded.Download) })
        } else if (downloaded) {
            SheetRow("Remove download", { dismiss(); container.appScope.launch { container.downloads.remove(track.id) } }, leading = { icon(Icons.Rounded.DownloadDone) })
        }
        SheetRow("Share", {
            dismiss()
            val text = "${track.title} · ${track.artist}"
            runCatching {
                androidContext.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }, leading = { icon(Icons.Rounded.Share) })
        track.credit?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
    }
}
