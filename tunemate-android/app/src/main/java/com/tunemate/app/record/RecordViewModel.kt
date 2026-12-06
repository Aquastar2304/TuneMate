package com.tunemate.app.record

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.RecordingIn
import com.tunemate.app.core.net.RecordingOut
import com.tunemate.app.core.net.RecordingsOut
import com.tunemate.app.core.net.TuneJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

/** Where the Record flow is (web Record.jsx phases). */
enum class RecordPhase { Loading, Idle, Starting, Countdown, Recording, Paused, Processing, Review, Saving, Saved, Error }

data class RecordProblem(val code: String, val title: String, val body: String, val retry: Boolean = false)

/** Server limits, with the web's fallbacks (10 min, 16 MB per file, 100 MB in all). */
data class RecordLimits(
    val maxMinutes: Int = 10,
    val maxFileBytes: Long = 16L * 1024 * 1024,
    val quotaBytes: Long = 100L * 1024 * 1024,
    val usedBytes: Long = 0,
)

data class RecordUiState(
    val phase: RecordPhase = RecordPhase.Loading,
    val problem: RecordProblem? = null,
    val notice: String? = null,
    val count: Int = 0,
    val stage: String = "Preparing",
    val progress: Float = 0f,
    val draft: DraftMeta? = null,
    val title: String = "",
    val version: String = RecordDrafts.VERSION_CLEANED,
    val saveProgress: Float = 0f,
    val saveError: String? = null,
    val savedTitle: String? = null,
    val savedNote: String? = null,
    val limits: RecordLimits = RecordLimits(),
    val savedCount: Int? = null,
    val countdownOn: Boolean = true,
    /** A recording just finished processing: the Record screen opens the review once. */
    val reviewReady: Boolean = false,
) {
    val live: Boolean get() = phase == RecordPhase.Recording || phase == RecordPhase.Paused
    val hasReviewableDraft: Boolean get() = draft?.isProcessed == true && (phase == RecordPhase.Review || phase == RecordPhase.Saving)
}

/** True while a recording is running anywhere (the nav bar's Record icon turns red). */
object RecordingStatus {
    internal val mutableLive = MutableStateFlow(false)
    val live: StateFlow<Boolean> = mutableLive.asStateFlow()
}

/**
 * The whole Record flow for one signed-in user: microphone, countdown, the draft on disk,
 * processing, review state and saving. Scoped to the activity (shared by RecordScreen and
 * RecordReviewScreen, keyed by user id) so processing and uploads continue while the listener
 * moves around the app. Nothing is uploaded before Save.
 */
class RecordViewModel(private val container: AppContainer, userId: Long) : ViewModel() {

    private val drafts = RecordDrafts(container.app.filesDir, userId)
    private val api get() = container.api

    /** Every draft-file operation runs here, one at a time and in order (no clear/begin races). */
    private val io = Dispatchers.IO.limitedParallelism(1)

    private val _state = MutableStateFlow(RecordUiState())
    val state: StateFlow<RecordUiState> = _state.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val _levels = MutableStateFlow(FloatArray(0))
    val levels: StateFlow<FloatArray> = _levels.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** One-off confirmations for a toast ("Saved to Recorded Songs"). */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var recorder: MicRecorder? = null
    private var startJob: Job? = null
    private var tickerJob: Job? = null
    private var processJob: Job? = null
    private var saveJob: Job? = null

    private val lifecycleObserver = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_STOP) pauseFor("hidden")
    }

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(lifecycleObserver)
        viewModelScope.launch {
            container.settings.countdown.collect { on -> _state.update { it.copy(countdownOn = on) } }
        }
        viewModelScope.launch { _state.collect { RecordingStatus.mutableLive.value = it.live } }
        load()
    }

    // ------------------------------------------------------------------ loading

    private fun load() {
        viewModelScope.launch { refreshLimits() }
        viewModelScope.launch {
            val found = withContext(io) { drafts.load() }
            when {
                found == null -> _state.update { it.copy(phase = RecordPhase.Idle) }
                found.isProcessed && withContext(io) { drafts.originalFile.exists() } -> {
                    val fixed = if (found.hasCleaned && !withContext(io) { drafts.cleanedFile.exists() }) {
                        found.copy(hasCleaned = false, preferred = RecordDrafts.VERSION_ORIGINAL)
                    } else found
                    _state.update {
                        it.copy(
                            phase = RecordPhase.Review, draft = fixed, title = fixed.title ?: RecordDrafts.defaultTitle(fixed.recordedAt),
                            version = fixed.preferred, notice = "Your last recording wasn't saved yet. Here it is.",
                        )
                    }
                }
                !found.isProcessed && withContext(io) { drafts.rawDurationMs(found) } >= 1000 -> {
                    val raw = found.copy(stage = RecordDrafts.STAGE_RAW, durationMs = drafts.rawDurationMs(found))
                    saveDraftQuietly(raw)
                    _state.update { it.copy(notice = "Finishing the recording you made earlier.") }
                    process(raw)
                }
                else -> {
                    withContext(io) { drafts.clear() }
                    _state.update { it.copy(phase = RecordPhase.Idle) }
                }
            }
        }
    }

    /** Re-reads limits and the saved count (Recorded Songs · N). Returns the server answer or null. */
    suspend fun refreshLimits(): RecordingsOut? {
        val body = try {
            api.recordings()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        _state.update {
            it.copy(
                limits = RecordLimits(
                    maxMinutes = body.maxMinutes.takeIf { m -> m > 0 } ?: 10,
                    maxFileBytes = body.maxFileBytes.takeIf { b -> b > 0 } ?: RecordLimits().maxFileBytes,
                    quotaBytes = body.quotaBytes.takeIf { b -> b > 0 } ?: RecordLimits().quotaBytes,
                    usedBytes = body.usedBytes,
                ),
                savedCount = body.items.size,
            )
        }
        return body
    }

    fun refreshSavedCount() {
        viewModelScope.launch { refreshLimits() }
    }

    fun setCountdown(on: Boolean) {
        _state.update { it.copy(countdownOn = on) }
        viewModelScope.launch { container.settings.setCountdown(on) }
    }

    // ------------------------------------------------------------------ recording

    /** Microphone permission was refused. */
    fun permissionDenied() {
        _state.update { it.copy(phase = RecordPhase.Error, problem = micProblem("denied"), notice = null) }
    }

    /** Starts a new recording (permission already granted). Replaces an unsaved draft. */
    fun start() {
        val s = _state.value
        if (s.live || s.phase == RecordPhase.Starting || s.phase == RecordPhase.Countdown ||
            s.phase == RecordPhase.Processing || s.phase == RecordPhase.Saving
        ) return
        // Don't record TuneMate itself.
        if (container.player.state.value.isPlaying) container.player.pause()
        _state.update { it.copy(phase = RecordPhase.Starting, problem = null, notice = null, savedTitle = null, savedNote = null, saveError = null) }
        startJob = viewModelScope.launch {
            val mic = MicRecorder(
                container.app, drafts.rawFile, maxMs = _state.value.limits.maxMinutes * 60_000L,
                onInterrupt = ::onInterrupt, onLimit = ::onLimit,
            )
            try {
                withContext(io) { mic.open() }
            } catch (e: MicException) {
                _state.update { it.copy(phase = RecordPhase.Error, problem = micProblem(e.code)) }
                return@launch
            } catch (e: CancellationException) {
                mic.discard()
                throw e
            }
            recorder = mic
            if (_state.value.countdownOn) {
                _state.update { it.copy(phase = RecordPhase.Countdown) }
                for (n in 3 downTo 1) {
                    _state.update { it.copy(count = n) }
                    delay(1000)
                }
            }
            begin(mic)
        }
    }

    private suspend fun begin(mic: MicRecorder) {
        try {
            withContext(io) {
                drafts.begin(OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS), MicRecorder.SAMPLE_RATE)
                mic.start(append = false)
            }
        } catch (e: MicException) {
            mic.discard()
            recorder = null
            withContext(io) { drafts.clear() }
            _state.update { it.copy(phase = RecordPhase.Error, problem = micProblem(e.code), draft = null) }
            return
        } catch (e: java.io.IOException) {
            // Disk full / unwritable draft: release the microphone and say so instead of crashing.
            mic.discard()
            recorder = null
            withContext(io) { runCatching { drafts.clear() } }
            _state.update { it.copy(phase = RecordPhase.Error, problem = STORAGE_PROBLEM, draft = null) }
            return
        }
        _elapsedMs.value = 0
        _state.update { it.copy(phase = RecordPhase.Recording, draft = null, notice = null, reviewReady = false) }
        startTicker()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                recorder?.let { r ->
                    _elapsedMs.value = r.elapsedMs
                    _levels.value = r.levels.value
                }
                delay(33)
            }
        }
    }

    /** Back or Cancel during the countdown (or while waiting for the microphone). */
    fun cancelCountdown() {
        val phase = _state.value.phase
        if (phase != RecordPhase.Countdown && phase != RecordPhase.Starting) return
        startJob?.cancel()
        startJob = null
        recorder?.discard()
        recorder = null
        restoreAfterCancel()
    }

    private fun restoreAfterCancel() {
        viewModelScope.launch {
            val found = withContext(io) { drafts.load() }
            _state.update {
                if (found?.isProcessed == true) it.copy(phase = RecordPhase.Review, draft = found)
                else it.copy(phase = RecordPhase.Idle)
            }
        }
    }

    fun pauseOrResume() {
        val r = recorder ?: return
        when (_state.value.phase) {
            RecordPhase.Recording -> {
                r.pause()
                _state.update { it.copy(phase = RecordPhase.Paused) }
            }
            RecordPhase.Paused -> {
                r.resume()
                _state.update { it.copy(phase = RecordPhase.Recording, notice = null) }
            }
            else -> Unit
        }
    }

    /** Pauses because the app went to the background ("hidden") or the mic was taken ("muted"). */
    fun pauseFor(reason: String) {
        if (_state.value.phase != RecordPhase.Recording) return
        recorder?.pause()
        _state.update {
            it.copy(
                phase = RecordPhase.Paused,
                notice = if (reason == "hidden") "Paused because TuneMate went to the background. Resume when you're ready."
                else "Paused because a call or another app took the microphone.",
            )
        }
    }

    private fun onInterrupt(reason: String) {
        if (reason == "muted") pauseFor("muted")
        else finish("The microphone stopped, so the recording ended. What was recorded is kept.")
    }

    private fun onLimit() {
        val minutes = _state.value.limits.maxMinutes
        finish("Recordings can be up to $minutes minutes, so it stopped there.")
    }

    /** The screen is going away: stop and keep a live recording, cancel a countdown. */
    fun leaveScreen() {
        when (_state.value.phase) {
            RecordPhase.Recording, RecordPhase.Paused -> finish(null)
            RecordPhase.Countdown, RecordPhase.Starting -> cancelCountdown()
            else -> Unit
        }
    }

    /** Stop and keep (Stop button, Back while recording, the time limit). */
    fun finish(why: String?) {
        if (!_state.value.live) return
        val mic = recorder ?: return
        recorder = null
        tickerJob?.cancel()
        _levels.value = FloatArray(0)
        _state.update { it.copy(phase = RecordPhase.Processing, notice = why, stage = "Preparing", progress = 0f) }
        viewModelScope.launch {
            val durationMs = withContext(io) { mic.stop() }
            _elapsedMs.value = durationMs
            val meta = withContext(io) { drafts.load() }
            if (meta == null || durationMs < 1000) {
                withContext(io) { drafts.clear() }
                _state.update {
                    it.copy(phase = RecordPhase.Error, problem = RecordProblem("short", "That was too short", "Record at least a second of music."))
                }
                return@launch
            }
            val raw = meta.copy(stage = RecordDrafts.STAGE_RAW, durationMs = durationMs)
            saveDraftQuietly(raw)
            process(raw)
        }
    }

    /** Discard while recording, or Delete / Re-record on the review (each after a Confirm). */
    fun discard() {
        startJob?.cancel()
        tickerJob?.cancel()
        processJob?.cancel()
        recorder?.discard()
        recorder = null
        _levels.value = FloatArray(0)
        _elapsedMs.value = 0
        _state.update {
            it.copy(
                phase = RecordPhase.Idle, draft = null, notice = null, saveError = null, problem = null,
                reviewReady = false, title = "",
            )
        }
        viewModelScope.launch(io) { drafts.clear() }
    }

    // ------------------------------------------------------------------ processing

    private fun process(raw: DraftMeta) {
        processJob?.cancel()
        _state.update { it.copy(phase = RecordPhase.Processing, stage = "Preparing", progress = 0f, problem = null) }
        processJob = viewModelScope.launch(Dispatchers.Default) {
            val job = coroutineContext.job
            var lastPublished = -1
            try {
                val maxBytes = _state.value.limits.maxFileBytes
                val done = RecordProcessor.process(
                    drafts, raw, maxBytes,
                    onProgress = { stage, p ->
                        val pct = (p * 200).toInt()
                        if (pct != lastPublished || stage != _state.value.stage) {
                            lastPublished = pct
                            _state.update { it.copy(stage = stage, progress = p.toFloat().coerceIn(0f, 1f)) }
                        }
                    },
                    checkCancelled = { if (!job.isActive) throw CancellationException("cancelled") },
                )
                _state.update {
                    it.copy(
                        phase = RecordPhase.Review, draft = done, title = done.title ?: RecordDrafts.defaultTitle(done.recordedAt),
                        version = done.preferred, reviewReady = true, saveError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProcessException) {
                when (e.code) {
                    "silent" -> {
                        drafts.clear()
                        _state.update {
                            it.copy(
                                phase = RecordPhase.Error,
                                problem = RecordProblem("silent", "We couldn't hear anything", "The recording was silent. Hold the phone closer to the music and try again."),
                            )
                        }
                    }
                    "short", "too-big" -> {
                        drafts.clear()
                        _state.update {
                            it.copy(
                                phase = RecordPhase.Error,
                                problem = RecordProblem(e.code, if (e.code == "short") "That was too short" else "That recording is too long", e.message ?: ""),
                            )
                        }
                    }
                    else -> _state.update {
                        it.copy(phase = RecordPhase.Error, problem = RecordProblem(e.code, "Cleaning didn't work", e.message ?: "Something went wrong while cleaning the recording.", retry = true))
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(phase = RecordPhase.Error, problem = RecordProblem("process", "Cleaning didn't work", "Something went wrong while cleaning the recording.", retry = true))
                }
            } catch (e: OutOfMemoryError) {
                _state.update {
                    it.copy(phase = RecordPhase.Error, problem = RecordProblem("process", "Cleaning didn't work", "This phone ran out of memory while cleaning. Try a shorter recording.", retry = true))
                }
            }
        }
    }

    /** "Try cleaning again" after a processing error. */
    fun retryCleaning() {
        viewModelScope.launch {
            val found = withContext(io) { drafts.load() }
            if (found != null && !found.isProcessed && withContext(io) { drafts.rawFile.exists() }) {
                process(found.copy(stage = RecordDrafts.STAGE_RAW))
            } else {
                _state.update { it.copy(phase = RecordPhase.Idle, problem = null) }
            }
        }
    }

    // ------------------------------------------------------------------ review

    fun consumeReviewReady() = _state.update { it.copy(reviewReady = false) }

    fun setTitle(value: String) = _state.update { it.copy(title = value.take(120)) }

    fun setVersion(version: String) {
        val d = _state.value.draft ?: return
        if (d.has(version)) _state.update { it.copy(version = version) }
    }

    fun draftFile(version: String) = drafts.file(version)

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** After "Saved": back to a fresh start. */
    fun recordAnother() = _state.update {
        it.copy(phase = RecordPhase.Idle, savedTitle = null, savedNote = null, notice = null, problem = null)
    }

    /** Uploads the draft: quota check, metadata, then each version with progress; rollback on failure. */
    fun save() {
        val s = _state.value
        val d = s.draft ?: return
        if (s.phase != RecordPhase.Review || !d.isProcessed) return
        val name = s.title.trim().ifEmpty { d.title ?: RecordDrafts.defaultTitle(d.recordedAt) }.take(120)
        _state.update { it.copy(phase = RecordPhase.Saving, saveProgress = 0f, saveError = null, title = name) }
        saveJob = viewModelScope.launch {
            val usage = refreshLimits()
            val limits = _state.value.limits
            val room = (usage?.quotaBytes?.takeIf { it > 0 } ?: limits.quotaBytes) - (usage?.usedBytes ?: limits.usedBytes)
            val preferred = if (d.has(s.version)) s.version else d.preferred
            var versions = listOf(RecordDrafts.VERSION_ORIGINAL, RecordDrafts.VERSION_CLEANED).filter { d.has(it) }
            fun size(list: List<String>) = list.sumOf { drafts.file(it).length() }
            var note: String? = null
            if (size(versions) > room) {
                if (drafts.file(preferred).length() <= room) {
                    versions = listOf(preferred)
                    note = "Only the $preferred version fit in your storage, so the other wasn't saved."
                } else {
                    _state.update {
                        it.copy(phase = RecordPhase.Review, saveError = "Your recordings storage is full. Delete a recording in Recorded Songs to make room.")
                    }
                    return@launch
                }
            }
            var created: RecordingOut? = null
            try {
                val processing: JsonObject = d.report?.let { r ->
                    TuneJson.encodeToJsonElement(CleanReport.serializer(), r.copy(originalDurationMs = d.durationMs)).jsonObject
                } ?: JsonObject(emptyMap())
                val made = api.createRecording(
                    RecordingIn(
                        title = name,
                        durationMs = d.durationOf(preferred).coerceAtLeast(500),
                        recordedAt = d.recordedAt,
                        preferred = preferred,
                        processing = processing,
                        peaks = d.peaks(preferred),
                    ),
                )
                created = made
                val total = size(versions).coerceAtLeast(1)
                var done = 0L
                for (v in versions) {
                    val file = drafts.file(v)
                    val bytes = file.length()
                    api.uploadRecordingFile(made.id, v, file, AacEncoder.MIME_TYPE) { sent, _ ->
                        val p = ((done + sent).toFloat() / total).coerceIn(0f, 1f)
                        _state.update { it.copy(saveProgress = p) }
                    }
                    done += bytes
                }
                withContext(io) { drafts.clear() }
                _state.update {
                    it.copy(
                        phase = RecordPhase.Saved, draft = null, savedTitle = name, savedNote = note, saveProgress = 1f,
                        notice = null, reviewReady = false,
                    )
                }
                _messages.tryEmit("Saved to Recorded Songs")
                refreshLimits()
            } catch (e: CancellationException) {
                created?.let { rollback(it.id) }
                throw e
            } catch (e: Exception) {
                // No half-saved recording left behind; the draft stays for another try.
                created?.let { rollback(it.id) }
                val why = (e as? ApiException)?.message ?: "Saving failed."
                _state.update {
                    it.copy(phase = RecordPhase.Review, saveError = "$why Your recording is still here, so you can try again.")
                }
            }
        }
    }

    private fun rollback(id: Long) {
        container.appScope.launch(NonCancellable) {
            runCatching { api.deleteRecording(id) }
        }
    }

    override fun onCleared() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(lifecycleObserver)
        // The activity is going away for good: keep what was recorded (processed next time).
        recorder?.let { mic ->
            val ms = mic.stop()
            runCatching {
                drafts.load()?.let { meta ->
                    if (ms >= 1000) drafts.save(meta.copy(stage = RecordDrafts.STAGE_RAW, durationMs = ms)) else drafts.clear()
                }
            }
        }
        recorder = null
        RecordingStatus.mutableLive.value = false
        super.onCleared()
    }

    /** Updates the crash-recovery metadata; a disk error only costs recovery, never the recording in hand. */
    private suspend fun saveDraftQuietly(meta: DraftMeta) {
        withContext(io) {
            try {
                drafts.save(meta)
            } catch (_: java.io.IOException) {
            }
        }
    }

    companion object {
        val STORAGE_PROBLEM = RecordProblem(
            "storage", "Your phone is out of space",
            "TuneMate couldn't save the recording. Free up some space, then try again.", retry = true,
        )

        fun micProblem(code: String): RecordProblem = when (code) {
            "denied" -> RecordProblem(
                code, "Microphone access is off",
                "TuneMate needs the microphone to record. Allow it in Settings › Apps › TuneMate › Permissions, then try again.",
            )
            "no-mic" -> RecordProblem(code, "No microphone found", "This device has no microphone TuneMate can use.")
            "busy" -> RecordProblem(code, "The microphone is busy", "Another app or a call is using it. Finish that, then try again.")
            "unsupported" -> RecordProblem(code, "Recording isn't available here", "This phone can't record audio the way TuneMate needs.")
            else -> RecordProblem("failed", "The microphone didn't start", "Try again in a moment.")
        }
    }
}
