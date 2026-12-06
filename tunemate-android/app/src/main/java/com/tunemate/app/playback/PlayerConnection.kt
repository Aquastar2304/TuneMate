package com.tunemate.app.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.tunemate.app.core.net.RecordingOut
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.offline.DownloadStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The UI's only handle on playback: a MediaController connected to [PlaybackService] (the engine
 * lives there and is never recreated by screens). Exposes [state] and every player command.
 * Commands issued before the controller connects are queued (briefly, see [PENDING_TTL_MS]) and
 * run on connect; a failed connect drops them. If the service goes away (killed, released) the
 * UI state is reset (no stale queue) and, while [shouldReconnect] says so (signed in), it
 * reconnects with backoff; the recreated service restores the saved queue by itself.
 * The 250 ms position ticker only runs while the app is in the foreground.
 * Must be used from the main thread.
 */
class PlayerConnection(
    context: Context,
    private val downloads: DownloadStore,
    private val scope: CoroutineScope,
    private val shouldReconnect: () -> Boolean = { false },
    private val recordingUrl: (String) -> String,
) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    /** Only "is there a queue" (changes rarely; the app root collects this, not [state]). */
    val hasQueue: StateFlow<Boolean> = _state.map { it.hasQueue }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, false)

    private class Pending(val at: Long, val block: (MediaController) -> Unit)

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = ArrayDeque<Pending>()
    private var ticker: Job? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempts = 0

    /** True while some activity of the app is started (ProcessLifecycleOwner). */
    private var foreground = false

    init {
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    foreground = true
                    refresh()
                    if (controller?.isPlaying == true) startTicker()
                }
                Lifecycle.Event.ON_STOP -> {
                    foreground = false
                    ticker?.cancel()
                }
                else -> Unit
            }
        })
    }

    /** Connects once (called at app start and lazily by any command). */
    fun connect() {
        if (future != null) return
        reconnectJob?.cancel()
        reconnectJob = null
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val f = MediaController.Builder(appContext, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) = readExtras(extras)
                override fun onDisconnected(controller: MediaController) {
                    this@PlayerConnection.controller = null
                    future = null
                    ticker?.cancel()
                    // The service (and its queue) is gone: show nothing rather than a stale queue.
                    _state.value = PlayerUiState()
                    scheduleReconnect()
                }
            })
            .buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull()
            if (c == null) {
                future = null
                // Never run stale commands (an old playTracks) on a later, unrelated connect.
                pending.clear()
                scheduleReconnect()
                return@addListener
            }
            controller = c
            reconnectAttempts = 0
            c.addListener(events)
            readExtras(c.sessionExtras)
            refresh()
            val now = SystemClock.elapsedRealtime()
            while (pending.isNotEmpty()) {
                val p = pending.removeFirst()
                if (now - p.at <= PENDING_TTL_MS) p.block(c)
            }
            if (c.isPlaying) startTicker()
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect() || reconnectJob?.isActive == true || reconnectAttempts >= MAX_RECONNECTS) return
        val wait = (1_000L shl reconnectAttempts).coerceAtMost(30_000L)
        reconnectAttempts++
        reconnectJob = scope.launch {
            delay(wait)
            if (controller == null && shouldReconnect()) connect()
        }
    }

    /** Asks the service to load this account's saved queue (after sign-in or at start). */
    fun restoreQueue() = command { it.sendCustomCommand(SessionCommand(PlaybackService.CMD_RESTORE, Bundle.EMPTY), Bundle.EMPTY) }

    // ------------------------------------------------------------------ commands

    /**
     * Replaces the queue with [tracks] and starts at [startIndex]. [context] e.g. "hobby:<playlistId>".
     * [hobbyId] tags hobby plays for hobby feedback (likes, skip/complete).
     * [shuffle]: null keeps the current shuffle state (row taps, Play; F-078), true/false sets it
     * (the Shuffle buttons pass true).
     */
    fun playTracks(tracks: List<TrackOut>, startIndex: Int = 0, context: String? = null, shuffle: Boolean? = null, hobbyId: Long? = null) {
        val playable = tracks.filter { it.canPlay || downloads.isDownloaded(it.id) }
        if (playable.isEmpty()) return
        val startTrack = tracks.getOrNull(startIndex)
        val start = playable.indexOfFirst { it.id == startTrack?.id }.coerceAtLeast(0)
        val items = playable.map { TrackMediaItem.toMediaItem(it, context, downloads.indexedFile(it.id), hobbyId) }
        command { c ->
            if (shuffle != null) c.shuffleModeEnabled = shuffle
            c.setMediaItems(items, if (shuffle == true && startTrack == null) 0 else start, 0L)
            c.prepare()
            c.play()
        }
    }

    /** Plays saved recordings (kind = recording, never tracked). */
    fun playRecordings(recordings: List<RecordingOut>, startIndex: Int = 0) {
        val items = recordings.mapNotNull { r ->
            r.playable?.url?.let { TrackMediaItem.toMediaItem(TrackMediaItem.nowPlaying(r, recordingUrl(it))) }
        }
        if (items.isEmpty()) return
        command { c ->
            c.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex), 0L)
            c.prepare()
            c.play()
        }
    }

    fun play() = command { c ->
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
        c.play()
    }

    fun pause() = command { it.pause() }

    fun toggle() {
        val c = controller
        if (c != null && c.playWhenReady && c.playbackState != Player.STATE_ENDED) pause() else play()
    }

    fun next() = command { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }

    /** Restarts the song when more than 3 s in, else goes to the previous one. */
    fun previous() = command { c ->
        if (c.currentPosition > 3_000 || !c.hasPreviousMediaItem()) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    /** Swipe right on the artwork: always the previous song (never a restart), when there is one. */
    fun skipToPreviousSong() = command { c -> if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem() }

    fun seekTo(positionMs: Long) = command { it.seekTo(positionMs.coerceAtLeast(0)) }

    fun setShuffle(on: Boolean) = command { it.shuffleModeEnabled = on }

    fun cycleRepeat() = command { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun skipToQueueItem(index: Int) = command { c ->
        if (index in 0 until c.mediaItemCount) {
            c.seekToDefaultPosition(index)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun moveQueueItem(from: Int, to: Int) = command { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) c.moveMediaItem(from, to)
    }

    /**
     * Reorders the queue to follow a reordered list (e.g. a user playlist), only when every queue
     * item was started from [context] and shuffle is off. Track ids not in the queue are ignored.
     */
    fun followReorder(context: String, ordered: List<Long>) = command { c ->
        if (c.shuffleModeEnabled || c.mediaItemCount == 0) return@command
        val ids = (0 until c.mediaItemCount).map { TrackMediaItem.fromMediaItem(c.getMediaItemAt(it)) }
        if (ids.any { it.context != context }) return@command
        val current = ids.map { it.trackId }.toMutableList()
        val inQueue = current.toSet()
        val desired = ordered.filter { it in inQueue }.distinct()
        if (desired.size != current.size) return@command
        desired.forEachIndexed { target, id ->
            val from = current.indexOf(id)
            if (from != target && from >= 0) {
                c.moveMediaItem(from, target)
                current.add(target, current.removeAt(from))
            }
        }
    }

    fun removeQueueItem(index: Int) = command { c ->
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    /** Appends to the end of the queue (starts playing if the queue was empty). */
    fun addToQueue(track: TrackOut, context: String? = null) {
        val item = TrackMediaItem.toMediaItem(track, context, downloads.indexedFile(track.id))
        command { c ->
            val wasEmpty = c.mediaItemCount == 0
            c.addMediaItem(item)
            if (wasEmpty) {
                c.prepare(); c.play()
            }
        }
    }

    /** Inserts right after the current song. */
    fun playNext(track: TrackOut, context: String? = null) {
        val item = TrackMediaItem.toMediaItem(track, context, downloads.indexedFile(track.id))
        command { c ->
            if (c.mediaItemCount == 0) {
                c.setMediaItem(item); c.prepare(); c.play()
            } else {
                c.addMediaItem((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), item)
            }
        }
    }

    fun setSleepTimer(request: SleepRequest) {
        val minutes = when (request) {
            is SleepRequest.Minutes -> request.minutes.coerceAtLeast(1)
            SleepRequest.EndOfTrack -> PlaybackService.SLEEP_END_OF_TRACK
            SleepRequest.Off -> 0
        }
        command { it.sendCustomCommand(SessionCommand(PlaybackService.CMD_SLEEP, Bundle.EMPTY), Bundle().apply { putInt(PlaybackService.ARG_MINUTES, minutes) }) }
    }

    fun setVolume(volume: Float) = command { it.volume = volume.coerceIn(0f, 1f) }

    /** Stops playback, empties the queue and forgets the saved queue (sign-out, "Clear queue"). */
    fun clear() = command { it.sendCustomCommand(SessionCommand(PlaybackService.CMD_CLEAR, Bundle.EMPTY), Bundle.EMPTY) }

    // ------------------------------------------------------------------ state

    private fun command(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null && c.isConnected) block(c) else {
            if (pending.size >= MAX_PENDING) pending.removeFirst()
            pending.addLast(Pending(SystemClock.elapsedRealtime(), block))
            // A user command is a fresh reason to try again, even after the backoff gave up.
            reconnectAttempts = 0
            connect()
        }
    }

    private val events = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh()
            if (player.isPlaying) startTicker() else ticker?.cancel()
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update { it.copy(error = serviceNotice ?: ErrorSkipPolicy.CANT_PLAY) }
        }
    }

    private fun startTicker() {
        if (!foreground || ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(250)
                val c = controller ?: break
                _state.update { it.copy(positionMs = c.currentPosition.coerceAtLeast(0), bufferedMs = c.bufferedPosition.coerceAtLeast(0)) }
                if (!c.isPlaying) break
            }
        }
    }

    private fun refresh() {
        val c = controller ?: return
        val queue = (0 until c.mediaItemCount).map { TrackMediaItem.fromMediaItem(c.getMediaItemAt(it)) }
        val item: MediaItem? = c.currentMediaItem
        val now = item?.let(TrackMediaItem::fromMediaItem)
        val duration = c.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: (now?.durationMs ?: 0L)
        val around = neighbours(c)
        _state.update {
            it.copy(
                connected = true,
                item = now,
                isPlaying = c.isPlaying,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                positionMs = c.currentPosition.coerceAtLeast(0),
                durationMs = duration,
                bufferedMs = c.bufferedPosition.coerceAtLeast(0),
                shuffle = c.shuffleModeEnabled,
                repeat = when (c.repeatMode) {
                    Player.REPEAT_MODE_ALL -> RepeatMode.All
                    Player.REPEAT_MODE_ONE -> RepeatMode.One
                    else -> RepeatMode.Off
                },
                queue = queue,
                index = c.currentMediaItemIndex,
                playWhenReady = c.playWhenReady,
                upNext = upNextOrder(c),
                previousIndex = around.first,
                nextIndices = around.second,
                volume = c.volume,
                // The service skips failed songs (F-067) and says so in a session extra; it clears
                // the notice as soon as a song plays again.
                error = serviceNotice ?: if (c.playerError != null) ErrorSkipPolicy.CANT_PLAY else null,
            )
        }
    }

    /**
     * The previous index and the next two indices, as seekToPrevious/NextMediaItem would move
     * (shuffle and repeat-all honoured; repeat-one treated as off, as Media3 does for skips).
     */
    private fun neighbours(c: MediaController): Pair<Int, List<Int>> {
        val timeline = c.currentTimeline
        val current = c.currentMediaItemIndex
        if (timeline.isEmpty || current == androidx.media3.common.C.INDEX_UNSET) return -1 to emptyList()
        val repeat = if (c.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else c.repeatMode
        val shuffle = c.shuffleModeEnabled
        val prev = timeline.getPreviousWindowIndex(current, repeat, shuffle).takeIf { it != androidx.media3.common.C.INDEX_UNSET && it != current } ?: -1
        val next = ArrayList<Int>(2)
        var i = current
        while (next.size < 2) {
            i = timeline.getNextWindowIndex(i, repeat, shuffle)
            if (i == androidx.media3.common.C.INDEX_UNSET || i == current) break
            next.add(i)
        }
        return prev to next
    }

    /** Queue indices after the current one, in play order (honours shuffle; repeat ignored). */
    private fun upNextOrder(c: MediaController): List<Int> {
        val timeline = c.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val out = ArrayList<Int>()
        var i = c.currentMediaItemIndex
        while (out.size < timeline.windowCount) {
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            if (i == androidx.media3.common.C.INDEX_UNSET) break
            out.add(i)
        }
        return out
    }

    private companion object {
        /** Commands older than this when the controller finally connects are dropped. */
        const val PENDING_TTL_MS = 10_000L
        const val MAX_PENDING = 16
        const val MAX_RECONNECTS = 5
    }

    /** Latest playback notice from the service ("Playback unavailable - skipping"), or null. */
    private var serviceNotice: String? = null

    private fun readExtras(extras: Bundle) {
        serviceNotice = extras.getString(PlaybackService.EXTRA_NOTICE)
        _state.update { s ->
            s.copy(error = serviceNotice ?: if (controller?.playerError != null) ErrorSkipPolicy.CANT_PLAY else null)
        }
        val endsAt = extras.getLong(PlaybackService.EXTRA_SLEEP_ENDS_AT, 0L).takeIf { it > 0 }
        val eot = extras.getBoolean(PlaybackService.EXTRA_SLEEP_EOT, false)
        _state.update { it.copy(sleep = if (endsAt == null && !eot) null else SleepState(endsAt, eot)) }
    }
}
