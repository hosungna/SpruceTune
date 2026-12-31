package com.hosungna.guitartuner

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure Kotlin synthesizers (no Android imports) for:
 *  - the warm plucked-string reference tone (♪ Play ref), and
 *  - the gentle lock-in chime.
 * PCM is mono, 44.1 kHz, normalized to ≤ 0.5 peak (never clips, never harsh).
 */
object ToneSynth {
    private const val TWO_PI = 6.283185307179586

    /** Guitar-like partial amplitudes (fundamental + 2nd…7th partials, strong 2nd/3rd/4th). */
    val PARTIAL_AMPLITUDES = doubleArrayOf(1.0, 0.55, 0.32, 0.20, 0.12, 0.07, 0.04)

    /** Per-second exponential decay of each partial (higher partials fade faster). */
    val PARTIAL_DECAYS = doubleArrayOf(1.5, 2.4, 3.4, 4.8, 6.2, 7.8, 9.5)

    private const val ATTACK_SEC = 0.004

    /** One sample of a plucked guitar string at time [t] seconds. */
    fun guitarSample(
        t: Double,
        freqHz: Double,
        amplitudes: DoubleArray = PARTIAL_AMPLITUDES,
        decays: DoubleArray = PARTIAL_DECAYS,
    ): Double {
        if (t < 0.0) return 0.0
        var sum = 0.0
        var norm = 0.0
        for (k in amplitudes.indices) {
            val a = amplitudes[k]
            norm += abs(a)
            val decay = if (k < decays.size) decays[k] else 6.0
            sum += a * exp(-decay * t) * sin(TWO_PI * freqHz * (k + 1) * t)
        }
        if (norm <= 0.0) return 0.0
        val attack = if (t < ATTACK_SEC) t / ATTACK_SEC else 1.0
        return attack * sum / norm
    }

    /**
     * Realistic (decaying) guitar waveform for tests and synthesis.
     * [cents] shifts [freqHz] by that many cents.
     */
    fun guitarWaveform(
        freqHz: Double,
        sampleRate: Int,
        count: Int,
        cents: Double = 0.0,
        amplitudes: DoubleArray = PARTIAL_AMPLITUDES,
        decays: DoubleArray = PARTIAL_DECAYS,
    ): FloatArray {
        val f = freqHz * Math.pow(2.0, cents / 1200.0)
        return FloatArray(count) { i -> guitarSample(i.toDouble() / sampleRate, f, amplitudes, decays).toFloat() }
    }

    /** Warm decaying plucked-string reference tone (♪ Play ref), 0.5 peak. */
    fun pluckReference(freqHz: Double, sampleRate: Int, durationSec: Double = 1.6): FloatArray {
        val n = (sampleRate * durationSec).toInt()
        val out = FloatArray(n)
        var peak = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val v = guitarSample(t, freqHz)
            out[i] = v.toFloat()
            if (abs(v) > peak) peak = abs(v)
        }
        // Gentle fade-out over the last 12 % to avoid a click.
        val fadeStart = (n * 0.88).toInt()
        val g = if (peak > 0.0) 0.5 / peak else 1.0
        for (i in 0 until n) {
            var v = out[i] * g
            if (i > fadeStart) v *= ((n - i).toDouble() / (n - fadeStart)).coerceIn(0.0, 1.0)
            out[i] = v.toFloat()
        }
        return out
    }

    /**
     * Gentle lock-in chime: an A5 + E6 two-note bell, soft attack, exponential decay,
     * 0.4 peak, 0.55 s.
     */
    fun lockChime(sampleRate: Int, durationSec: Double = 0.55): FloatArray {
        val n = (sampleRate * durationSec).toInt()
        val out = FloatArray(n)
        val f1 = 880.0      // A5
        val f2 = 1318.51    // E6
        val attack = 0.006
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val env = if (t < attack) t / attack else 1.0
            val bell1 = (sin(TWO_PI * f1 * t) + 0.22 * sin(TWO_PI * f1 * 2 * t) * exp(-9.0 * t)) * exp(-6.5 * t)
            val bell2 = (sin(TWO_PI * f2 * t) + 0.18 * sin(TWO_PI * f2 * 2 * t) * exp(-9.0 * t)) * exp(-7.5 * t)
            val v = 0.4 * env * (0.62 * bell1 + 0.38 * bell2)
            out[i] = v.toFloat()
        }
        val fadeStart = (n * 0.9).toInt()
        for (i in fadeStart until n) {
            out[i] *= ((n - i).toDouble() / (n - fadeStart)).coerceIn(0.0, 1.0).toFloat()
        }
        return out
    }
}
