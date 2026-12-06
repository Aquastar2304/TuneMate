package com.tunemate.app.playback

import com.tunemate.app.core.config.AppConfig
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.ListeningEventIn
import com.tunemate.app.core.net.ListeningEventsOut
import com.tunemate.app.core.net.TuneJson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * Pending listening events on disk, per account (`<dir>/queue-<owner>.json`, at most
 * [AppConfig.LISTEN_QUEUE_CAP]). Uploads in batches of [AppConfig.LISTEN_BATCH], one upload in
 * flight; a failed batch is retried unchanged next time. A reply with reason
 * "personalisation_off" pauses sending and drops this owner's queue.
 */
class ListenQueue(
    private val dir: File,
    private val upload: suspend (List<ListeningEventIn>) -> ListeningEventsOut,
) {
    private val mutex = Mutex()
    private val uploading = Mutex()

    @Volatile
    var paused: Boolean = false
        private set

    private val serializer = ListSerializer(ListeningEventIn.serializer())

    suspend fun add(owner: Long, event: ListeningEventIn) = mutex.withLock {
        if (paused) return@withLock
        val list = (read(owner) + event).takeLast(AppConfig.LISTEN_QUEUE_CAP)
        write(owner, list)
    }

    suspend fun pending(owner: Long): List<ListeningEventIn> = mutex.withLock { read(owner) }

    /** Sends everything pending for [owner]. Returns the number of events stored by the server. */
    suspend fun flush(owner: Long): Int {
        if (paused || !uploading.tryLock()) return 0
        try {
            var stored = 0
            while (true) {
                val batch = mutex.withLock { read(owner).take(AppConfig.LISTEN_BATCH) }
                if (batch.isEmpty()) break
                val reply = try {
                    upload(batch)
                } catch (e: ApiException) {
                    // 422 means the batch itself is bad: drop it rather than retrying forever.
                    if (e.status == 422) {
                        mutex.withLock { write(owner, read(owner).drop(batch.size)) }
                        continue
                    }
                    break
                }
                if (reply.reason == "personalisation_off") {
                    paused = true
                    mutex.withLock { file(owner).delete() }
                    break
                }
                stored += reply.stored
                mutex.withLock {
                    val sentIds = batch.map { it.clientId }.toSet()
                    write(owner, read(owner).filterNot { it.clientId in sentIds })
                }
            }
            return stored
        } finally {
            uploading.unlock()
        }
    }

    /** Personalisation turned back on, or a new account signed in. */
    fun resume() {
        paused = false
    }

    private fun file(owner: Long) = File(dir, "queue-$owner.json")

    private fun read(owner: Long): List<ListeningEventIn> {
        val f = file(owner)
        if (!f.exists()) return emptyList()
        return try {
            TuneJson.decodeFromString(serializer, f.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun write(owner: Long, list: List<ListeningEventIn>) {
        dir.mkdirs()
        val f = file(owner)
        if (list.isEmpty()) {
            f.delete()
            return
        }
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(TuneJson.encodeToString(serializer, list))
        if (f.exists()) f.delete()
        tmp.renameTo(f)
    }
}
