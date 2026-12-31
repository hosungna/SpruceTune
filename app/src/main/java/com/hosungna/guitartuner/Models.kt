package com.hosungna.guitartuner

/** In-app language (instant EN / 한국어 toggle). */
enum class Lang { EN, KO }

/**
 * Six tuning presets. [offsets] are semitone offsets from standard tuning
 * applied to each string in order 6→1 (E2, A2, D3, G3, B3, E4).
 */
enum class TuningPreset(
    val id: String,
    val key: String,
    val offsets: IntArray,
    val chromatic: Boolean = false,
) {
    STANDARD("standard", "preset_standard", intArrayOf(0, 0, 0, 0, 0, 0)),
    DROP_D("drop_d", "preset_drop_d", intArrayOf(-2, 0, 0, 0, 0, 0)),
    OPEN_G("open_g", "preset_open_g", intArrayOf(-2, -2, 0, 0, 0, -2)),
    OPEN_D("open_d", "preset_open_d", intArrayOf(-2, 0, 0, -1, -2, -2)),
    EB("eb", "preset_eb", intArrayOf(-1, -1, -1, -1, -1, -1)),
    CHROMATIC("chromatic", "preset_chromatic", intArrayOf(0, 0, 0, 0, 0, 0), chromatic = true);

    companion object {
        fun fromId(id: String?): TuningPreset = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

/** All persistent user settings (stored as one compact string in SharedPreferences / UserDefaults). */
data class TunerSettings(
    val lang: Lang = Lang.EN,
    val preset: TuningPreset = TuningPreset.STANDARD,
    val autoDetect: Boolean = true,
    val a4: Double = 440.0,
    val capo: Int = 0,
    val autoAdvance: Boolean = false,
)

/** What the player should do with the current string. */
enum class Cue { TIGHTEN, LOOSEN, IN_TUNE }

/** One analysed pitch reading resolved against the active tuning, calibration and capo. */
data class PitchReading(
    val hz: Double,
    val noteName: String,      // large detected note, e.g. "E2"
    val stringIndex: Int,      // 0..5 (6th string … 1st string)
    val targetHz: Double,
    val cents: Double,         // signed: negative = flat, positive = sharp
    val targetNoteName: String,
    val inTune: Boolean,
)
