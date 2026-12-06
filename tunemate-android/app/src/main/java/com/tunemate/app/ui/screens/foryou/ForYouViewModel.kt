package com.tunemate.app.ui.screens.foryou

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.DailyOut
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.net.RecommendationsOut
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

data class ForYouUiState(
    val hobbies: List<HobbyOut>? = null,
    val playlists: List<PlaylistOut> = emptyList(),
    val reco: RecommendationsOut? = null,
    val daily: DailyOut? = null,
    val hasSavedReview: Boolean = false,
    val refreshing: Boolean = false,
    /** Hobbies could not be loaded and nothing is cached. */
    val error: ApiException? = null,
    /** "Regenerate all" progress: done / total, null when idle. */
    val regenerating: Pair<Int, Int>? = null,
)

private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: ApiException) {
    Result.failure(e)
}

class ForYouViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(ForYouUiState(hasSavedReview = container.hobbies.hasSavedReview()))
    val state: StateFlow<ForYouUiState> = _state.asStateFlow()
    private var job: Job? = null
    private var lastLoad = 0L

    init {
        load(false)
        // Hobbies changed in the app (confirmed, edited, deleted): show the new list at once.
        viewModelScope.launch {
            container.hobbies.changes.drop(1).collect { load(userAction = false, force = true) }
        }
    }

    fun refreshIfStale() {
        _state.update { it.copy(hasSavedReview = container.hobbies.hasSavedReview()) }
        if (System.currentTimeMillis() - lastLoad > 60_000L && job?.isActive != true) load(false)
    }

    fun refresh() = load(true)

    private fun load(userAction: Boolean, force: Boolean = false) {
        if (job?.isActive == true) {
            if (!userAction && !force) return
            job?.cancel()
        }
        // A pull to refresh should show the server's newest answer, not the 60 s read cache.
        if (userAction) container.api.client.clearCache()
        _state.update { it.copy(refreshing = userAction && it.hobbies != null, error = null) }
        job = viewModelScope.launch {
            coroutineScope {
                val hobbies = async { attempt { container.hobbies.hobbies() } }
                val playlists = async { attempt { container.hobbies.playlists() } }
                val reco = async { attempt { container.api.recommendations() } }
                val daily = async { attempt { container.api.daily() } }
                val h = hobbies.await()
                val p = playlists.await()
                val r = reco.await()
                val d = daily.await()
                container.likes.seed(
                    r.getOrNull()?.collections.orEmpty().flatMap { it.tracks } +
                        d.getOrNull()?.playlists.orEmpty().flatMap { it.tracks }
                )
                _state.update { old ->
                    old.copy(
                        hobbies = h.getOrNull() ?: old.hobbies,
                        playlists = p.getOrNull() ?: old.playlists,
                        reco = r.getOrNull() ?: old.reco,
                        daily = d.getOrNull() ?: old.daily,
                        hasSavedReview = container.hobbies.hasSavedReview(),
                        refreshing = false,
                        error = if (h.isFailure && old.hobbies == null) h.exceptionOrNull() as? ApiException else null,
                    )
                }
                if (h.isSuccess) lastLoad = System.currentTimeMillis()
            }
        }
    }

    /** Rebuilds every hobby playlist one by one; returns (refreshed, total, first error). */
    suspend fun regenerateAll(): Triple<Int, Int, ApiException?> {
        val targets = _state.value.playlists
        if (targets.isEmpty()) return Triple(0, 0, null)
        var ok = 0
        var firstError: ApiException? = null
        _state.update { it.copy(regenerating = 0 to targets.size) }
        try {
            targets.forEachIndexed { i, p ->
                try {
                    container.api.refreshHobbyPlaylist(p.id)
                    ok++
                } catch (e: ApiException) {
                    if (firstError == null) firstError = e
                }
                _state.update { it.copy(regenerating = (i + 1) to targets.size) }
            }
        } finally {
            _state.update { it.copy(regenerating = null) }
        }
        attempt { container.hobbies.playlists() }.getOrNull()?.let { fresh -> _state.update { it.copy(playlists = fresh) } }
        return Triple(ok, targets.size, firstError)
    }

    suspend fun deleteHobby(id: Long) {
        container.hobbies.delete(id)
        _state.update { s ->
            s.copy(hobbies = s.hobbies?.filterNot { it.id == id }, playlists = s.playlists.filterNot { it.hobbyId == id })
        }
        val h = attempt { container.hobbies.hobbies() }.getOrNull()
        val p = attempt { container.hobbies.playlists() }.getOrNull()
        _state.update { s -> s.copy(hobbies = h ?: s.hobbies, playlists = p ?: s.playlists) }
    }
}
