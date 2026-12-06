package com.tunemate.app.record

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** A microphone problem the screen explains. code: denied | no-mic | busy | unsupported | failed */
class MicException(val code: String, message: String) : Exception(message)

/**
 * The microphone side of Record (web record/recorder.js), with AudioRecord:
 *
 * - 48 kHz mono 16-bit PCM, streamed to [pcmFile] as it arrives (flushed about every second), so
 *   killing the app mid-recording keeps what was captured.
 * - The phone's voice processing is avoided: the UNPROCESSED source when the phone supports it,
 *   otherwise VOICE_RECOGNITION (no AGC or noise suppression by the CDD), and any AGC / noise
 *   suppressor / echo canceller effect on the session is switched off.
 * - Pausing stops the AudioRecord (the microphone indicator goes off) and resuming starts it again;
 *   the file simply continues.
 * - Another app or a call silencing the microphone (Android 10+) is reported as "muted"; the
 *   microphone failing is reported as "ended". It never records in the background: the owner
 *   pauses it when the app goes to the background.
 *
 * Callbacks ([onInterrupt], [onLimit]) arrive on the main thread.
 */
class MicRecorder(
    context: Context,
    private val pcmFile: File,
    private val maxMs: Long,
    private val onInterrupt: (reason: String) -> Unit,
    private val onLimit: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var record: AudioRecord? = null
    private val effects = mutableListOf<android.media.audiofx.AudioEffect>()
    private var thread: Thread? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null

    @Volatile private var wantPaused = false
    @Volatile private var stopRequested = false
    @Volatile private var samplesWritten = 0L
    @Volatile private var limitFired = false

    private val _levels = MutableStateFlow(FloatArray(0))
    /** Recent input levels (0..1), newest last, about 47 per second. */
    val levels: StateFlow<FloatArray> = _levels.asStateFlow()

    val elapsedMs: Long get() = samplesWritten * 1000L / SAMPLE_RATE
    val isPaused: Boolean get() = wantPaused

    /** Opens the microphone (permission must already be granted). Throws [MicException]. */
    @SuppressLint("MissingPermission")
    fun open() {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw MicException("denied", "Microphone access was blocked")
        }
        if (!appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) {
            throw MicException("no-mic", "No microphone was found")
        }
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) throw MicException("unsupported", "This phone can't record at 48 kHz")
        val bufferBytes = max(minBuffer * 2, CHUNK_FRAMES * 2 * 4)
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val unprocessed = audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val source = if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val r = try {
            AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes)
        } catch (e: SecurityException) {
            throw MicException("denied", "Microphone access was blocked")
        } catch (e: IllegalArgumentException) {
            throw MicException("unsupported", "This phone can't record at 48 kHz")
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            throw MicException("busy", "The microphone is being used by something else, like a call")
        }
        record = r
        disableEffects(r.audioSessionId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) watchSilencing(audio, r.audioSessionId)
    }

    /** Starts capturing into [pcmFile] (appending when [append]). Throws [MicException] if the mic won't start. */
    fun start(append: Boolean = false) {
        val r = record ?: throw MicException("failed", "The microphone couldn't be started")
        try {
            r.startRecording()
        } catch (e: IllegalStateException) {
            throw MicException("failed", "The microphone couldn't be started")
        }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            throw MicException("busy", "The microphone is being used by something else, like a call")
        }
        if (append) samplesWritten = pcmFile.length() / 2
        stopRequested = false
        wantPaused = false
        val t = Thread({ loop(r, append) }, "tunemate-record")
        t.priority = Thread.MAX_PRIORITY
        thread = t
        t.start()
    }

    fun pause() { wantPaused = true }

    fun resume() { wantPaused = false }

    /** Stops, flushes the file and releases the microphone. Blocks until the capture thread ends. Returns the captured duration. */
    fun stop(): Long {
        stopRequested = true
        wantPaused = false
        thread?.let { runCatching { it.join(2_000) } }
        thread = null
        release()
        return elapsedMs
    }

    /** Releases the microphone without keeping anything (the caller deletes the file). */
    fun discard() {
        stopRequested = true
        thread?.let { runCatching { it.join(2_000) } }
        thread = null
        release()
    }

    private fun loop(r: AudioRecord, append: Boolean) {
        val buffer = ShortArray(CHUNK_FRAMES)
        val bytes = ByteArray(CHUNK_FRAMES * 2)
        val recent = FloatArray(LEVEL_HISTORY)
        var recentCount = 0
        var sinceFlush = 0L
        var active = true
        try {
            val out = BufferedOutputStream(FileOutputStream(pcmFile, append), 64 * 1024)
            try {
                while (!stopRequested) {
                    if (wantPaused) {
                        if (active) {
                            runCatching { r.stop() }
                            active = false
                            out.flush()
                            publishLevel(recent, recentCount, 0f).also { recentCount = it }
                        }
                        Thread.sleep(40)
                        continue
                    }
                    if (!active) {
                        try {
                            r.startRecording()
                        } catch (_: IllegalStateException) {
                            main.post { onInterrupt("ended") }
                            break
                        }
                        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                            main.post { onInterrupt("muted") }
                            wantPaused = true
                            continue
                        }
                        active = true
                    }
                    val read = r.read(buffer, 0, buffer.size)
                    if (read < 0) {
                        main.post { onInterrupt("ended") }
                        break
                    }
                    if (read == 0) continue
                    var sum = 0.0
                    for (i in 0 until read) {
                        val s = buffer[i].toInt()
                        bytes[2 * i] = (s and 0xFF).toByte()
                        bytes[2 * i + 1] = ((s shr 8) and 0xFF).toByte()
                        val v = s / 32768.0
                        sum += v * v
                    }
                    out.write(bytes, 0, read * 2)
                    samplesWritten += read
                    sinceFlush += read
                    if (sinceFlush >= SAMPLE_RATE) { out.flush(); sinceFlush = 0 }
                    // -54 dBFS (a quiet room) to -6 dBFS (loud), curved so the beat shows.
                    val dbfs = 10 * log10(sum / read + 1e-12)
                    val level = min(1.0, max(0.0, (dbfs + 54) / 48)).pow(1.6).toFloat()
                    recentCount = publishLevel(recent, recentCount, level)
                    if (!limitFired && elapsedMs >= maxMs) {
                        limitFired = true
                        out.flush()
                        main.post { onLimit() }
                        // Keep nothing beyond the limit.
                        while (!stopRequested) Thread.sleep(20)
                    }
                }
            } finally {
                runCatching { out.flush() }
                runCatching { out.close() }
            }
        } catch (_: InterruptedException) {
            // stopping
        } catch (_: java.io.IOException) {
            main.post { onInterrupt("error") }
        }
        runCatching { if (active) r.stop() }
    }

    private fun publishLevel(recent: FloatArray, count: Int, level: Float): Int {
        val n: Int
        if (count < recent.size) {
            recent[count] = level
            n = count + 1
        } else {
            System.arraycopy(recent, 1, recent, 0, recent.size - 1)
            recent[recent.size - 1] = level
            n = count
        }
        _levels.value = recent.copyOf(n)
        return n
    }

    private fun disableEffects(session: Int) {
        runCatching { if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(session)?.let { it.setEnabled(false); effects += it } }
        runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(session)?.let { it.setEnabled(false); effects += it } }
        runCatching { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(session)?.let { it.setEnabled(false); effects += it } }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun watchSilencing(audio: AudioManager, session: Int) {
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                val mine = configs.firstOrNull { it.clientAudioSessionId == session } ?: return
                if (mine.isClientSilenced && !wantPaused && !stopRequested) onInterrupt("muted")
            }
        }
        audio.registerAudioRecordingCallback(callback, main)
        recordingCallback = callback
    }

    private fun release() {
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        recordingCallback?.let { runCatching { audio.unregisterAudioRecordingCallback(it) } }
        recordingCallback = null
        effects.forEach { runCatching { it.release() } }
        effects.clear()
        record?.let { r ->
            runCatching { if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) r.stop() }
            runCatching { r.release() }
        }
        record = null
        _levels.value = FloatArray(0)
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        private const val CHUNK_FRAMES = 1024
        private const val LEVEL_HISTORY = 160
    }
}
