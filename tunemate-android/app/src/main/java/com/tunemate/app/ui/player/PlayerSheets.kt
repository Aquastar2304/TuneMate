package com.tunemate.app.ui.player

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.prefs.ArtworkMode
import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.ui.theme.PlayerColors
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneShapes

/** "Playing from" name for a context key ("hobby:12", "genre:rock", "liked"...). */
internal fun contextLabel(item: NowPlaying?): String {
    if (item == null) return "TuneMate"
    if (item.isRecording) return "Recorded songs"
    val ctx = item.context ?: return "TuneMate"
    val kind = ctx.substringBefore(':')
    val value = ctx.substringAfter(':', "").replace('_', ' ').trim()
    fun titled(s: String) = s.split(' ').filter { it.isNotBlank() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    return when (kind) {
        "hobby" -> "Your hobby playlist"
        "mix" -> "Made for you"
        "playlist" -> "Your playlist"
        "shared" -> "Shared playlist"
        "liked" -> "Liked songs"
        "downloads" -> "Downloads"
        "recent" -> "Recently played"
        "genre" -> if (value.isNotEmpty()) titled(value) else "Genre"
        "mood" -> if (value.isNotEmpty()) titled(value) else "Mood"
        "artist" -> item.artist.ifBlank { "Artist" }
        "regional" -> "Regional"
        "search" -> "Search"
        "recording" -> "Recorded songs"
        else -> "TuneMate"
    }
}

/** Artwork mode picker (also in Settings). */
@Composable
internal fun ArtworkModeSheet(current: ArtworkMode, onPick: (ArtworkMode) -> Unit, dismiss: () -> Unit) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Text(
            "Artwork style",
            style = MaterialTheme.typography.titleLarge,
            color = PlayerColors.Text,
            modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        ModeRow(Icons.Rounded.Album, "Turntable", "A spinning record with a tonearm", current == ArtworkMode.Turntable) {
            onPick(ArtworkMode.Turntable); dismiss()
        }
        ModeRow(Icons.Rounded.Adjust, "Disc", "A round cover with a soft glow", current == ArtworkMode.Disc) {
            onPick(ArtworkMode.Disc); dismiss()
        }
        ModeRow(Icons.Rounded.CropSquare, "Cover", "The plain square cover", current == ArtworkMode.Square) {
            onPick(ArtworkMode.Square); dismiss()
        }
    }
}

@Composable
private fun ModeRow(icon: ImageVector, title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onClick)
            .background(if (selected) PlayerColors.Raised else PlayerColors.Surface)
            .padding(horizontal = Spacing.gutter, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(TuneShapes.circle).background(PlayerColors.Glass),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (selected) PlayerColors.Accent else PlayerColors.Text, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = PlayerColors.Text)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = PlayerColors.TextSecondary)
        }
        if (selected) Icon(Icons.Rounded.Check, "Selected", tint = PlayerColors.Accent)
    }
}

/** Credit and licence of the playing song, with links to the source and the licence text. */
@Composable
internal fun CreditSheet(item: NowPlaying, dismiss: () -> Unit) {
    val context = LocalContext.current
    fun open(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        dismiss()
    }
    Column(Modifier.padding(horizontal = Spacing.gutter).padding(bottom = 16.dp)) {
        Text("Credits", style = MaterialTheme.typography.titleLarge, color = PlayerColors.Text)
        Spacer(Modifier.height(4.dp))
        Text(
            "${item.title} · ${item.artist}",
            style = MaterialTheme.typography.labelMedium,
            color = PlayerColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(16.dp))
        Fact("Artist", item.artist)
        item.genre?.takeIf { it.isNotBlank() }?.let { Fact("Genre", it) }
        if (item.durationMs > 0) Fact("Length", com.tunemate.app.core.data.Format.duration(item.durationMs))
        item.credit?.takeIf { it.isNotBlank() }?.let { Fact("Credit", it) }
        item.license?.takeIf { it.isNotBlank() }?.let { Fact("Licence", it) }
        Fact("Playing from", contextLabel(item))
        val source = item.attributionUrl?.takeIf { it.startsWith("http") }
        val licence = item.licenseUrl?.takeIf { it.startsWith("http") }
        if (source != null || licence != null) Spacer(Modifier.height(8.dp))
        if (source != null) LinkRow("View the source") { open(source) }
        if (licence != null) LinkRow("Read the licence") { open(licence) }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = PlayerColors.TextDim, modifier = Modifier.width(104.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = PlayerColors.Text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LinkRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(TuneShapes.md)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Link, null, tint = PlayerColors.Accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = PlayerColors.Accent)
    }
}
