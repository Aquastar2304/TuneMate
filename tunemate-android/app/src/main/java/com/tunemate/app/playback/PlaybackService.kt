package com.tunemate.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.tunemate.app.MainActivity
import com.tunemate.app.TuneMateApp
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.config.AppConfig
import com.tunemate.app.core.net.ListeningEventIn
import com.tunemate.app.core.net.TrackFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the app's only ExoPlayer and its MediaSession. Media3 provides the media notification,
 * lock-screen and Bluetooth controls and the foreground-service handling. Created once; screens
 * never create or recreate the engine. Also runs the ListeningTracker, the sleep timer and the
 * queue persistence, because they must live as long as playback, not as long as a screen.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container get() = (application as TuneMateApp).container

    private lateinit var tracker: ListeningTracker
    private var tickJob: Job? = null
    private var sleepJob: Job? = null
    private var sleepEndOfTrack = false
    private var sleepEndsAt: Long? = null
    /** Volume before the sleep-timer fade started; put back however the fade ends. */
    private var preFadeVolume: Float? = null
    private var lastSave = 0L
    private val errorSkip = ErrorSkipPolicy()
    private var artwork: NotificationArtwork? = null
    /** Shown by the UI (session extra) after a failed song; cleared when a song plays again. */
    private var playbackNotice: String? = null

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(AppConfig.userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .build()

        tracker = ListeningTracker(sink = TrackerSink(), elapsed = SystemClock::elapsedRealtime)
        player.addListener(PlayerEvents())

        val openApp = PendingIntent.getActivity(
            this,
            REQUEST_SESSION_ACTIVITY,
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse("tunemate://player"))
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Artwork for the notification / lock screen: short timeouts, so an unreachable cover host
        // does not hold the artwork for 8 s+ (perf D4); the cache avoids refetching per update.
        val artHttp = DefaultHttpDataSource.Factory()
            .setUserAgent(AppConfig.userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(4_000)
            .setReadTimeoutMs(6_000)
        // Every song gets a picture: its saved cover offline, else its cover link, else the
        // generated art the app shows (NotificationArtwork).
        val bitmaps = NotificationArtwork(
            CacheBitmapLoader(
                DataSourceBitmapLoader(DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get(), DefaultDataSource.Factory(this, artHttp)),
            ),
            localCover = { id -> container.downloads.localCover(id) },
        )
        artwork = bitmaps
        session = MediaSession.Builder(this, player)
            .setBitmapLoader(bitmaps)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()

        // The TuneMate symbol (not Media3's default play-circle) in the corner of the media
        // notification and the lock-screen player.
        setMediaNotificationProvider(
            androidx.media3.session.DefaultMediaNotificationProvider(this).apply {
                setSmallIcon(com.tunemate.app.R.drawable.ic_stat_tunemate)
            },
        )
        restoreQueue()
        updateMediaButtons()
        // The Like button follows likes made anywhere in the app.
        scope.launch { container.likes.liked.collect { updateMediaButtons() } }
    }

    // ------------------------------------------------------------------ notification buttons

    /**
     * Extra buttons on the media notification, lock screen and system media controls, next to
     * Previous / Play-pause / Next (which Media3 adds itself): Like (signed-in songs only) and
     * Shuffle. Both act on the real player and account; the icons follow the real state.
     */
    private fun updateMediaButtons() {
        val s = session ?: return
        val np = player.currentMediaItem?.let(TrackMediaItem::fromMediaItem)
        val buttons = buildList {
            if (np != null && !np.isRecording && np.trackId > 0 && container.session.userId != null) {
                val liked = container.likes.isLiked(np.trackId)
                add(
                    CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                        .setDisplayName(if (liked) "Unlike" else "Like")
                        .setSessionCommand(SessionCommand(CMD_LIKE, Bundle.EMPTY))
                        .setSlots(CommandButton.SLOT_OVERFLOW)
                        .build(),
                )
            }
            if (player.mediaItemCount > 1) {
                val on = player.shuffleModeEnabled
                add(
                    CommandButton.Builder(if (on) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
                        .setDisplayName(if (on) "Shuffle off" else "Shuffle on")
                        .setSessionCommand(SessionCommand(CMD_SHUFFLE, Bundle.EMPTY))
                        .setSlots(CommandButton.SLOT_OVERFLOW)
                        .build(),
                )
            }
        }
        s.setMediaButtonPreferences(buttons)
    }

    private fun toggleLikeCurrent() {
        val np = player.currentMediaItem?.let(TrackMediaItem::fromMediaItem) ?: return
        if (np.isRecording || np.trackId <= 0) return
        scope.launch {
            // LikesRepository is optimistic and reverts on failure; the flow updates the button.
            runCatching { container.likes.toggle(np.trackId, np.hobbyId) }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiping the app away keeps music playing; if nothing plays, the service stops. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!isPlaybackOngoing) pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        tracker.finish(ListeningTracker.End.Stopped)
        clearSleep()
        saveQueue(force = true)
        flushListens()
        // Cancel our coroutines before the player is released, so none of them touches it after.
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        artwork?.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ queue persistence

    private fun owner(): Long? = container.session.userId

    /**
     * The signed-in account's saved queue, as media items. Works in a cold process too: waits for
     * the session to be read (DataStore), points the download store at the account (so saved songs
     * play from their files), then reads the queue file on IO. Null when nothing is saved.
     */
    private suspend fun loadSavedQueue(): Pair<SavedQueue, List<MediaItem>>? {
        val signedIn = container.session.awaitLoaded() as? SessionState.SignedIn ?: return null
        val owner = signedIn.session.userId ?: return null
        if (container.downloads.currentOwner != owner) container.downloads.setOwner(owner)
        val saved = container.queueStore.load(owner) ?: return null
        // localFileFor checks each file on disk: off the main thread.
        return saved to withContext(Dispatchers.IO) { saved.items.map { TrackMediaItem.toMediaItem(it, localFileFor(it)) } }
    }

    private fun restoreQueue() {
        scope.launch {
            val (saved, items) = loadSavedQueue() ?: return@launch
            // (Recordings are never saved: their links expire, see SavedQueue.withoutRecordings.)
            if (player.mediaItemCount > 0 || items.isEmpty()) return@launch
            player.setMediaItems(items, saved.index.coerceIn(0, items.lastIndex), saved.positionMs)
            player.shuffleModeEnabled = saved.shuffle
            player.repeatMode = when (saved.repeat) {
                RepeatMode.Off -> Player.REPEAT_MODE_OFF
                RepeatMode.All -> Player.REPEAT_MODE_ALL
                RepeatMode.One -> Player.REPEAT_MODE_ONE
            }
            // Not prepared: nothing is fetched until the user presses Play.
        }
    }

    private fun snapshot(): SavedQueue = SavedQueue(
        items = (0 until player.mediaItemCount).map { TrackMediaItem.fromMediaItem(player.getMediaItemAt(it)) },
        index = player.currentMediaItemIndex.coerceAtLeast(0),
        positionMs = player.currentPosition.coerceAtLeast(0),
        shuffle = player.shuffleModeEnabled,
        repeat = when (player.repeatMode) {
            Player.REPEAT_MODE_ALL -> RepeatMode.All
            Player.REPEAT_MODE_ONE -> RepeatMode.One
            else -> RepeatMode.Off
        },
    ).withoutRecordings()

    /**
     * Snapshots the queue on the main thread (the player lives there) and writes it on the store's
     * IO queue. Runs in appScope so the last save of onDestroy still completes; QueueStore keeps
     * writes in call order.
     */
    private fun saveQueue(force: Boolean = false) {
        val owner = owner() ?: return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastSave < 15_000) return
        lastSave = now
        val snap = snapshot()
        container.appScope.launch(start = CoroutineStart.UNDISPATCHED) { container.queueStore.save(owner, snap) }
    }

    private fun deleteSavedQueue() {
        val owner = owner() ?: return
        container.appScope.launch(start = CoroutineStart.UNDISPATCHED) { container.queueStore.delete(owner) }
    }

    private fun localFileFor(item: NowPlaying) =
        if (item.isRecording) null else container.downloads.localFile(item.trackId)

    // ------------------------------------------------------------------ listening events

    /** Shared-link plays (F-065) never reach the sink: ListeningTracker.isTracked drops them. */
    private inner class TrackerSink : ListeningTracker.Sink {
        override fun onEvent(event: ListeningEventIn) {
            val owner = owner() ?: return
            // appScope, not the service scope: onDestroy finishes the tracker and then cancels
            // `scope` a few lines later, which dropped the final "stopped" event before it ran.
            container.appScope.launch(Dispatchers.IO) { container.listenQueue.add(owner, event) }
        }

        override fun onReallyStarted(trackId: Long) {
            if (owner() == null || container.listenQueue.paused) return
            scope.launch(Dispatchers.IO) { runCatching { container.api.logRecentPlay(trackId) } }
        }
    }

    /**
     * Hobby feedback (F-027) for songs played from a hobby playlist, wherever the app is: a full
     * listen sends "complete", leaving within the first 15 s sends "skip". Needs the hobby id.
     */
    private fun hobbyFeedback(item: NowPlaying, positionMs: Long, completed: Boolean) {
        val hobbyId = item.hobbyId ?: return
        if (!ListeningTracker.isTracked(item) || owner() == null) return
        val duration = item.durationMs
        val event = when {
            completed || (duration > 0 && positionMs >= duration - 5_000) -> "complete"
            positionMs in 1L..15_000L -> "skip"
            else -> return
        }
        val body = TrackFeedback(item.trackId, hobbyId, event, positionMs.coerceAtLeast(0))
        container.appScope.launch(Dispatchers.IO) { runCatching { container.api.trackFeedback(body) } }
    }

    private fun flushListens() {
        val owner = owner() ?: return
        container.appScope.launch(Dispatchers.IO) { container.listenQueue.flush(owner) }
    }

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            var sinceFlush = 0L
            while (isActive) {
                delay(1_000)
                tracker.tick()
                saveQueue()
                sinceFlush += 1_000
                if (sinceFlush >= AppConfig.LISTEN_FLUSH_MS) {
                    sinceFlush = 0
                    flushListens()
                }
            }
        }
    }

    private inner class PlayerEvents : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            tracker.onIsPlayingChanged(isPlaying)
            if (isPlaying) {
                errorSkip.reset()
                setNotice(null)
            }
            if (isPlaying) startTicker() else {
                tickJob?.cancel()
                saveQueue(force = true)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val end = when (reason) {
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> ListeningTracker.End.Complete
                else -> ListeningTracker.End.Changed
            }
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                // A new queue (playTracks, restore): earlier failures and their notice are over.
                errorSkip.reset()
                setNotice(null)
            }
            val item = mediaItem?.let(TrackMediaItem::fromMediaItem)
            // F-075: "offline" means the phone had no validated connection, not "played from a file".
            tracker.onItemChanged(item, player.isPlaying, end, offline = !container.network.isOnlineNow())
            if (sleepEndOfTrack && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                player.pause()
                clearSleep()
            }
            saveQueue(force = true)
            updateMediaButtons()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = updateMediaButtons()

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            val auto = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
            val moved = reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex != newPosition.mediaItemIndex
            if (!auto && !moved) return
            val prev = oldPosition.mediaItem?.let(TrackMediaItem::fromMediaItem) ?: return
            hobbyFeedback(prev, oldPosition.positionMs, completed = auto)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                player.currentMediaItem?.let(TrackMediaItem::fromMediaItem)?.let { hobbyFeedback(it, player.duration, completed = true) }
                tracker.finish(ListeningTracker.End.Complete)
                if (sleepEndOfTrack) clearSleep()
                flushListens()
            }
        }

        /**
         * F-067: a song that cannot be played (404 stream, bad file, no network for a stream) is
         * skipped and the queue goes on; after a whole run of failures, or on the last song, the
         * player pauses with "This song can't be played right now."
         */
        override fun onPlayerError(error: PlaybackException) {
            val offline = isNetworkError(error) && !container.network.online.value
            val decision = errorSkip.onError(offline = offline, queue = object : ErrorSkipPolicy.Queue {
                override val itemCount get() = player.mediaItemCount
                override fun hasNext() = player.hasNextMediaItem()
                override fun skipToNextAndPlay() {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
                override fun pause() = player.pause()
                override fun skipToNextLocalAndPlay(): Boolean {
                    val from = player.currentMediaItemIndex
                    val next = (from + 1 until player.mediaItemCount).firstOrNull { i ->
                        player.getMediaItemAt(i).localConfiguration?.uri?.scheme == "file"
                    } ?: return false
                    player.seekTo(next, 0)
                    player.prepare()
                    player.play()
                    return true
                }
            })
            setNotice(
                when {
                    decision == ErrorSkipPolicy.Decision.Skipped -> ErrorSkipPolicy.SKIPPING
                    offline -> ErrorSkipPolicy.CANT_PLAY_OFFLINE
                    else -> ErrorSkipPolicy.CANT_PLAY
                },
            )
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (timeline.isEmpty) {
                tracker.finish(ListeningTracker.End.Stopped)
                deleteSavedQueue()
            }
            // Shuffle only shows for a queue of 2+ songs.
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) updateMediaButtons()
        }
    }

    private fun isNetworkError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        -> true
        else -> false
    }

    // ------------------------------------------------------------------ sleep timer

    private fun setSleep(minutes: Int) {
        sleepJob?.cancel()
        sleepJob = null
        restoreVolume()
        sleepEndOfTrack = false
        sleepEndsAt = null
        when {
            minutes == SLEEP_END_OF_TRACK -> sleepEndOfTrack = true
            minutes > 0 -> {
                val endsAt = System.currentTimeMillis() + minutes * 60_000L
                sleepEndsAt = endsAt
                sleepJob = scope.launch {
                    val fadeMs = 10_000L
                    delay((minutes * 60_000L - fadeMs).coerceAtLeast(0))
                    val startVolume = player.volume
                    preFadeVolume = startVolume
                    try {
                        val steps = 20
                        for (i in 1..steps) {
                            player.volume = startVolume * (1f - i.toFloat() / steps)
                            delay(fadeMs / steps)
                        }
                        player.pause()
                    } finally {
                        // Cancelled mid-fade (timer changed or turned off, end of track, service
                        // gone) or finished: the volume always goes back.
                        restoreVolume()
                    }
                    tracker.finish(ListeningTracker.End.Stopped)
                    clearSleep()
                }
            }
        }
        publishSleep()
    }

    private fun restoreVolume() {
        val volume = preFadeVolume ?: return
        preFadeVolume = null
        player.volume = volume
    }

    private fun clearSleep() {
        sleepJob?.cancel()
        sleepJob = null
        restoreVolume()
        sleepEndOfTrack = false
        sleepEndsAt = null
        publishSleep()
    }

    private fun publishSleep() = publishExtras()

    private fun setNotice(notice: String?) {
        if (notice == playbackNotice) return
        playbackNotice = notice
        publishExtras()
    }

    /** Session extras read by PlayerConnection: sleep timer and the playback notice. */
    private fun publishExtras() {
        session?.setSessionExtras(Bundle().apply {
            sleepEndsAt?.let { putLong(EXTRA_SLEEP_ENDS_AT, it) }
            putBoolean(EXTRA_SLEEP_EOT, sleepEndOfTrack)
            playbackNotice?.let { putString(EXTRA_NOTICE, it) }
        })
    }

    // ------------------------------------------------------------------ session callback

    private inner class SessionCallback : MediaSession.Callback {
        /**
         * The service must be exported (system UI, Bluetooth, Android Auto connect to it), so any
         * app can connect. Only this app's own controller gets the custom commands (clear the
         * queue and delete the saved queue, restore, sleep timer); others get the standard ones.
         */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val builder = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                // The notification / lock-screen buttons reach the session from System UI, so these
                // two are open to every controller. They only like the playing song or toggle shuffle.
                .add(SessionCommand(CMD_LIKE, Bundle.EMPTY))
                .add(SessionCommand(CMD_SHUFFLE, Bundle.EMPTY))
            if (isOwnApp(controller)) {
                builder.add(SessionCommand(CMD_SLEEP, Bundle.EMPTY))
                    .add(SessionCommand(CMD_CLEAR, Bundle.EMPTY))
                    .add(SessionCommand(CMD_RESTORE, Bundle.EMPTY))
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(builder.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_LIKE -> {
                    toggleLikeCurrent()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                CMD_SHUFFLE -> {
                    player.shuffleModeEnabled = !player.shuffleModeEnabled
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            if (!isOwnApp(controller)) return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            when (customCommand.customAction) {
                CMD_SLEEP -> setSleep(args.getInt(ARG_MINUTES, 0))
                CMD_CLEAR -> {
                    tracker.finish(ListeningTracker.End.Stopped)
                    flushListens()
                    clearSleep()
                    player.stop()
                    player.clearMediaItems()
                    deleteSavedQueue()
                }
                CMD_RESTORE -> restoreQueue()
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** Restores URIs stripped in transit and prefers downloaded files. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                val np = TrackMediaItem.fromMediaItem(item)
                // Main thread: index only, no disk check (review-correctness #8).
                val local = if (np.isRecording) null else container.downloads.indexedFile(np.trackId)
                when {
                    local != null -> TrackMediaItem.toMediaItem(np, local)
                    item.localConfiguration != null -> item
                    item.requestMetadata.mediaUri != null -> item.buildUpon().setUri(item.requestMetadata.mediaUri).build()
                    else -> TrackMediaItem.toMediaItem(np, null)
                }
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }

        /**
         * Bluetooth "play" or the system resumption control after the process died (delivered by
         * MediaButtonReceiver): resume the saved queue. The session is usually still loading in a
         * cold process, so the answer is completed asynchronously once it has been read.
         */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                try {
                    val loaded = loadSavedQueue()
                    if (loaded == null || loaded.second.isEmpty()) {
                        result.setException(UnsupportedOperationException("nothing to resume"))
                    } else {
                        val (saved, items) = loaded
                        result.set(MediaSession.MediaItemsWithStartPosition(items, saved.index.coerceIn(0, items.lastIndex), saved.positionMs))
                    }
                } catch (e: CancellationException) {
                    result.cancel(false)
                    throw e
                } catch (e: Exception) {
                    result.setException(e)
                }
            }
            return result
        }
    }

    private fun isOwnApp(controller: MediaSession.ControllerInfo): Boolean = controller.packageName == packageName

    companion object {
        const val CMD_SLEEP = "tm.sleep"
        const val CMD_CLEAR = "tm.clear"
        const val CMD_RESTORE = "tm.restore"
        const val CMD_LIKE = "tm.like"
        const val CMD_SHUFFLE = "tm.shuffle"
        const val ARG_MINUTES = "minutes"
        const val SLEEP_END_OF_TRACK = -1
        const val EXTRA_SLEEP_ENDS_AT = "tm.sleepEndsAt"
        const val EXTRA_SLEEP_EOT = "tm.sleepEot"
        const val EXTRA_NOTICE = "tm.notice"
        private const val REQUEST_SESSION_ACTIVITY = 4001
    }
}
