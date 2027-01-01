package com.saitawngpha.tinyasr

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.Closeable
import java.io.File
import java.nio.ByteOrder

/**
 * Reads an audio file (anything Android decodes: wav, m4a/aac, mp3, ogg/opus, flac, the audio of an mp4…) as
 * 16 kHz mono float samples, the format tinyasr takes, a few seconds at a time. Not thread-safe; [close] it after.
 */
class AudioFileReader private constructor(private val extractor: MediaExtractor) : Closeable {
    /** Opens a file on disk. */
    constructor(file: File) : this(open { it.setDataSource(file.path) })

    /** Opens a content:// or file:// Uri, e.g. from the system file picker. */
    constructor(context: Context, uri: Uri) : this(open { it.setDataSource(context, uri, null) })

    private val codec: MediaCodec
    private val durationUs: Long
    private var sampleRate: Int
    private var channels: Int
    private var floatPcm = false
    private var resampler: Resampler
    private var inputDone = false
    private var outputDone = false
    private var finished = false
    private val info = MediaCodec.BufferInfo()

    /** 0..1 of the file read so far. */
    var progress = 0.0
        private set

    /** Seconds of audio in the file (0 when the file doesn't say). */
    val duration: Double get() = durationUs / 1_000_000.0

    init {
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: run { extractor.release(); throw TinyAsrException.UnreadableAudio("no audio track") }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        resampler = Resampler(sampleRate)
        codec = try {
            MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).apply {
                configure(format, null, null, 0)
                start()
            }
        } catch (e: Exception) {
            extractor.release()
            throw TinyAsrException.UnreadableAudio("no decoder: ${e.message}")
        }
    }

    /** The next few seconds of audio, or null at the end of the file. */
    fun nextChunk(seconds: Double = 4.0): FloatArray? {
        if (finished) return null
        val wanted = (seconds * TINYASR_SAMPLE_RATE).toInt()
        val out = FloatArrayBuilder(wanted + 4096)
        try {
            while (out.size < wanted && !outputDone) {
                feedInput()
                drainOutput(out)
            }
        } catch (e: IllegalStateException) {
            throw TinyAsrException.UnreadableAudio("decoding failed: ${e.message}")
        }
        if (outputDone) {
            out.add(resampler.flush())
            finished = true
            progress = 1.0
        }
        return if (out.size == 0 && finished) null else out.build()
    }

    private fun feedInput() {
        if (inputDone) return
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index < 0) return
        val buffer = codec.getInputBuffer(index)!!
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            if (durationUs > 0) progress = (extractor.sampleTime.toDouble() / durationUs).coerceIn(0.0, 1.0)
            extractor.advance()
        }
    }

    private fun drainOutput(out: FloatArrayBuilder) {
        val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
        when {
            index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> readOutputFormat(codec.outputFormat)
            index >= 0 -> {
                if (info.size > 0) {
                    val buffer = codec.getOutputBuffer(index)!!.order(ByteOrder.nativeOrder())
                    buffer.position(info.offset).limit(info.offset + info.size)
                    out.add(resampler.process(downmix(buffer)))
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
        }
    }

    private fun readOutputFormat(format: MediaFormat) {
        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        floatPcm = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
            format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        if (rate != sampleRate) { sampleRate = rate; resampler = Resampler(rate) }
    }

    /** Interleaved 16-bit or float PCM → mono float. */
    private fun downmix(buffer: java.nio.ByteBuffer): FloatArray {
        val c = maxOf(channels, 1)
        return if (floatPcm) {
            val pcm = buffer.asFloatBuffer()
            FloatArray(pcm.remaining() / c) { frame ->
                var sum = 0f
                for (ch in 0 until c) sum += pcm.get(frame * c + ch)
                sum / c
            }
        } else {
            val pcm = buffer.asShortBuffer()
            FloatArray(pcm.remaining() / c) { frame ->
                var sum = 0f
                for (ch in 0 until c) sum += pcm.get(frame * c + ch)
                sum / (c * 32768f)
            }
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
        extractor.release()
    }

    private companion object {
        const val TIMEOUT_US = 10_000L

        fun open(setSource: (MediaExtractor) -> Unit): MediaExtractor {
            val extractor = MediaExtractor()
            try {
                setSource(extractor)
            } catch (e: Exception) {
                extractor.release()
                throw TinyAsrException.UnreadableAudio("can't open: ${e.message}")
            }
            return extractor
        }
    }
}

/** A growable FloatArray. */
internal class FloatArrayBuilder(capacity: Int = 1024) {
    private var data = FloatArray(capacity)
    var size = 0
        private set

    fun add(values: FloatArray) {
        if (size + values.size > data.size) data = data.copyOf(maxOf(data.size * 2, size + values.size))
        values.copyInto(data, size)
        size += values.size
    }

    fun build(): FloatArray = data.copyOf(size)
}
