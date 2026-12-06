package com.tunemate.app.playback

import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import com.tunemate.app.core.net.TuneJson
import com.tunemate.app.ui.components.renderGeneratedArt
import java.io.File
import java.util.concurrent.Executors

/**
 * Artwork for the media notification, the lock screen and other system media surfaces, so every
 * song shows a picture there, as it does in the app:
 * 1. a downloaded song's saved cover (works offline);
 * 2. otherwise the song's cover link, through [inner];
 * 3. when there is no cover, or it cannot be fetched, the same generated art the app draws.
 */
@OptIn(UnstableApi::class)
internal class NotificationArtwork(
    private val inner: BitmapLoader,
    private val localCover: (Long) -> File?,
) : BitmapLoader {
    private val executor: ListeningExecutorService = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
    @Volatile private var lastGenerated: Pair<Long, Bitmap>? = null

    override fun supportsMimeType(mimeType: String): Boolean = inner.supportsMimeType(mimeType)
    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = inner.decodeBitmap(data)
    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = inner.loadBitmap(uri)

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
        val extras = metadata.extras
        val item = extras?.getString(TrackMediaItem.EXTRA_ITEM)?.let {
            runCatching { TuneJson.decodeFromString(NowPlaying.serializer(), it) }.getOrNull()
        }
        val trackId = item?.trackId ?: extras?.getLong(TrackMediaItem.EXTRA_TRACK_ID, 0L) ?: 0L
        val isRecording = item?.isRecording == true
        val seed = if (isRecording) item?.recordingId ?: trackId else trackId
        val style = item?.styles?.firstOrNull()

        val saved = if (!isRecording && trackId > 0) localCover(trackId) else null
        val data = metadata.artworkData
        val uri = metadata.artworkUri
        val primary: ListenableFuture<Bitmap>? = when {
            saved != null -> inner.loadBitmap(Uri.fromFile(saved))
            data != null -> inner.decodeBitmap(data)
            uri != null -> inner.loadBitmap(uri)
            else -> null
        }
        if (seed == 0L) return primary
        return if (primary == null) {
            executor.submit<Bitmap> { generated(seed, style) }
        } else {
            Futures.catching(primary, Throwable::class.java, { generated(seed, style) }, executor)
        }
    }

    private fun generated(seed: Long, style: String?): Bitmap {
        lastGenerated?.let { (id, bmp) -> if (id == seed && !bmp.isRecycled) return bmp }
        return renderGeneratedArt(seed, style, 512).also { lastGenerated = seed to it }
    }

    fun release() {
        executor.shutdown()
    }
}
