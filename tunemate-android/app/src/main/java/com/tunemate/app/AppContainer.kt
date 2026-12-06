package com.tunemate.app

import android.app.Application
import android.app.NotificationManager
import com.tunemate.app.core.auth.AuthRepository
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.auth.SessionStore
import com.tunemate.app.core.config.AppConfig
import com.tunemate.app.core.data.HobbyRepository
import com.tunemate.app.core.data.LikesRepository
import com.tunemate.app.core.data.NotificationsRepository
import com.tunemate.app.core.data.RecoHidden
import com.tunemate.app.core.data.ReferenceRepository
import com.tunemate.app.core.net.Api
import com.tunemate.app.core.net.ApiClient
import com.tunemate.app.core.net.NetworkMonitor
import com.tunemate.app.core.net.ServerWake
import com.tunemate.app.core.net.awaitUse
import com.tunemate.app.core.prefs.SettingsStore
import com.tunemate.app.notifications.FeedbackWorker
import com.tunemate.app.notifications.ReminderCovers
import com.tunemate.app.notifications.ReminderScheduler
import com.tunemate.app.notifications.UpdatesWorker
import com.tunemate.app.offline.DownloadStore
import com.tunemate.app.playback.ListenQueue
import com.tunemate.app.playback.PlayerConnection
import com.tunemate.app.playback.QueueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Manual dependency container: every process-wide singleton, created lazily, once.
 * Screens reach it through LocalAppContainer; services and receivers through TuneMateApp.
 */
class AppContainer(val app: Application) {

    /** Lives as long as the process. Main dispatcher; switch to IO for disk/network. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val okHttp: OkHttpClient by lazy { ApiClient.defaultClient() }

    /** filesDir, resolved once (each Context.getFilesDir call stats the directory: a disk read). */
    private val files: File by lazy { app.filesDir }

    private val healthClient: OkHttpClient by lazy {
        okHttp.newBuilder().readTimeout(AppConfig.HEALTH_TIMEOUT_S, TimeUnit.SECONDS).build()
    }

    /** Validated internet on the default network (offline banner, listening events). */
    val network: NetworkMonitor by lazy { NetworkMonitor(app) }

    val session: SessionStore by lazy { SessionStore(app, appScope) }
    val settings: SettingsStore by lazy { SettingsStore(app) }

    val serverWake: ServerWake by lazy {
        ServerWake(check = {
            val request = Request.Builder().url(AppConfig.apiBase + "/health").header("User-Agent", AppConfig.userAgent).build()
            healthClient.newCall(request).awaitUse { it.isSuccessful }
        })
    }

    val apiClient: ApiClient by lazy {
        ApiClient(
            baseUrl = AppConfig.apiBase,
            tokenProvider = { session.token() },
            // Launched, not awaited: a sign-out hook's own request (the listening-events flush)
            // can get the same 401, and awaiting endSession there would re-enter its Mutex and
            // hang sign-out forever. The failing request throws at once either way.
            onSessionEnded = { reason, sentToken -> appScope.launch { auth.endSession(reason, sentToken) } },
            http = okHttp,
            waker = serverWake,
        )
    }

    val api: Api by lazy { Api(apiClient) }

    val auth: AuthRepository by lazy { AuthRepository(api, session).also(::wireAuthHooks) }

    val downloads: DownloadStore by lazy { DownloadStore(File(files, "downloads"), okHttp) }

    val queueStore: QueueStore by lazy { QueueStore(File(files, "player")) }

    val listenQueue: ListenQueue by lazy { ListenQueue(File(files, "listen")) { api.postListeningEvents(it) } }

    val player: PlayerConnection by lazy {
        PlayerConnection(app, downloads, appScope, shouldReconnect = { session.userId != null }) { api.recordingAudioUrl(it) }
    }

    val likes: LikesRepository by lazy { LikesRepository(api, appScope) }

    val reminders: ReminderScheduler by lazy {
        ReminderScheduler(
            app,
            settings,
            ReminderCovers(File(files, "covers"), okHttp) { playlistId ->
                api.hobbyPlaylist(playlistId).tracks.firstNotNullOfOrNull { t -> t.coverUrl?.takeIf { it.startsWith("http") } }
            },
        )
    }

    val hobbies: HobbyRepository by lazy { HobbyRepository(api, session, reminders, File(files, "hobby/review.json")) }

    val notifications: NotificationsRepository by lazy { NotificationsRepository(api, appScope) }

    val reference: ReferenceRepository by lazy { ReferenceRepository(api) }

    /** "Not for me" songs, hidden from every mix at once (F-057). */
    val recoHidden: RecoHidden by lazy { RecoHidden() }

    /**
     * Reacts to account changes: downloads owner, workers, queue restore, reminders. Called once
     * by TuneMateApp (every process start, including ones started by a receiver or the service).
     */
    fun start() {
        appScope.launch {
            var remindersSynced = false
            session.state
                .map { (it as? SessionState.SignedIn)?.session?.userId to (it is SessionState.Loading) }
                .distinctUntilChanged()
                .collect { (userId, loading) ->
                    if (loading) return@collect
                    downloads.setOwner(userId)
                    if (userId != null) {
                        listenQueue.resume()
                        // WorkManager's first getInstance opens its database: not on the main thread.
                        launch(Dispatchers.IO) { UpdatesWorker.schedule(app) }
                        player.connect()
                        launch { player.setVolume(settings.volume.first()) }
                        player.restoreQueue()
                        launch(Dispatchers.IO) { listenQueue.flush(userId) }
                        // A force-stop or a revoked exact-alarm grant cancels every alarm without a
                        // broadcast: re-arm from the local cache on every start (cheap, offline).
                        // Then, once per process, pick up hobbies edited elsewhere (web), best
                        // effort. In sequence, so the older cache never re-arms after the sync.
                        val syncNow = !remindersSynced
                        remindersSynced = true
                        launch(Dispatchers.IO) {
                            // Once per process: a reminder due in the last hour whose alarm never
                            // fired (force-stop) is offered on Home (RM-03).
                            reminders.rescheduleFromCache(detectMissed = syncNow)
                            if (syncNow) hobbies.syncReminders()
                        }
                    }
                }
        }
        watchNetwork()
    }

    /** Network regained: send the listening events that waited offline (ARCHITECTURE.md §6.7). */
    private fun watchNetwork() {
        // If registering fails (OEM SecurityException, callback limit), the other flush triggers
        // (start, background, every minute while playing) still apply.
        network.start {
            val userId = session.userId ?: return@start
            appScope.launch(Dispatchers.IO) { listenQueue.flush(userId) }
        }
    }

    private fun wireAuthHooks(auth: AuthRepository) {
        auth.onSignOut {
            val owner = session.userId
            if (owner != null) runCatching { listenQueue.flush(owner) }
            withContext(Dispatchers.Main) { player.clear() }
            owner?.let { queueStore.delete(it) }
            reminders.forgetAccount()
            UpdatesWorker.cancel(app)
            FeedbackWorker.cancelAll(app)
            app.getSystemService(NotificationManager::class.java)?.cancelAll()
            settings.clearAccountScoped()
            hobbies.clearReview()
            likes.clear()
            notifications.clear()
            recoHidden.clear()
        }
        auth.onSignIn {
            appScope.launch(Dispatchers.IO) { hobbies.syncReminders() }
        }
    }
}
