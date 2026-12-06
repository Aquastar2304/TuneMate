package com.tunemate.app.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.tunemate.app.core.net.RecordingOut
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.TuneJson
import java.io.File

/**
 * TrackOut / RecordingOut ↔ Media3 MediaItem. mediaId = track id string ("rec:<id>" for
 * recordings); MediaMetadata carries title/artist/artwork; extras carry the TuneMate fields
 * (kind, durationMs, downloadable, recording id, source context) plus the whole [NowPlaying] JSON,
 * so the service, the UI controller and the system UI all agree. The URI also travels in
 * RequestMetadata.mediaUri because Media3 strips localConfiguration between controller and session.
 */
object TrackMediaItem {
    const val EXTRA_ITEM = "tm.item"
    const val EXTRA_KIND = "tm.kind"
    const val EXTRA_TRACK_ID = "tm.trackId"
    const val EXTRA_DURATION = "tm.durationMs"
    const val EXTRA_DOWNLOADABLE = "tm.downloadable"
    const val EXTRA_RECORDING_ID = "tm.recordingId"
    const val EXTRA_CONTEXT = "tm.context"

    fun nowPlaying(track: TrackOut, context: String?, hobbyId: Long? = null) = NowPlaying(
        mediaId = track.id.toString(),
        trackId = track.id,
        kind = NowPlaying.KIND_TRACK,
        title = track.title,
        artist = track.artist,
        coverUrl = track.coverUrl,
        audioUrl = track.audioUrl,
        durationMs = track.durationMs ?: 0,
        downloadable = track.downloadable,
        downloadReason = track.downloadReason,
        credit = track.credit,
        license = track.license,
        licenseUrl = track.licenseUrl,
        attributionUrl = track.attributionUrl,
        genre = track.genre,
        styles = track.styles,
        context = context,
        // Not derived from the context: "hobby:<id>" carries the playlist id, not the hobby id.
        hobbyId = hobbyId,
    )

    fun nowPlaying(recording: RecordingOut, absoluteUrl: String) = NowPlaying(
        mediaId = "rec:${recording.id}",
        trackId = recording.id,
        kind = NowPlaying.KIND_RECORDING,
        title = recording.title,
        artist = "Recorded song",
        audioUrl = absoluteUrl,
        durationMs = recording.durationMs,
        recordingId = recording.id,
        context = "recording",
    )

    /** Builds the MediaItem; [localFile] (a download) wins over the stream URL. */
    fun toMediaItem(item: NowPlaying, localFile: File? = null): MediaItem {
        val uri: Uri? = when {
            localFile != null -> Uri.fromFile(localFile)
            !item.audioUrl.isNullOrBlank() -> Uri.parse(item.audioUrl)
            else -> null
        }
        val extras = Bundle().apply {
            putString(EXTRA_ITEM, TuneJson.encodeToString(NowPlaying.serializer(), item))
            putString(EXTRA_KIND, item.kind)
            putLong(EXTRA_TRACK_ID, item.trackId)
            putLong(EXTRA_DURATION, item.durationMs)
            putBoolean(EXTRA_DOWNLOADABLE, item.downloadable)
            item.recordingId?.let { putLong(EXTRA_RECORDING_ID, it) }
            item.context?.let { putString(EXTRA_CONTEXT, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.artist)
            .setArtworkUri(item.coverUrl?.takeIf { it.startsWith("http") }?.let(Uri::parse))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        val builder = MediaItem.Builder()
            .setMediaId(item.mediaId)
            .setMediaMetadata(metadata)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).setExtras(extras).build())
        if (uri != null) builder.setUri(uri)
        return builder.build()
    }

    fun toMediaItem(track: TrackOut, context: String?, localFile: File? = null, hobbyId: Long? = null): MediaItem =
        toMediaItem(nowPlaying(track, context, hobbyId), localFile)

    /** Reads the TuneMate fields back from any MediaItem (falls back to plain metadata). */
    fun fromMediaItem(item: MediaItem): NowPlaying {
        val extras = item.mediaMetadata.extras ?: item.requestMetadata.extras
        extras?.getString(EXTRA_ITEM)?.let { json ->
            runCatching { TuneJson.decodeFromString(NowPlaying.serializer(), json) }.getOrNull()?.let { return it }
        }
        val id = item.mediaId
        return NowPlaying(
            mediaId = id,
            trackId = extras?.getLong(EXTRA_TRACK_ID) ?: id.removePrefix("rec:").toLongOrNull() ?: 0L,
            kind = extras?.getString(EXTRA_KIND) ?: if (id.startsWith("rec:")) NowPlaying.KIND_RECORDING else NowPlaying.KIND_TRACK,
            title = item.mediaMetadata.title?.toString().orEmpty(),
            artist = item.mediaMetadata.artist?.toString().orEmpty(),
            coverUrl = item.mediaMetadata.artworkUri?.toString(),
            audioUrl = item.requestMetadata.mediaUri?.toString() ?: item.localConfiguration?.uri?.toString(),
            durationMs = extras?.getLong(EXTRA_DURATION) ?: 0L,
            downloadable = extras?.getBoolean(EXTRA_DOWNLOADABLE) ?: false,
            context = extras?.getString(EXTRA_CONTEXT),
        )
    }
}
