package com.hosungna.guitartuner

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Pure tuning math shared by the UI and the JVM test harness (no Android imports).
 * The iOS app mirrors this file in Core.swift.
 */
object Core {
    val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    const val STRING_COUNT = 6
    val STRING_NUMBERS = intArrayOf(6, 5, 4, 3, 2, 1)

    /** Standard open-string MIDI notes, 6→1: E2, A2, D3, G3, B3, E4. */
    val BASE_MIDI = intArrayOf(40, 45, 50, 55, 59, 64)
    val STANDARD_HZ = doubleArrayOf(82.41, 110.00, 146.83, 196.00, 246.94, 329.63)

    const val IN_TUNE_CENTS = 3.0
    const val GAUGE_MAX_CENTS = 50.0
    const val LOCK_HOLD_MS = 500L
    const val A4_MIN = 432.0
    const val A4_MAX = 445.0
    const val CAPO_MIN = 0
    const val CAPO_MAX = 12

    private const val LN2 = 0.6931471805599453

    fun midiToHz(midi: Double, a4: Double = 440.0): Double = a4 * 2.0.pow((midi - 69.0) / 12.0)

    fun hzToMidi(hz: Double, a4: Double = 440.0): Double = 69.0 + 12.0 * (ln(hz / a4) / LN2)

    fun nearestMidi(hz: Double, a4: Double = 440.0): Int = Math.round(hzToMidi(hz, a4)).toInt()

    /** Signed cents from [targetHz] to [hz]: negative = flat, positive = sharp. */
    fun centsBetween(hz: Double, targetHz: Double): Double = 1200.0 * (ln(hz / targetHz) / LN2)

    fun noteName(midi: Int): String {
        val pc = ((midi % 12) + 12) % 12
        val octave = Math.floorDiv(midi, 12) - 1
        return NOTE_NAMES[pc] + octave
    }

    fun noteNameForHz(hz: Double, a4: Double = 440.0): String = noteName(nearestMidi(hz, a4))

    fun stringMidi(preset: TuningPreset, index: Int): Int = BASE_MIDI[index] + preset.offsets[index]

    fun capoFactor(capo: Int): Double = 2.0.pow(capo / 12.0)

    fun a4Clamp(a4: Double): Double = a4.coerceIn(A4_MIN, A4_MAX)

    fun capoClamp(capo: Int): Int = capo.coerceIn(CAPO_MIN, CAPO_MAX)

    /** Sounding target frequency of a string, including A4 calibration and capo offset. */
    fun targetHz(preset: TuningPreset, index: Int, a4: Double = 440.0, capo: Int = 0): Double =
        midiToHz((stringMidi(preset, index) + capoClamp(capo)).toDouble(), a4Clamp(a4))

    /** Button label of a string in this preset (e.g. "E2", Drop D low string → "D2"). */
    fun stringLabel(preset: TuningPreset, index: Int): String = noteName(stringMidi(preset, index))

    /** Target note name of a string as it sounds with the capo applied. */
    fun targetNoteName(preset: TuningPreset, index: Int, capo: Int = 0): String =
        if (preset.chromatic) "" else noteName(stringMidi(preset, index) + capoClamp(capo))

    /**
     * Resolve a detected frequency against the active settings.
     * - Non-chromatic + autoDetect: the nearest of the 6 preset strings wins.
     * - Non-chromatic + locked: the chosen [selectedIndex] is the target.
     * - Chromatic: the nearest semitone (any pitch, capo included) is the target.
     */
    fun analyzePitch(hz: Double, settings: TunerSettings, selectedIndex: Int): PitchReading {
        val preset = settings.preset
        val capo = capoClamp(settings.capo)
        val a4 = a4Clamp(settings.a4)
        val sel = selectedIndex.coerceIn(0, STRING_COUNT - 1)
        if (preset.chromatic) {
            val n = nearestMidi(hz, a4)
            val target = midiToHz(n.toDouble(), a4)
            val cents = centsBetween(hz, target)
            val name = noteName(n)
            return PitchReading(hz, name, sel, target, cents, name, abs(cents) <= IN_TUNE_CENTS)
        }
        val idx: Int = if (settings.autoDetect) {
            var best = 0
            var bestAbs = Double.MAX_VALUE
            for (i in 0 until STRING_COUNT) {
                val c = abs(centsBetween(hz, targetHz(preset, i, a4, capo)))
                if (c < bestAbs) {
                    bestAbs = c
                    best = i
                }
            }
            best
        } else sel
        val target = targetHz(preset, idx, a4, capo)
        val cents = centsBetween(hz, target)
        val targetNote = noteName(stringMidi(preset, idx) + capo)
        // Show the string's note while the pitch is within ±50¢ of it; otherwise show the
        // nearest chromatic note so a wrong string or harmonic is obvious.
        val shown = if (abs(cents) <= 50.0) targetNote else noteName(nearestMidi(hz, a4))
        return PitchReading(hz, shown, idx, target, cents, targetNote, abs(cents) <= IN_TUNE_CENTS)
    }

    fun cueFor(cents: Double?): Cue? = when {
        cents == null -> null
        cents < -IN_TUNE_CENTS -> Cue.TIGHTEN
        cents > IN_TUNE_CENTS -> Cue.LOOSEN
        else -> Cue.IN_TUNE
    }

    fun gaugeFraction(cents: Double): Double = (cents / GAUGE_MAX_CENTS).coerceIn(-1.0, 1.0)

    /** Hz with one decimal, locale-independent (e.g. "82.4"). */
    fun formatHz(hz: Double): String = String.format(Locale.US, "%.1f", hz)

    /** Signed whole cents: "-12", "+4", "0". */
    fun formatCents(cents: Double): String {
        val r = Math.round(cents).toInt()
        return if (r > 0) "+$r" else r.toString()
    }

    /** Index of the next untuned string after [fromIndex] (wrapping); falls back to fromIndex+1. */
    fun nextUntuned(tuned: BooleanArray, fromIndex: Int): Int {
        for (step in 1..STRING_COUNT) {
            val i = ((fromIndex + step) % STRING_COUNT + STRING_COUNT) % STRING_COUNT
            if (!tuned[i]) return i
        }
        return (fromIndex + 1) % STRING_COUNT
    }

    fun tunedArray(mask: Int): BooleanArray = BooleanArray(STRING_COUNT) { ((mask shr it) and 1) == 1 }

    fun tunedCount(mask: Int): Int = (0 until STRING_COUNT).count { ((mask shr it) and 1) == 1 }

    // ── Settings persistence (compact, no JSON dependency) ──────────────────────

    fun settingsToString(s: TunerSettings): String = listOf(
        "v1",
        "lang=${s.lang.name}",
        "preset=${s.preset.id}",
        "auto=${s.autoDetect}",
        "a4=${formatHz(a4Clamp(s.a4))}",
        "capo=${capoClamp(s.capo)}",
        "adv=${s.autoAdvance}",
    ).joinToString("|")

    fun settingsFromString(raw: String?): TunerSettings {
        if (raw.isNullOrBlank()) return TunerSettings()
        val map = raw.split("|").mapNotNull {
            val kv = it.split("=", limit = 2)
            if (kv.size == 2) kv[0] to kv[1] else null
        }.toMap()
        return TunerSettings(
            lang = if (map["lang"] == "KO") Lang.KO else Lang.EN,
            preset = TuningPreset.fromId(map["preset"]),
            autoDetect = map["auto"] != "false",
            a4 = a4Clamp(map["a4"]?.toDoubleOrNull() ?: 440.0),
            capo = capoClamp(map["capo"]?.toIntOrNull() ?: 0),
            autoAdvance = map["adv"] == "true",
        )
    }
}

/**
 * Lock-in detector: fires once when the pitch stays within ±[Core.IN_TUNE_CENTS] on the
 * same string continuously for [holdMs] (default 0.5 s). Any out-of-tune frame or string
 * change resets the hold.
 */
class LockInTracker(val holdMs: Long = Core.LOCK_HOLD_MS) {
    private var string: Int = -1
    private var sinceMs: Long = -1L
    private var fired: Boolean = false

    fun reset() {
        string = -1
        sinceMs = -1L
        fired = false
    }

    /** Returns true exactly once per continuous in-tune streak when the hold completes. */
    fun update(reading: PitchReading?, nowMs: Long): Boolean {
        if (reading == null || !reading.inTune) {
            reset()
            return false
        }
        if (string != reading.stringIndex) {
            string = reading.stringIndex
            sinceMs = nowMs
            fired = false
            return false
        }
        if (!fired && nowMs - sinceMs >= holdMs) {
            fired = true
            return true
        }
        return false
    }

    /** 0..1 progress of the current in-tune hold (for the cue progress bar). */
    fun holdProgress(nowMs: Long): Double {
        if (string < 0 || sinceMs < 0 || fired) return if (fired) 1.0 else 0.0
        return ((nowMs - sinceMs).toDouble() / holdMs.toDouble()).coerceIn(0.0, 1.0)
    }
}
