package com.saitawngpha.tinyasr

import android.Manifest
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.log10
import kotlin.math.sqrt

/** A piece of microphone audio, already 16 kHz mono, and how loud it was (0..1). */
class AudioChunk(val samples: FloatArray, val level: Double)

/**
 * The microphone as a flow of 16 kHz mono chunks (~100 ms each). Collecting starts recording; cancelling the
 * collection stops it. The app declares RECORD_AUDIO and asks for it at run time first.
 */
object MicrophoneCapture {
    private val RATES = intArrayOf(TINYASR_SAMPLE_RATE, 48_000, 44_100)

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun chunks(source: Int = MediaRecorder.AudioSource.VOICE_RECOGNITION): Flow<AudioChunk> = callbackFlow {
        val record = open(source)
        val resampler = Resampler(record.sampleRate)
        val frame = FloatArray(record.sampleRate / 10)
        try {
            record.startRecording()
        } catch (e: IllegalStateException) {
            record.release()
            throw TinyAsrException.MicrophoneUnavailable("can't start: ${e.message}")
        }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            record.release()
            throw TinyAsrException.MicrophoneUnavailable("the microphone is in use")
        }
        val reader = launch(Dispatchers.IO) {
            while (isActive) {
                val read = record.read(frame, 0, frame.size, AudioRecord.READ_BLOCKING)
                if (read < 0) { close(TinyAsrException.MicrophoneUnavailable("read failed: $read")); break }
                if (read == 0) continue
                val samples = resampler.process(frame, 0, read)
                if (samples.isNotEmpty()) trySend(AudioChunk(samples, level(samples)))
            }
        }
        awaitClose {
            reader.cancel()
            runCatching { record.stop() }
            record.release()
        }
    }.flowOn(Dispatchers.IO)

    @SuppressLint("MissingPermission") // chunks() requires it
    private fun open(source: Int): AudioRecord {
        for (rate in RATES) {
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            if (min <= 0) continue
            val record = try {
                AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, rate / 2 * 4))
            } catch (_: Exception) {
                continue
            }
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
        }
        throw TinyAsrException.MicrophoneUnavailable("no supported recording format (missing RECORD_AUDIO?)")
    }

    /** RMS as 0..1 on a -50..0 dB scale, for a level meter. */
    fun level(samples: FloatArray): Double {
        if (samples.isEmpty()) return 0.0
        var sum = 0.0
        for (s in samples) sum += s * s
        val db = 20 * log10(sqrt(sum / samples.size) + 1e-9)
        return ((db + 50) / 50).coerceIn(0.0, 1.0)
    }
}
