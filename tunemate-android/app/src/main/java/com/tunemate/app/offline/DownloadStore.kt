package com.tunemate.app.offline

import com.tunemate.app.core.config.AppConfig
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.TuneJson
import com.tunemate.app.core.net.awaitUse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

@Serializable
data class DownloadEntry(
    val track: TrackOut,
    val fileName: String,
    val bytes: Long,
    val savedAt: Long,
    /** The song's cover saved next to the audio (F-083), so artwork shows offline. */
    val coverFile: String? = null,
)

@Serializable
data class DownloadIndex(val entries: List<DownloadEntry> = emptyList())

/** Result of a download request. */
sealed interface DownloadResult {
    data class Saved(val entry: DownloadEntry) : DownloadResult
    /** The licence does not allow saving (track.downloadable false) or there is no audio URL. */
    data class NotAllowed(val reason: String) : DownloadResult
    data class Failed(val message: String) : DownloadResult
    data object NoAccount : DownloadResult
    /** Stopped with [DownloadStore.cancel]; the partial file is gone. */
    data object Cancelled : DownloadResult
}

/**
 * Songs saved on this phone, per account: files in `<root>/<userId>/<trackId>` plus
 * `<root>/<userId>/index.json`. Only `track.downloadable` songs are saved. Downloads stream to a
 * `.part` file and are renamed when complete. Other accounts' downloads stay on disk but hidden.
 * Plain JVM code (java.io + OkHttp), unit tested with MockWebServer.
 */
class DownloadStore(
    private val root: File,
    private val http: OkHttpClient,
    private val now: () -> Long = System::currentTimeMillis,
    /** Where index reads/writes and file deletes run (never the caller's, often main, thread). */
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()

    @Volatile
    private var owner: Long? = null

    private val _items = MutableStateFlow<List<DownloadEntry>>(emptyList())

    /** Downloads of the current account, newest first. */
    val items: StateFlow<List<DownloadEntry>> = _items.asStateFlow()

    private val _progress = MutableStateFlow<Map<Long, Float>>(emptyMap())

    /** trackId → 0..1 for downloads in progress. */
    val progress: StateFlow<Map<Long, Float>> = _progress.asStateFlow()

    /** Fetches in progress, by track id (for [cancel]). */
    private val active = java.util.concurrent.ConcurrentHashMap<Long, Job>()

    /** One download per track at a time; a second request joins the first (review-correctness #3). */
    private val inFlight = java.util.concurrent.ConcurrentHashMap<Long, CompletableDeferred<DownloadResult>>()

    @Volatile
    private var byId: Map<Long, DownloadEntry> = emptyMap()

    /** The account whose downloads are visible (null when signed out or not set yet). */
    val currentOwner: Long? get() = owner

    /** Switches to [userId]'s downloads (null = signed out: nothing visible). */
    suspend fun setOwner(userId: Long?) = mutex.withLock {
        val alive = withContext(io) {
            val index = if (userId == null) DownloadIndex() else readIndex(userId)
            // Drop entries whose file vanished.
            index.entries.filter { File(dir(userId ?: 0), it.fileName).exists() }
        }
        owner = userId
        publish(alive)
    }

    fun isDownloaded(trackId: Long): Boolean = byId.containsKey(trackId)

    /**
     * The local audio file for [trackId] from the index only: no disk access, safe on the main
     * thread (queue building, MediaSession callbacks). [setOwner] already drops entries whose file
     * vanished; [localFile] double-checks on disk for IO callers.
     */
    fun indexedFile(trackId: Long): File? {
        val userId = owner ?: return null
        val entry = byId[trackId] ?: return null
        return File(dir(userId), entry.fileName)
    }

    /** True while [trackId] is being downloaded. */
    fun isDownloading(trackId: Long): Boolean = inFlight.containsKey(trackId)

    /** The local audio file for [trackId], if saved for the current account. Checks the disk: call off the main thread. */
    fun localFile(trackId: Long): File? {
        val userId = owner ?: return null
        val entry = byId[trackId] ?: return null
        return File(dir(userId), entry.fileName).takeIf { it.exists() }
    }

    /**
     * The saved cover for [trackId] (current account), from the index only (no disk access, safe
     * on the main thread). Callers fall back to the URL if it cannot be read.
     */
    fun localCover(trackId: Long): File? {
        val userId = owner ?: return null
        val name = byId[trackId]?.coverFile ?: return null
        return File(dir(userId), name)
    }

    fun totalBytes(): Long = _items.value.sumOf { it.bytes }

    /**
     * Saves [track] for the current account. Honours [TrackOut.downloadable]. A second call for a
     * track already downloading waits for that download instead of writing the same `.part` file
     * from two streams.
     */
    suspend fun download(track: TrackOut): DownloadResult {
        byId[track.id]?.let { return DownloadResult.Saved(it) }
        val mine = CompletableDeferred<DownloadResult>()
        val running = inFlight.putIfAbsent(track.id, mine)
        if (running != null) return running.await()
        try {
            return downloadOnce(track).also { mine.complete(it) }
        } finally {
            mine.complete(DownloadResult.Cancelled) // no-op when already completed
            inFlight.remove(track.id, mine)
        }
    }

    private suspend fun downloadOnce(track: TrackOut): DownloadResult {
        val userId = owner ?: return DownloadResult.NoAccount
        val url = track.audioUrl
        if (!track.downloadable) return DownloadResult.NotAllowed(track.downloadReason ?: "This song can't be saved on your phone.")
        if (url.isNullOrBlank()) return DownloadResult.NotAllowed("This song has no audio to save.")
        byId[track.id]?.let { return DownloadResult.Saved(it) }
        _progress.update { it + (track.id to 0f) }
        return try {
            // The fetch runs as a child job so [cancel] stops only this song, never the caller
            // (a "Download all" loop keeps going with the next one).
            val job = coroutineScope {
                async {
                    fetch(url, File(dir(userId), track.id.toString())) { done, total ->
                        if (total > 0) {
                            val p = (done.toFloat() / total).coerceIn(0f, 1f)
                            // 2% steps keep the UI calm.
                            val stepped = (p * 50).toInt() / 50f
                            if (_progress.value[track.id] != stepped) _progress.update { it + (track.id to stepped) }
                        }
                    }
                }.also { active[track.id] = it }.let { d ->
                    try {
                        Result.success(d.await())
                    } catch (e: CancellationException) {
                        coroutineContext.ensureActive() // the caller itself was cancelled: rethrow
                        Result.failure(e)
                    }
                }
            }
            val bytes = job.getOrElse {
                withContext(io) { File(dir(userId), track.id.toString() + ".part").delete() }
                return DownloadResult.Cancelled
            }
            // The cover is best effort: a failure never blocks saving the song.
            val cover = track.coverUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                ?.let { fetchCover(it, File(dir(userId), track.id.toString() + COVER_SUFFIX)) }
            val entry = DownloadEntry(track.copy(liked = false, reason = null, factors = emptyList()), track.id.toString(), bytes, now(), cover)
            mutex.withLock {
                if (owner == userId) {
                    val list = listOf(entry) + _items.value.filterNot { it.track.id == track.id }
                    withContext(io) { writeIndex(userId, DownloadIndex(list)) }
                    publish(list)
                } else {
                    withContext(io) {
                        val list = listOf(entry) + readIndex(userId).entries.filterNot { it.track.id == track.id }
                        writeIndex(userId, DownloadIndex(list))
                    }
                }
            }
            DownloadResult.Saved(entry)
        } catch (e: CancellationException) {
            withContext(NonCancellable + io) { File(dir(userId), track.id.toString() + ".part").delete() }
            throw e
        } catch (e: IOException) {
            withContext(io) { File(dir(userId), track.id.toString() + ".part").delete() }
            DownloadResult.Failed(if (e.message?.contains("ENOSPC") == true) "Your phone is out of space." else "The download failed. Try again.")
        } finally {
            active.remove(track.id)
            _progress.update { it - track.id }
        }
    }

    /** Stops a download in progress (its `.part` file is deleted); nothing if none runs. */
    fun cancel(trackId: Long) {
        active.remove(trackId)?.cancel()
        _progress.update { it - trackId }
    }

    /** Removes one download of the current account. */
    suspend fun remove(trackId: Long) = mutex.withLock {
        val userId = owner ?: return@withLock
        val entry = _items.value.firstOrNull { it.track.id == trackId } ?: return@withLock
        val list = _items.value.filterNot { it.track.id == trackId }
        withContext(io) {
            File(dir(userId), entry.fileName).delete()
            entry.coverFile?.let { File(dir(userId), it).delete() }
            writeIndex(userId, DownloadIndex(list))
        }
        publish(list)
    }

    /** Removes every download of the current account. */
    suspend fun removeAll() = mutex.withLock {
        val userId = owner ?: return@withLock
        val files = _items.value.flatMap { e -> listOfNotNull(File(dir(userId), e.fileName), e.coverFile?.let { File(dir(userId), it) }) }
        withContext(io) {
            files.forEach { it.delete() }
            writeIndex(userId, DownloadIndex())
        }
        publish(emptyList())
    }

    // ------------------------------------------------------------------ internals

    private fun dir(userId: Long) = File(root, userId.toString())

    private fun publish(list: List<DownloadEntry>) {
        val sorted = list.sortedByDescending { it.savedAt }
        byId = sorted.associateBy { it.track.id }
        _items.value = sorted
    }

    private fun readIndex(userId: Long): DownloadIndex {
        val file = File(dir(userId), INDEX)
        if (!file.exists()) return DownloadIndex()
        return try {
            TuneJson.decodeFromString(DownloadIndex.serializer(), file.readText())
        } catch (_: Exception) {
            DownloadIndex()
        }
    }

    private fun writeIndex(userId: Long, index: DownloadIndex) {
        val d = dir(userId).apply { mkdirs() }
        val tmp = File(d, "$INDEX.tmp")
        tmp.writeText(TuneJson.encodeToString(DownloadIndex.serializer(), index))
        val target = File(d, INDEX)
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    private suspend fun fetch(url: String, dest: File, onProgress: (Long, Long) -> Unit): Long = withContext(io) {
        val request = Request.Builder().url(url).header("User-Agent", AppConfig.userAgent).build()
        // The read loop below does not suspend; it checks this (the download's) job between chunks.
        val job = coroutineContext
        http.newCall(request).awaitUse { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("empty body")
            val type = body.contentType()
            val okType = type == null || type.type == "audio" ||
                (type.type == "application" && type.subtype == "octet-stream")
            if (!okType) throw IOException("not audio: $type")
            val total = body.contentLength()
            dest.parentFile?.mkdirs()
            val part = File(dest.path + ".part")
            var written = 0L
            part.sink().buffer().use { sink ->
                val source = body.source()
                val buffer = okio.Buffer()
                while (true) {
                    job.ensureActive()
                    val read = source.read(buffer, 64 * 1024L)
                    if (read == -1L) break
                    sink.write(buffer, read)
                    written += read
                    onProgress(written, total)
                }
            }
            if (written == 0L) {
                part.delete()
                throw IOException("empty file")
            }
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) throw IOException("rename failed")
            written
        }
    }

    /** Saves an image next to the audio; returns its file name, or null on any failure. */
    private suspend fun fetchCover(url: String, dest: File): String? = withContext(io) {
        try {
            val request = Request.Builder().url(url).header("User-Agent", AppConfig.userAgent).build()
            http.newCall(request).awaitUse { r ->
                val body = r.body
                val type = body?.contentType()
                if (!r.isSuccessful || body == null || (type != null && type.type != "image") || body.contentLength() > MAX_COVER_BYTES) return@awaitUse null
                val bytes = body.bytes()
                if (bytes.isEmpty() || bytes.size > MAX_COVER_BYTES) return@awaitUse null
                val part = File(dest.path + ".part")
                part.writeBytes(bytes)
                if (dest.exists()) dest.delete()
                if (part.renameTo(dest)) dest.name else { part.delete(); null }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val INDEX = "index.json"
        const val COVER_SUFFIX = ".jpg"
        const val MAX_COVER_BYTES = 5L * 1024 * 1024
    }
}
