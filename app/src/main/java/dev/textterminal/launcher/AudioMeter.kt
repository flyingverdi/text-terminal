package dev.textterminal.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import dev.textterminal.core.AudioAnalyser
import dev.textterminal.core.ScopeState
import dev.textterminal.core.Weighting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Listens to the microphone for Audio Scope and folds each block of samples
 * into a [ScopeState]. Only records between [start] and [stop], which the
 * screen calls as it becomes visible and hidden. Nothing is saved or sent.
 */
class AudioMeter(private val context: Context) {
    private val prefs = context.getSharedPreferences("audio_scope", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        ScopeState(
            calibration = prefs.getInt(KEY_CALIBRATION, ScopeState.DEFAULT_CALIBRATION),
            weighting = if (prefs.getString(KEY_WEIGHTING, "A") == "Z") Weighting.Z else Weighting.A,
        ),
    )
    val state: StateFlow<ScopeState> = _state

    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _state.update { it.copy(problem = PROBLEM_PERMISSION) }
            return
        }
        running = true
        thread = Thread({ listen() }, "audio-scope").apply { start() }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    fun toggleHold() = _state.update { it.copy(held = !it.held) }

    fun reset() = _state.update { it.reset() }

    fun toggleWeighting() {
        _state.update { it.toggleWeighting() }
        prefs.edit().putString(KEY_WEIGHTING, _state.value.weighting.name).apply()
    }

    fun calibrate(stepDb: Int) {
        _state.update { it.calibrate(stepDb) }
        prefs.edit().putInt(KEY_CALIBRATION, _state.value.calibration).apply()
    }

    private fun problem(text: String) = _state.update { it.copy(problem = text) }

    /** Unprocessed audio has no gain control or noise suppression, so levels are truer; not every phone has it. */
    private fun source(): Int {
        val audio = context.getSystemService(AudioManager::class.java)
        return if (audio?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
            MediaRecorder.AudioSource.UNPROCESSED
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
    }

    @SuppressLint("MissingPermission") // Checked in start().
    private fun listen() {
        val minBuffer = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = try {
            AudioRecord(source(), RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, SIZE * 4))
        } catch (e: Exception) {
            null
        }
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            problem(PROBLEM_NO_MIC)
            running = false
            return
        }
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                problem(PROBLEM_BUSY)
                return
            }
            val analyser = AudioAnalyser(RATE, SIZE)
            val window = ShortArray(SIZE)
            val hop = ShortArray(HOP)
            var silentReads = 0
            while (running) {
                var got = 0
                while (got < HOP && running) {
                    val n = record.read(hop, got, HOP - got)
                    if (n < 0) {
                        problem(PROBLEM_NO_MIC)
                        return
                    }
                    got += n
                }
                if (!running) break
                // Overlapping windows: twice as many updates as whole blocks would give.
                System.arraycopy(window, HOP, window, 0, SIZE - HOP)
                System.arraycopy(hop, 0, window, SIZE - HOP, HOP)
                val reading = analyser.analyse(window)
                // Android feeds pure zeros while another app holds the mic or the mic is blocked.
                silentReads = if (reading.dbZ <= AudioAnalyser.SILENCE) silentReads + 1 else 0
                _state.update {
                    val next = it.next(reading, SystemClock.elapsedRealtime())
                    if (silentReads > SILENT_LIMIT) next.copy(problem = PROBLEM_SILENT) else next
                }
            }
        } catch (e: IllegalStateException) {
            problem(PROBLEM_BUSY)
        } finally {
            try {
                record.stop()
            } catch (e: IllegalStateException) {
                // Never started.
            }
            record.release()
        }
    }

    companion object {
        const val RATE = 48000

        /** 4096 samples: about 12 Hz per bin at 48 kHz. */
        const val SIZE = 4096
        const val HOP = SIZE / 2
        private const val SILENT_LIMIT = 25

        const val PROBLEM_PERMISSION = "tap to allow mic access"
        const val PROBLEM_NO_MIC = "mic not available"
        const val PROBLEM_BUSY = "mic in use by another app"
        const val PROBLEM_SILENT = "mic silent: muted or busy?"

        private const val KEY_CALIBRATION = "calibration"
        private const val KEY_WEIGHTING = "weighting"
    }
}
