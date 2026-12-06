package com.tunemate.app.ui.screens.recordings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.RecordingOut
import com.tunemate.app.core.net.RecordingPatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecordedSongsState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val items: List<RecordingOut> = emptyList(),
    val usedBytes: Long = 0,
    val quotaBytes: Long = 0,
    val error: String? = null,
    val offline: Boolean = false,
    /** When the list (and its 12-hour signed audio links) was fetched. */
    val loadedAtMs: Long = 0,
)

data class RecordedSongsMessage(val text: String, val ok: Boolean)

/** Recorded Songs: the saved list, rename, preferred version and delete (web RecordedSongs.jsx). */
class RecordedSongsViewModel(private val container: AppContainer) : ViewModel() {

    private val api get() = container.api

    private val _state = MutableStateFlow(RecordedSongsState())
    val state: StateFlow<RecordedSongsState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<RecordedSongsMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<RecordedSongsMessage> = _messages.asSharedFlow()

    init {
        load()
    }

    /** Loads the list; [pull] shows the pull-to-refresh indicator instead of the skeleton. */
    fun load(pull: Boolean = false) {
        _state.update {
            it.copy(loading = it.items.isEmpty() && !pull, refreshing = pull, error = if (pull) it.error else null)
        }
        viewModelScope.launch {
            try {
                val body = api.recordings()
                _state.update {
                    it.copy(
                        loading = false, refreshing = false, error = null, offline = false,
                        items = body.items, usedBytes = body.usedBytes, quotaBytes = body.quotaBytes,
                        loadedAtMs = System.currentTimeMillis(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val api = e as? ApiException
                _state.update {
                    it.copy(
                        loading = false, refreshing = false,
                        error = api?.message ?: "Your recordings couldn't be loaded.",
                        offline = api?.isOffline == true,
                    )
                }
            }
        }
    }

    /**
     * The list to play from: refreshed first when the signed links may be close to expiring
     * (they last 12 hours; refresh after 30 minutes to be safe).
     */
    suspend fun freshItems(): List<RecordingOut> {
        val s = _state.value
        if (System.currentTimeMillis() - s.loadedAtMs < FRESH_MS) return s.items
        return try {
            val body = api.recordings()
            _state.update {
                it.copy(items = body.items, usedBytes = body.usedBytes, quotaBytes = body.quotaBytes, loadedAtMs = System.currentTimeMillis())
            }
            body.items
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            s.items
        }
    }

    private fun replace(rec: RecordingOut) = _state.update { s -> s.copy(items = s.items.map { if (it.id == rec.id) rec else it }) }

    fun rename(rec: RecordingOut, name: String) {
        val title = name.trim()
        if (title.isEmpty() || title == rec.title) return
        viewModelScope.launch {
            try {
                replace(api.patchRecording(rec.id, RecordingPatch(title = title.take(120))))
                _messages.tryEmit(RecordedSongsMessage("Renamed", ok = true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(RecordedSongsMessage((e as? ApiException)?.message ?: "Couldn't rename it.", ok = false))
            }
        }
    }

    fun switchVersion(rec: RecordingOut) {
        val next = if (rec.preferred == "cleaned") "original" else "cleaned"
        viewModelScope.launch {
            try {
                replace(api.patchRecording(rec.id, RecordingPatch(preferred = next)))
                _messages.tryEmit(RecordedSongsMessage("Now plays the $next version", ok = true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(RecordedSongsMessage((e as? ApiException)?.message ?: "Couldn't change the version.", ok = false))
            }
        }
    }

    fun delete(rec: RecordingOut) {
        viewModelScope.launch {
            try {
                api.deleteRecording(rec.id)
                val freed = rec.versions.values.sumOf { it.size }
                _state.update { s ->
                    s.copy(items = s.items.filter { it.id != rec.id }, usedBytes = (s.usedBytes - freed).coerceAtLeast(0))
                }
                _messages.tryEmit(RecordedSongsMessage("Deleted ${rec.title}", ok = true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(RecordedSongsMessage((e as? ApiException)?.message ?: "Couldn't delete it.", ok = false))
            }
        }
    }

    private companion object {
        const val FRESH_MS = 30 * 60 * 1000L
    }
}
