package com.tunemate.app.ui.screens.library

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.StatFs
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.offline.DownloadResult
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.ToastController
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/*
 * Small helpers shared by the library-area screens (Library, Liked, Downloads, User playlist,
 * Insights, Recap, Add to playlist). Screen-local: nothing here is a new HTTP client, player or
 * store; data still comes from AppContainer.
 */

// ---------------------------------------------------------------- last-loaded memory

/**
 * The last data each library screen loaded, per account, kept in memory only. Returning to a
 * screen shows it at once (so the saved scroll position lands on real rows) while a fresh copy
 * loads. A different account never sees another account's data.
 */
internal object LibraryMemory {
    private val map = ConcurrentHashMap<String, Any>()

    @Volatile
    private var owner: Long? = null

    @Synchronized
    private fun ensureOwner(userId: Long?) {
        if (owner != userId) {
            map.clear()
            owner = userId
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(userId: Long?, key: String): T? {
        ensureOwner(userId)
        return map[key] as? T
    }

    fun put(userId: Long?, key: String, value: Any) {
        ensureOwner(userId)
        map[key] = value
    }

    fun remove(userId: Long?, key: String) {
        ensureOwner(userId)
        map.remove(key)
    }
}

/** A value loaded from the server, with loading / refreshing / error state. */
@Stable
internal class Remote<T : Any>(initial: T?) {
    var data by mutableStateOf(initial)
        private set
    var error by mutableStateOf<ApiException?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set

    /** True only before the first value arrived (show skeletons). */
    val loading: Boolean get() = data == null && error == null

    internal var scope: CoroutineScope? = null
    internal var fetcher: (suspend (fresh: Boolean) -> T)? = null
    internal var onLoaded: (T) -> Unit = {}
    private var token = 0

    /** Loads again. [pull] shows the pull-to-refresh spinner. */
    fun reload(pull: Boolean = false) {
        val s = scope ?: return
        val f = fetcher ?: return
        val mine = ++token
        if (pull) refreshing = true
        if (data == null) error = null
        s.launch {
            try {
                val value = f(pull)
                if (mine == token) {
                    data = value
                    error = null
                    onLoaded(value)
                }
            } catch (e: ApiException) {
                if (mine == token) error = e
            } finally {
                if (mine == token) refreshing = false
            }
        }
    }

    /** Local change (optimistic update or a server answer from a mutation). */
    fun set(value: T) {
        data = value
        error = null
        onLoaded(value)
    }

    fun update(transform: (T) -> T) {
        data?.let { set(transform(it)) }
    }
}

/** Receiver of a [rememberRemote] fetch: [fresh] is true for pull-to-refresh (skip the GET cache). */
internal class RemoteCall(val fresh: Boolean)

/**
 * Loads [fetch] once for [memoryKey] (and again when the key changes), starting from the last
 * value this account loaded for the same key.
 */
@Composable
internal fun <T : Any> rememberRemote(memoryKey: String, fetch: suspend RemoteCall.() -> T): Remote<T> {
    val container = LocalAppContainer.current
    val userId = container.session.userId
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(fetch)
    val remote = remember(memoryKey, userId) { Remote<T>(LibraryMemory.get(userId, memoryKey)) }
    remote.scope = scope
    remote.fetcher = { fresh -> latest(RemoteCall(fresh)) }
    remote.onLoaded = { LibraryMemory.put(userId, memoryKey, it) }
    LaunchedEffect(remote) { remote.reload() }
    return remote
}

// ---------------------------------------------------------------- formatting

internal fun songs(n: Int): String = if (n == 1) "1 song" else "$n songs"

internal fun formatBytes(bytes: Long): String {
    val b = bytes.coerceAtLeast(0)
    return when {
        b >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", b / (1L shl 30).toDouble())
        b >= 1L shl 20 -> String.format(Locale.US, if (b >= 100L shl 20) "%.0f MB" else "%.1f MB", b / (1L shl 20).toDouble())
        b >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", b / (1L shl 10).toDouble())
        else -> "$b B"
    }
}

/** "45 s", "12 min", "3 h 5 min" (same as the web listenTime). */
internal fun listenTime(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    if (s < 60) return "$s s"
    val minutes = Math.round(s / 60.0)
    if (minutes < 60) return "$minutes min"
    val h = minutes / 60
    val m = minutes % 60
    return if (m > 0) "$h h $m min" else "$h h"
}

internal fun hourLabel(h: Int): String = when {
    h == 0 -> "12 am"
    h < 12 -> "$h am"
    h == 12 -> "12 pm"
    else -> "${h - 12} pm"
}

/** Total length of [tracks] ("42 min"), or null when no song has a duration. */
internal fun totalLength(tracks: List<TrackOut>): String? {
    val ms = tracks.sumOf { it.durationMs ?: 0L }
    return if (ms > 0) com.tunemate.app.core.data.Format.totalMinutes(ms) else null
}

/** Free space on the app's storage volume. */
internal fun freeBytes(context: Context): Long? = runCatching { StatFs(context.filesDir.path).availableBytes }.getOrNull()

// ---------------------------------------------------------------- system share and clipboard

internal fun shareText(context: Context, text: String, subject: String? = null) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
    runCatching {
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

internal fun copyText(context: Context, label: String, text: String): Boolean = runCatching {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    true
}.getOrDefault(false)

// ---------------------------------------------------------------- download all

/**
 * Saves every downloadable song in [tracks] one at a time in the app scope (so leaving the screen
 * does not stop it). Stops when the phone is out of space. Toasts a summary.
 */
internal fun downloadAll(container: AppContainer, toast: ToastController, tracks: List<TrackOut>) {
    val store = container.downloads
    val wanted = tracks.filter { it.canDownload && !store.isDownloaded(it.id) }
    val notAllowed = tracks.count { !it.canDownload && !store.isDownloaded(it.id) }
    if (wanted.isEmpty()) {
        toast.show(if (notAllowed > 0) "These songs can't be saved on your phone" else "Already downloaded", ToastKind.Info)
        return
    }
    toast.show("Downloading ${songs(wanted.size)}…", ToastKind.Info)
    container.appScope.launch {
        var saved = 0
        var failed = 0
        for (track in wanted) {
            when (val r = store.download(track)) {
                is DownloadResult.Saved -> saved++
                is DownloadResult.NotAllowed -> Unit
                is DownloadResult.NoAccount -> return@launch
                is DownloadResult.Cancelled -> return@launch // the user stopped the batch
                is DownloadResult.Failed -> {
                    failed++
                    if (r.message.contains("space", ignoreCase = true)) {
                        toast.show(r.message, ToastKind.Warn)
                        return@launch
                    }
                }
            }
        }
        val extra = if (notAllowed > 0) " · $notAllowed can't be saved" else ""
        when {
            failed == 0 -> toast.show("Downloaded ${songs(saved)}$extra", ToastKind.Ok)
            saved == 0 -> toast.show("The downloads failed. Try again.", ToastKind.Warn)
            else -> toast.show("Downloaded ${songs(saved)}, $failed failed$extra", ToastKind.Warn)
        }
    }
}

/**
 * "Download all" button: hidden when nothing in the list can be saved; shows progress while the
 * list's songs download and "Downloaded" when every allowed song is on the phone.
 */
@Composable
internal fun DownloadAllButton(tracks: List<TrackOut>, modifier: Modifier = Modifier) {
    val container = LocalAppContainer.current
    val toast = LocalToast.current
    val items by container.downloads.items.collectAsState()
    val progress by container.downloads.progress.collectAsState()
    val allowed = tracks.filter { it.canDownload }
    if (allowed.isEmpty()) return
    val savedIds = remember(items) { items.map { it.track.id }.toSet() }
    val saved = allowed.count { it.id in savedIds }
    val active = allowed.count { it.id in progress }
    val done = saved == allowed.size
    Column(modifier.animateContentSize()) {
        SecondaryButton(
            text = when {
                done -> "Downloaded"
                active > 0 -> "Downloading $saved/${allowed.size}"
                saved > 0 -> "Download ${allowed.size - saved} more"
                else -> "Download"
            },
            onClick = { if (!done && active == 0) downloadAll(container, toast, tracks) },
            icon = if (done) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
            enabled = !done,
        )
        AnimatedVisibility(active > 0) {
            val fraction by animateFloatAsState(
                (saved + allowed.filter { it.id in progress }.sumOf { (progress[it.id] ?: 0f).toDouble() }.toFloat()) / allowed.size,
                tween(150), label = "dlAll",
            )
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).clip(TuneShapes.pill),
                color = TuneColors.Navy,
                trackColor = TuneColors.SurfaceDim,
            )
        }
    }
}

// ---------------------------------------------------------------- collection header

/** Back arrow row drawn over a coloured header band (light or dark tint). */
@Composable
internal fun BandTopBar(tint: Color, actions: @Composable () -> Unit = {}) {
    val navigator = LocalNavigator.current
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TuneIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = { navigator.pop() }, tint = tint)
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/**
 * Header band for Liked / Downloads: an icon tile, an eyebrow, a title and a summary line, on
 * a navy (or [band]) background, with the status bar and back arrow inside the band.
 */
@Composable
internal fun IconHeroHeader(
    icon: ImageVector,
    eyebrow: String,
    title: String,
    subtitle: String,
    band: Color = TuneColors.Teal,
    actions: @Composable () -> Unit = {},
) {
    // While the navy band is on screen (composed in the list), the status-bar icons are light.
    com.tunemate.app.ui.LightStatusBarIcons()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
            .background(band)
            .padding(bottom = 24.dp)
    ) {
        BandTopBar(TuneColors.OnNavy, actions)
        Row(Modifier.padding(horizontal = Spacing.gutter), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(96.dp).clip(TuneShapes.md).background(TuneColors.OnNavy.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = TuneColors.OnNavy, modifier = Modifier.size(52.dp)) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(eyebrow.uppercase(), style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavyMuted)
                Text(title, style = MaterialTheme.typography.headlineMedium, color = TuneColors.OnNavy, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavyMuted, maxLines = 2)
            }
        }
    }
}

/** Shows an ApiException from a mutation as a toast with a retry action when it makes sense. */
internal fun ToastController.showError(e: ApiException, retry: (() -> Unit)? = null) {
    if (retry != null && (e.isWaking || e.isOffline || e.status >= 500)) showAction(e.message, "Try again", retry)
    else show(e.message, ToastKind.Warn)
}
