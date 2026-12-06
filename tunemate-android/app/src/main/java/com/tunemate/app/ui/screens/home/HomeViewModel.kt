package com.tunemate.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.DailyOut
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.net.RecentItem
import com.tunemate.app.core.net.RecommendationsOut
import com.tunemate.app.core.net.RegionalSection
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.UserPlaylistOut
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Runs [block]; an [ApiException] becomes a failed [Result]. Cancellation still propagates. */
internal suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: ApiException) {
    Result.failure(e)
}

/** Everything Home shows. Null lists mean "not loaded yet" (skeleton); empty means "nothing" (section hidden). */
data class HomeUiState(
    val reco: RecommendationsOut? = null,
    val daily: DailyOut? = null,
    val recent: List<RecentItem>? = null,
    val hobbies: List<HobbyOut>? = null,
    val hobbyPlaylists: List<PlaylistOut> = emptyList(),
    val regional: List<RegionalSection> = emptyList(),
    val fresh: List<TrackOut>? = null,
    val recapMonth: String? = null,
    val myPlaylists: List<UserPlaylistOut> = emptyList(),
    val loadedOnce: Boolean = false,
    val refreshing: Boolean = false,
    /** Set only when nothing at all could be loaded (full-screen error with retry). */
    val error: ApiException? = null,
)

class HomeViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var lastLoad = 0L

    init {
        load(userAction = false)
    }

    /** Reloads when the data is older than a minute (coming back to Home). */
    fun refreshIfStale() {
        if (System.currentTimeMillis() - lastLoad > STALE_MS && job?.isActive != true) load(userAction = false)
    }

    /** Quiet reload (new 4.5-hour window): no spinner. */
    fun reload() = load(userAction = false)

    /** Pull to refresh / retry. */
    fun refresh() = load(userAction = true)

    private fun load(userAction: Boolean) {
        if (job?.isActive == true) {
            if (!userAction) return
            job?.cancel()
        }
        // A pull to refresh should show the server's newest answer, not the 60 s read cache.
        if (userAction) container.api.client.clearCache()
        _state.update { it.copy(refreshing = userAction && it.loadedOnce, error = if (userAction) null else it.error) }
        job = viewModelScope.launch {
            val api = container.api
            coroutineScope {
                val reco = async { attempt { api.recommendations() } }
                val daily = async { attempt { api.daily() } }
                val recent = async {
                    val merged = attempt { api.recentItems() }
                    if (merged.isSuccess) merged
                    else {
                        // Just the songs if the merged answer fails (as the web app does).
                        val songs = attempt { api.recent(20).map { RecentItem(type = "track", track = it) } }
                        if (songs.isSuccess) songs else merged
                    }
                }
                val hobbies = async { attempt { container.hobbies.hobbies() } }
                val playlists = async { attempt { container.hobbies.playlists() } }
                val regional = async { attempt { api.regionalForYou() } }
                val fresh = async { attempt { api.catalogueTracks(sort = "recent", playableOnly = true, limit = 12).tracks } }
                val recap = async { attempt { api.insights("7d").recapMonths.firstOrNull() } }
                val mine = async { attempt { api.userPlaylists() } }
                val likes = async { attempt { container.likes.refresh() } }

                val r = reco.await()
                val d = daily.await()
                val rc = recent.await()
                val h = hobbies.await()
                val p = playlists.await()
                val rg = regional.await()
                val f = fresh.await()
                val cap = recap.await()
                val m = mine.await()
                likes.await()

                // Seed the shared liked set with every song we got.
                val tracks = buildList {
                    r.getOrNull()?.collections?.forEach { addAll(it.tracks) }
                    d.getOrNull()?.playlists?.forEach { addAll(it.tracks) }
                    rc.getOrNull()?.mapNotNull { it.track }?.let(::addAll)
                    rg.getOrNull()?.forEach { addAll(it.tracks) }
                    f.getOrNull()?.let(::addAll)
                }
                container.likes.seed(tracks)

                val core = listOf(r, d, rc, h)
                val allFailed = core.all { it.isFailure } && f.isFailure
                val firstError = core.firstNotNullOfOrNull { it.exceptionOrNull() as? ApiException }

                _state.update { old ->
                    val keep = old.loadedOnce
                    old.copy(
                        reco = r.getOrNull() ?: old.reco,
                        daily = d.getOrNull() ?: old.daily,
                        recent = rc.getOrNull() ?: old.recent ?: if (rc.isFailure) emptyList() else null,
                        hobbies = h.getOrNull() ?: old.hobbies ?: if (h.isFailure) emptyList() else null,
                        hobbyPlaylists = p.getOrNull() ?: old.hobbyPlaylists,
                        regional = rg.getOrNull() ?: old.regional,
                        fresh = f.getOrNull() ?: old.fresh ?: if (f.isFailure) emptyList() else null,
                        recapMonth = cap.getOrNull() ?: old.recapMonth,
                        myPlaylists = m.getOrNull() ?: old.myPlaylists,
                        loadedOnce = true,
                        refreshing = false,
                        error = if (allFailed && !keep) firstError else null,
                    )
                }
                if (!allFailed) lastLoad = System.currentTimeMillis()
            }
        }
    }

    /** Deletes a hobby (and its playlist), then reloads hobbies. */
    suspend fun deleteHobby(id: Long) {
        container.hobbies.delete(id)
        val hobbies = attempt { container.hobbies.hobbies() }.getOrNull()
        val playlists = attempt { container.hobbies.playlists() }.getOrNull()
        _state.update {
            it.copy(
                hobbies = hobbies ?: it.hobbies?.filterNot { h -> h.id == id },
                hobbyPlaylists = playlists ?: it.hobbyPlaylists.filterNot { p -> p.hobbyId == id },
            )
        }
    }

    private companion object {
        const val STALE_MS = 60_000L
    }
}
