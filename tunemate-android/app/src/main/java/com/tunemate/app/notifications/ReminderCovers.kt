package com.tunemate.app.notifications

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.net.awaitUse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.math.max

/**
 * Cover pictures for hobby reminders (F-031), saved on the phone so a reminder that fires
 * offline still shows its playlist's artwork. One JPEG (at most [MAX_PX] px) per hobby in [dir],
 * with a small ".src" note of where it came from, so it is fetched again only when the playlist's
 * cover changes. The source is the playlist's http(s) cover, else the first song's cover.
 */
class ReminderCovers(
    private val dir: File,
    private val http: OkHttpClient,
    private val firstTrackCover: suspend (playlistId: Long) -> String?,
) {
    fun file(hobbyId: Long): File? = File(dir, "$hobbyId.jpg").takeIf { it.isFile && it.length() > 0 }

    /** Fetches missing or changed covers for every timed hobby; removes covers of gone hobbies. */
    suspend fun prepare(hobbies: List<HobbyOut>, playlists: List<PlaylistOut>) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val wanted = hobbies.filter { it.id != null && it.startTime != null && it.notificationsOn }.mapNotNull { it.id }.toSet()
        dir.listFiles()?.forEach { f ->
            val id = f.name.substringBefore('.').toLongOrNull()
            if (id == null || id !in wanted) f.delete()
        }
        for (hobbyId in wanted) {
            val playlist = playlists.firstOrNull { it.hobbyId == hobbyId } ?: continue
            val own = playlist.coverUrl?.takeIf { isHttp(it) }
            val key = own ?: "playlist:${playlist.id}"
            val src = File(dir, "$hobbyId.src")
            if (file(hobbyId) != null && runCatching { src.readText() }.getOrNull() == key) continue
            val url = own ?: runCatching { firstTrackCover(playlist.id) }.getOrNull()?.takeIf { isHttp(it) } ?: continue
            if (save(url, File(dir, "$hobbyId.jpg"))) src.writeText(key)
        }
    }

    /** Sign-out: no cover of this account stays on the phone. */
    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private suspend fun save(url: String, target: File): Boolean = try {
        val request = Request.Builder().url(url).build()
        val bytes = http.newCall(request).awaitUse { response ->
            val body = response.body
            if (!response.isSuccessful || body == null || body.contentLength() > MAX_BYTES) null
            else body.bytes().takeIf { it.size <= MAX_BYTES }
        }
        val bitmap = bytes?.let(::decodeScaled)
        if (bitmap == null) false else {
            val tmp = File(target.parentFile, target.name + ".part")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bitmap.recycle()
            tmp.renameTo(target) || run { target.delete(); tmp.renameTo(target) }
        }
    } catch (_: Exception) {
        // Best effort: the reminder simply shows without a picture.
        false
    }

    private fun decodeScaled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_PX) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val longest = max(decoded.width, decoded.height)
        if (longest <= MAX_PX) return decoded
        val scale = MAX_PX.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    companion object {
        const val MAX_PX = 512
        private const val MAX_BYTES = 8L * 1024 * 1024

        /** Reads a saved cover for the notification (null when missing or unreadable). */
        fun load(path: String?): Bitmap? {
            if (path.isNullOrBlank()) return null
            val f = File(path)
            if (!f.isFile) return null
            return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
        }

        private fun isHttp(url: String) = url.startsWith("https://") || url.startsWith("http://")
    }
}
