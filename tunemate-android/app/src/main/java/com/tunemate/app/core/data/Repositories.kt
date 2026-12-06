package com.tunemate.app.core.data

import com.tunemate.app.core.auth.SessionStore
import com.tunemate.app.core.net.AnalyzeResponse
import com.tunemate.app.core.net.Api
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.ConfirmResponse
import com.tunemate.app.core.net.HobbyIn
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.HobbyPatch
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.net.ReferenceOut
import com.tunemate.app.core.net.TrackFeedback
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.TuneJson
import com.tunemate.app.notifications.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Liked songs as a set of ids shared by every screen and the player, updated optimistically.
 * Screens seed it from the `liked` flag of the tracks they load.
 */
class LikesRepository(private val api: Api, private val scope: CoroutineScope) {
    private val _liked = MutableStateFlow<Set<Long>>(emptySet())
    val liked: StateFlow<Set<Long>> = _liked.asStateFlow()

    fun isLiked(trackId: Long): Boolean = trackId in _liked.value

    /** Records the server's liked flags from a list of tracks. */
    fun seed(tracks: List<TrackOut>) {
        if (tracks.isEmpty()) return
        val likedIds = tracks.filter { it.liked }.map { it.id }.toSet()
        val unliked = tracks.filterNot { it.liked }.map { it.id }.toSet()
        _liked.update { (it - unliked) + likedIds }
    }

    /** Loads the full liked list. */
    suspend fun refresh(): List<TrackOut> {
        val tracks = api.likes()
        _liked.value = tracks.map { it.id }.toSet()
        return tracks
    }

    /** Toggles like; reverts and rethrows on failure. Optional hobby feedback for hobby playlists. */
    suspend fun setLiked(trackId: Long, like: Boolean, hobbyId: Long? = null) {
        val before = _liked.value
        _liked.update { if (like) it + trackId else it - trackId }
        try {
            if (like) api.like(trackId) else api.unlike(trackId)
            if (hobbyId != null && like) {
                scope.launch { runCatching { api.trackFeedback(TrackFeedback(trackId, hobbyId, "like")) } }
            }
        } catch (e: ApiException) {
            _liked.value = before
            throw e
        }
    }

    suspend fun toggle(trackId: Long, hobbyId: Long? = null): Boolean {
        val like = !isLiked(trackId)
        setLiked(trackId, like, hobbyId)
        return like
    }

    fun clear() {
        _liked.value = emptySet()
    }
}

/**
 * Hobbies, hobby playlists, the analysis under review (saved to a file so it survives restarts)
 * and the reminder sync after every change.
 */
class HobbyRepository(
    private val api: Api,
    private val session: SessionStore,
    private val reminders: ReminderScheduler,
    private val reviewFile: File,
) {
    suspend fun hobbies(): List<HobbyOut> = api.hobbies()
    suspend fun playlists(): List<PlaylistOut> = api.hobbyPlaylists()

    private val _changes = kotlinx.coroutines.flow.MutableStateFlow(0L)

    /**
     * Bumps after every hobby change made in the app (confirm, edit, delete). For You reloads on
     * it: confirming new hobbies left it showing the old list until a pull (QA screens D3).
     */
    val changes: kotlinx.coroutines.flow.StateFlow<Long> = _changes

    /**
     * A hobby change also changes /playlists (another cache area than /hobbies, which the
     * mutation already cleared), so drop the read cache before anything re-reads them.
     */
    private fun changed() {
        api.client.clearCache()
        _changes.value = _changes.value + 1
    }

    suspend fun analyze(text: String): AnalyzeResponse = api.analyzeHobbies(text).also { saveReview(text, it) }

    suspend fun confirm(hobbies: List<HobbyIn>, rawText: String?): ConfirmResponse {
        val result = api.confirmHobbies(hobbies, rawText)
        changed()
        clearReview()
        syncReminders()
        return result
    }

    suspend fun patch(id: Long, patch: HobbyPatch): HobbyOut = api.patchHobby(id, patch).also { changed(); syncReminders() }

    suspend fun delete(id: Long) {
        api.deleteHobby(id)
        changed()
        syncReminders()
    }

    /** Fetches hobbies + playlists and re-arms every reminder (account timezone). */
    suspend fun syncReminders() {
        try {
            val hobbies = api.hobbies()
            val playlists = api.hobbyPlaylists()
            reminders.sync(hobbies, playlists, session.current?.user?.timezone)
        } catch (_: ApiException) {
            // Keep the cached schedule; next sync will retry.
        }
    }

    // ------------------------------------------------------------------ review persistence

    @kotlinx.serialization.Serializable
    data class SavedReview(val text: String, val analysis: AnalyzeResponse)

    fun savedReview(): SavedReview? = try {
        if (reviewFile.exists()) TuneJson.decodeFromString(SavedReview.serializer(), reviewFile.readText()) else null
    } catch (_: Exception) {
        null
    }

    fun hasSavedReview(): Boolean = reviewFile.exists()

    fun saveReview(text: String, analysis: AnalyzeResponse) {
        runCatching {
            reviewFile.parentFile?.mkdirs()
            reviewFile.writeText(TuneJson.encodeToString(SavedReview.serializer(), SavedReview(text, analysis)))
        }
    }

    fun clearReview() {
        reviewFile.delete()
    }
}

/** Unread badge count: refreshed on foreground, every 60 s while visible, and after visiting the list. */
class NotificationsRepository(private val api: Api, private val scope: CoroutineScope) {
    private val _unread = MutableStateFlow(0)
    val unread: StateFlow<Int> = _unread.asStateFlow()
    private var poller: Job? = null

    suspend fun refresh() {
        try {
            _unread.value = api.unreadCount().unread
        } catch (_: ApiException) {
        }
    }

    fun set(count: Int) {
        _unread.value = count.coerceAtLeast(0)
    }

    fun startPolling() {
        if (poller?.isActive == true) return
        poller = scope.launch(Dispatchers.IO) {
            while (isActive) {
                refresh()
                delay(60_000)
            }
        }
    }

    fun stopPolling() {
        poller?.cancel()
        poller = null
    }

    fun clear() {
        stopPolling()
        _unread.value = 0
    }
}

/** The static onboarding lists, fetched once per process. */
class ReferenceRepository(private val api: Api) {
    private val mutex = Mutex()
    private var cached: ReferenceOut? = null

    suspend fun get(): ReferenceOut = mutex.withLock {
        cached ?: api.reference().also { cached = it }
    }
}
