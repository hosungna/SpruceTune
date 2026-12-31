package com.hosungna.guitartuner

import kotlin.math.abs
import kotlin.math.sqrt

/** Result of one YIN analysis frame (before tuning/cents resolution). */
data class PitchFrame(
    val frequencyHz: Double,
    val aperiodicity: Double,
    val rms: Double,
)

/**
 * YIN pitch detector (de Cheveigné & Kawahara 2002):
 *  1. RMS noise gate — silence / room hum below [rmsGate] is ignored.
 *  2. Boxcar decimation by [decimate] (2) → analysis at fs = sampleRate / decimate.
 *  3. Difference function d(τ) = Σ_{j<W} (x[j] − x[j+τ])².
 *  4. Cumulative mean normalized difference d′(τ).
 *  5. First dip below [threshold] (0.15) — resistant to octave errors from strong 2nd/3rd
 *     harmonics; if none, the global minimum is used when its aperiodicity is ≤ [maxAperiodicity].
 *  6. Parabolic interpolation around the minimum → sub-sample period precision.
 *
 * Onset trimming: a pluck's 4 ms attack ramp inside the window skews the difference function
 * toward sharp readings (+3–4¢ on low E). A 2 ms short-time RMS scan finds where the sustained
 * tone begins and starts the difference sum there (bounded by the frame's τ + window budget),
 * which removes the skew (max error drops to ~0.3¢ on realistic decaying guitar waveforms).
 *
 * Frame: [frameSize] analysis samples (2048 → ~85 ms of audio) which needs
 * [rawFrameSize] = frameSize × decimate raw samples.
 *
 * The iOS app mirrors this file in PitchDetector.swift.
 */
class YinPitchDetector(
    val sampleRate: Int = 48000,
    val decimate: Int = 2,
    val frameSize: Int = 2048,
    val threshold: Double = 0.15,
    val maxAperiodicity: Double = 0.30,
    val rmsGate: Double = 0.010,
    val minHz: Double = 55.0,
    val maxHz: Double = 1400.0,
) {
    val analysisRate: Double = sampleRate.toDouble() / decimate
    val rawFrameSize: Int = frameSize * decimate

    private val half: Int = frameSize / 2
    private val maxTau: Int = frameSize - half
    private val minTau: Int = maxOf(2, (analysisRate / maxHz).toInt())
    private val searchTau: Int = minOf(maxTau, (analysisRate / minHz).toInt())

    private val x = DoubleArray(frameSize)
    private val d = DoubleArray(searchTau + 2)
    private val cmndf = DoubleArray(searchTau + 2)
    private val stRms = DoubleArray(frameSize + 1)
    private val onsetWindow: Int = maxOf(8, (sampleRate * 2.0 / 1000.0 / decimate).toInt())
    private val maxStart: Int = frameSize - half - searchTau

    /** Index where the sustained tone begins (after a pluck's attack ramp), clamped to the budget. */
    private fun onsetStart(): Int {
        val h = onsetWindow
        if (h >= frameSize) return 0
        val n = frameSize - h + 1
        // rolling sum of squares over h analysis samples
        var acc = 0.0
        for (k in 0 until h) acc += x[k] * x[k]
        stRms[0] = acc
        for (i in 1 until n) {
            acc += x[i + h - 1] * x[i + h - 1] - x[i - 1] * x[i - 1]
            stRms[i] = acc
        }
        var maxAcc = 0.0
        for (i in 0 until n) if (stRms[i] > maxAcc) maxAcc = stRms[i]
        if (maxAcc <= 0.0) return 0
        val thr = 0.81 * maxAcc   // 0.9 × peak short-time RMS (squared)
        for (i in 0 until n) {
            if (stRms[i] >= thr) return if (i < maxStart) i else maxStart
        }
        return 0
    }

    /** Analyse [raw] (mono PCM floats in [-1, 1]); returns null when gated or unvoiced. */
    fun detect(raw: FloatArray): PitchFrame? {
        if (raw.size < rawFrameSize) return null

        // 1. RMS noise gate over the raw window.
        var sumSq = 0.0
        for (i in 0 until rawFrameSize) {
            val v = raw[i].toDouble()
            sumSq += v * v
        }
        val rms = sqrt(sumSq / rawFrameSize)
        if (rms < rmsGate) return null

        // 2. Decimate: average each group of `decimate` consecutive samples.
        for (i in 0 until frameSize) {
            var acc = 0.0
            val base = i * decimate
            for (k in 0 until decimate) acc += raw[base + k]
            x[i] = acc / decimate
        }

        // 2b. Onset trim: start the difference sum where the sustained tone begins.
        val start = onsetStart()

        // 3. Difference function (base window [start, start+half) vs [start+tau, start+tau+half)).
        for (tau in 1..searchTau) {
            var sum = 0.0
            for (j in 0 until half) {
                val diff = x[start + j] - x[start + j + tau]
                sum += diff * diff
            }
            d[tau] = sum
        }

        // 4. Cumulative mean normalized difference.
        cmndf[0] = 1.0
        var running = 0.0
        for (tau in 1..searchTau) {
            running += d[tau]
            cmndf[tau] = if (running > 0.0) d[tau] * tau / running else 1.0
        }

        // 5. First dip below the absolute threshold (descend to its local minimum).
        var tau = -1
        var t = minTau
        while (t <= searchTau) {
            if (cmndf[t] < threshold) {
                while (t + 1 <= searchTau && cmndf[t + 1] < cmndf[t]) t++
                tau = t
                break
            }
            t++
        }
        if (tau < 0) {
            var best = minTau
            for (k in minTau..searchTau) if (cmndf[k] < cmndf[best]) best = k
            tau = best
        }
        val aperiodicity = cmndf[tau]
        if (aperiodicity > maxAperiodicity) return null

        // 6. Parabolic interpolation around the minimum of d(τ).
        var betterTau = tau.toDouble()
        if (tau > minTau && tau < searchTau) {
            val s0 = d[tau - 1]
            val s1 = d[tau]
            val s2 = d[tau + 1]
            val denom = s0 - 2.0 * s1 + s2
            if (abs(denom) > 1e-12) betterTau = tau + (s0 - s2) / (2.0 * denom)
        }
        if (betterTau <= 0.0) return null
        val freq = analysisRate / betterTau
        if (freq < minHz || freq > maxHz) return null
        return PitchFrame(freq, aperiodicity, rms)
    }
}

/** 3-sample median filter for rock-steady needle motion (reset on silence). */
class MedianFilter3 {
    private val buf = DoubleArray(3)
    private var count = 0
    private var idx = 0

    fun reset() {
        count = 0
        idx = 0
    }

    fun push(v: Double): Double {
        buf[idx] = v
        idx = (idx + 1) % 3
        if (count < 3) count++
        val copy = DoubleArray(count) { buf[it] }
        copy.sort()
        return copy[count / 2]
    }
}
