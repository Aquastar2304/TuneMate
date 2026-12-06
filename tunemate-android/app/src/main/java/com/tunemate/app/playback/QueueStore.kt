package com.tunemate.app.playback

import com.tunemate.app.core.net.TuneJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

/** The player queue saved on disk so a cold start restores it paused (ARCHITECTURE.md §6.6). */
@Serializable
data class SavedQueue(
    val items: List<NowPlaying> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
) {
    /**
     * The queue without recordings: their audio links are signed for 12 hours (backend
     * recordings.py LINK_HOURS), so restoring them the next day only produced a run of 403s.
     * The index follows the current item; if that item was a recording, the next song takes its
     * place (position reset to 0).
     */
    fun withoutRecordings(): SavedQueue {
        if (items.none { it.isRecording }) return this
        val kept = items.filterNot { it.isRecording }
        if (kept.isEmpty()) return copy(items = emptyList(), index = 0, positionMs = 0)
        val current = items.getOrNull(index)
        val before = items.take(index.coerceIn(0, items.size)).count { !it.isRecording }
        return if (current != null && !current.isRecording) {
            copy(items = kept, index = before)
        } else {
            copy(items = kept, index = before.coerceAtMost(kept.lastIndex), positionMs = 0)
        }
    }
}

/**
 * Per-account queue file. All disk work (including the JSON encode of the whole queue) runs on
 * [io], a single-thread view of Dispatchers.IO, so writes never block the main thread and are
 * applied in the order they were issued (an older snapshot never overwrites a newer one).
 */
class QueueStore(
    private val dir: File,
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {

    private fun file(owner: Long) = File(dir, "queue-$owner.json")

    suspend fun save(owner: Long, queue: SavedQueue): Unit = withContext(io) {
        try {
            dir.mkdirs()
            if (queue.items.isEmpty()) {
                file(owner).delete()
                return@withContext
            }
            val tmp = File(dir, "queue-$owner.json.tmp")
            tmp.writeText(TuneJson.encodeToString(SavedQueue.serializer(), queue))
            val target = file(owner)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        } catch (_: Exception) {
        }
    }

    suspend fun load(owner: Long): SavedQueue? = withContext(io) {
        val f = file(owner)
        if (!f.exists()) return@withContext null
        try {
            // Files written before recordings were left out may still hold them.
            TuneJson.decodeFromString(SavedQueue.serializer(), f.readText()).withoutRecordings().takeIf { it.items.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun delete(owner: Long) {
        withContext(io) { file(owner).delete() }
    }
}
