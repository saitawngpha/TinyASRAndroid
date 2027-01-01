package com.saitawngpha.tinyasr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class ResamplerTest {
    private fun sine(rate: Int, hz: Double, seconds: Double) =
        FloatArray((rate * seconds).toInt()) { (0.5 * sin(2 * PI * hz * it / rate)).toFloat() }

    /** Resamples in uneven pieces, as a decoder or the microphone delivers them. */
    private fun resample(input: FloatArray, from: Int): FloatArray {
        val r = Resampler(from)
        val out = FloatArrayBuilder()
        var i = 0
        var piece = 137
        while (i < input.size) {
            val n = minOf(piece, input.size - i)
            out.add(r.process(input, i, n))
            i += n
            piece = piece * 7 % 3001 + 1
        }
        out.add(r.flush())
        return out.build()
    }

    private fun rms(x: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return sqrt(s / (to - from))
    }

    @Test fun keepsLengthAndAmplitude() {
        for (rate in intArrayOf(44_100, 48_000, 8_000, 22_050)) {
            val out = resample(sine(rate, 440.0, 2.0), rate)
            assertTrue("length at $rate: ${out.size}", abs(out.size - 32_000) <= 2)
            val expected = 0.5 / sqrt(2.0)
            val got = rms(out, 2_000, 30_000)
            assertEquals("rms at $rate", expected, got, 0.01)
        }
    }

    @Test fun matchesTheSineAtTheNewRate() {
        val out = resample(sine(48_000, 1000.0, 1.0), 48_000)
        val reference = sine(16_000, 1000.0, 1.0)
        var maxError = 0.0
        for (i in 1_000 until 15_000) maxError = maxOf(maxError, abs(out[i] - reference[i]).toDouble())
        assertTrue("max error $maxError", maxError < 0.01)
    }

    @Test fun removesWhatTheNewRateCannotHold() {
        // 12 kHz is above 16 kHz's Nyquist (8 kHz): it must not fold back as a 4 kHz tone.
        val out = resample(sine(48_000, 12_000.0, 1.0), 48_000)
        assertTrue(rms(out, 1_000, 15_000) < 0.01)
    }

    @Test fun passesSixteenKilohertzThrough() {
        val input = sine(16_000, 300.0, 0.5)
        val out = resample(input, 16_000)
        assertEquals(input.toList(), out.toList())
    }
}
