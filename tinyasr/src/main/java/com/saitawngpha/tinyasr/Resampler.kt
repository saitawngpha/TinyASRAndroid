package com.saitawngpha.tinyasr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Streaming mono resampler (windowed sinc, with a low-pass when it downsamples), to turn any rate into the
 * 16 kHz tinyasr takes. Feed it with [process] as audio arrives, then [flush] once at the end. Not thread-safe.
 */
class Resampler(val inputRate: Int, val outputRate: Int = TINYASR_SAMPLE_RATE) {
    init {
        require(inputRate > 0 && outputRate > 0) { "rates must be positive" }
    }

    private val step = inputRate.toDouble() / outputRate // input samples per output sample
    private val cutoff = min(1.0, outputRate.toDouble() / inputRate) * 0.95
    private val halfWidth = ZERO_CROSSINGS / cutoff // in input samples
    private val passthrough = inputRate == outputRate

    private var buffer = FloatArray(0)
    private var bufferStart = 0L // absolute index of buffer[0]
    private var next = 0.0 // absolute input position of the next output sample

    /** Output for these input samples (may hold back the last few until more arrive or [flush]). */
    fun process(input: FloatArray, offset: Int = 0, count: Int = input.size - offset): FloatArray {
        if (passthrough) return input.copyOfRange(offset, offset + count)
        append(input, offset, count)
        return produce(bufferStart + buffer.size - ceil(halfWidth).toLong())
    }

    /** The samples still held back, as if the input were followed by silence. */
    fun flush(): FloatArray {
        if (passthrough) return FloatArray(0)
        val end = bufferStart + buffer.size
        append(FloatArray(ceil(halfWidth).toInt() + 1), 0, ceil(halfWidth).toInt() + 1)
        val out = produce(end)
        buffer = FloatArray(0); bufferStart = 0; next = 0.0
        return out
    }

    private fun append(input: FloatArray, offset: Int, count: Int) {
        val merged = FloatArray(buffer.size + count)
        buffer.copyInto(merged)
        input.copyInto(merged, buffer.size, offset, offset + count)
        buffer = merged
    }

    /** Output samples whose position is before [limit] (absolute input index). */
    private fun produce(limit: Long): FloatArray {
        val count = if (limit > next) ceil((limit - next) / step).toInt() else 0
        val out = FloatArray(count) { i -> sample(next + i * step) }
        next += count * step
        // Drop what no later output sample can reach.
        val keepFrom = floor(next - halfWidth).toLong() - 1
        if (keepFrom > bufferStart) {
            val drop = min((keepFrom - bufferStart).toInt(), buffer.size)
            buffer = buffer.copyOfRange(drop, buffer.size)
            bufferStart += drop
        }
        return out
    }

    private fun sample(position: Double): Float {
        val first = ceil(position - halfWidth).toLong()
        val last = floor(position + halfWidth).toLong()
        var sum = 0.0
        for (i in first..last) {
            val j = (i - bufferStart).toInt()
            if (j < 0 || j >= buffer.size) continue // before the start: silence
            val x = position - i
            sum += buffer[j] * kernel(x)
        }
        return sum.toFloat()
    }

    private fun kernel(x: Double): Double {
        if (abs(x) >= halfWidth) return 0.0
        val t = cutoff * x
        val sinc = if (abs(t) < 1e-9) 1.0 else sin(PI * t) / (PI * t)
        val window = 0.5 + 0.5 * cos(PI * x / halfWidth) // Hann
        return cutoff * sinc * window
    }

    private companion object {
        const val ZERO_CROSSINGS = 16.0
    }
}

/** The sample rate tinyasr takes: 16 kHz mono float. */
const val TINYASR_SAMPLE_RATE = 16_000
