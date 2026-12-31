// JVM test harness for the SpruceTune Kotlin engine (Core.kt + Pitch.kt + ToneSynth.kt).
// Compiled and run by tools/run_kotlin_harness.sh with the Kotlin 2.0.21 compiler from the
// Gradle cache — it exercises the exact code the Android app ships, on synthetic decaying
// guitar waveforms (same vectors as tools/pitch_test.py).
import com.hosungna.guitartuner.Core
import com.hosungna.guitartuner.LockInTracker
import com.hosungna.guitartuner.MedianFilter3
import com.hosungna.guitartuner.ToneSynth
import com.hosungna.guitartuner.TunerSettings
import com.hosungna.guitartuner.TuningPreset
import com.hosungna.guitartuner.YinPitchDetector
import java.util.Random
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

var pass = 0
var fail = 0
val failures = ArrayList<String>()
var maxCentError = 0.0
var maxCentErrorCase = ""
var maxCleanError = 0.0
var maxCleanErrorCase = ""

fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) pass++ else {
        fail++
        failures.add("$name: $detail")
    }
}

fun track(c: String, err: Double) {
    if (abs(err) > abs(maxCentError)) {
        maxCentError = err
        maxCentErrorCase = c
    }
    if (!c.startsWith("noisy") && abs(err) > abs(maxCleanError)) {
        maxCleanError = err
        maxCleanErrorCase = c
    }
}

fun detect(wave: FloatArray, sr: Int, det: YinPitchDetector = YinPitchDetector(sampleRate = sr)) = det.detect(wave)

fun main() {
    val srList = intArrayOf(44100, 48000)

    // 1. Standard open strings at both sample rates
    for (sr in srList) {
        for (i in 0 until 6) {
            val f = Core.midiToHz(Core.BASE_MIDI[i].toDouble(), 440.0)
            val det = YinPitchDetector(sampleRate = sr)
            val wave = ToneSynth.guitarWaveform(f, sr, 4096)
            val fr = det.detect(wave)
            check("open[$i] sr=$sr detected", fr != null)
            if (fr == null) continue
            val err = Core.centsBetween(fr.frequencyHz, f)
            track("open[$i] $sr", err)
            check("open[$i] sr=$sr within 1c", abs(err) <= 1.0, "$err")
            val r = Core.analyzePitch(fr.frequencyHz, TunerSettings(), 0)
            check("open[$i] sr=$sr string", r.stringIndex == i, "${r.stringIndex}")
            check("open[$i] sr=$sr note", r.noteName == Core.noteName(Core.BASE_MIDI[i]), r.noteName)
            check("open[$i] sr=$sr inTune", r.inTune, "${r.cents}")
            check("open[$i] constant table", abs(Core.centsBetween(Core.STANDARD_HZ[i], f)) < 0.35)
        }
    }

    // 2. Flat/sharp offsets
    val offsets = intArrayOf(-25, -12, -2, 0, 2, 15, 30)
    for (sr in srList) {
        for (i in 0 until 6) {
            val base = Core.midiToHz(Core.BASE_MIDI[i].toDouble(), 440.0)
            for (off in offsets) {
                val det = YinPitchDetector(sampleRate = sr)
                val wave = ToneSynth.guitarWaveform(base, sr, 4096, off.toDouble())
                val fr = det.detect(wave)
                val case = "offset[${Core.noteName(Core.BASE_MIDI[i])}] $off sr=$sr"
                check("$case detected", fr != null)
                if (fr == null) continue
                val r = Core.analyzePitch(fr.frequencyHz, TunerSettings(), 0)
                val err = r.cents - off
                track(case, err)
                check("$case within 1c", abs(err) <= 1.0, "read ${r.cents} vs $off")
                check("$case string", r.stringIndex == i, "${r.stringIndex}")
                val want = if (off < -3) "TIGHTEN" else if (off > 3) "LOOSEN" else "IN_TUNE"
                check("$case cue", Core.cueFor(r.cents)?.name == want, "${Core.cueFor(r.cents)} != $want")
                check("$case inTune flag", r.inTune == (abs(off) <= 3), "${r.inTune}")
            }
        }
    }

    // 3. A4 calibration 432/440/444
    for (a4 in doubleArrayOf(432.0, 440.0, 444.0)) {
        for (i in 0 until 6) {
            val f = Core.targetHz(TuningPreset.STANDARD, i, a4, 0)
            val fr = YinPitchDetector(sampleRate = 48000).detect(ToneSynth.guitarWaveform(f, 48000, 4096))
            val case = "a4=$a4 string=$i"
            check("$case detected", fr != null)
            if (fr == null) continue
            val r = Core.analyzePitch(fr.frequencyHz, TunerSettings(a4 = a4), 0)
            track(case, r.cents)
            check("$case within 1c", abs(r.cents) <= 1.0, "${r.cents}")
            check("$case inTune", r.inTune)
            check("$case string", r.stringIndex == i)
        }
    }
    val mis = Core.analyzePitch(Core.targetHz(TuningPreset.STANDARD, 1, 432.0, 0), TunerSettings(a4 = 440.0), 0)
    check("a4 mis-calibration reads negative", mis.cents < -30.0 && abs(mis.cents - Core.centsBetween(432.0, 440.0)) < 1e-9, "${mis.cents}")

    // 4. Capo 0/2/5/12
    for (capo in intArrayOf(0, 2, 5, 12)) {
        for (i in 0 until 6) {
            val f = Core.targetHz(TuningPreset.STANDARD, i, 440.0, capo)
            check("capo $capo formula $i", abs(f - Core.midiToHz(Core.BASE_MIDI[i].toDouble()) * Core.capoFactor(capo)) < 1e-9)
            val fr = YinPitchDetector(sampleRate = 48000).detect(ToneSynth.guitarWaveform(f, 48000, 4096))
            val case = "capo=$capo string=$i"
            check("$case detected", fr != null)
            if (fr == null) continue
            val r = Core.analyzePitch(fr.frequencyHz, TunerSettings(capo = capo), 0)
            track(case, r.cents)
            check("$case within 1c", abs(r.cents) <= 1.0, "${r.cents}")
            check("$case inTune", r.inTune)
            check("$case string", r.stringIndex == i)
            check("$case note", r.noteName == Core.noteName(Core.BASE_MIDI[i] + capo), r.noteName)
        }
    }
    check("capo 12 doubles", abs(Core.targetHz(TuningPreset.STANDARD, 0, 440.0, 12) / Core.targetHz(TuningPreset.STANDARD, 0) - 2.0) < 1e-9)
    check("capo clamp", Core.capoClamp(20) == 12 && Core.capoClamp(-3) == 0)

    // 5. Six presets × six strings
    val expected = mapOf(
        TuningPreset.STANDARD to listOf("E2", "A2", "D3", "G3", "B3", "E4"),
        TuningPreset.DROP_D to listOf("D2", "A2", "D3", "G3", "B3", "E4"),
        TuningPreset.OPEN_G to listOf("D2", "G2", "D3", "G3", "B3", "D4"),
        TuningPreset.OPEN_D to listOf("D2", "A2", "D3", "F#3", "A3", "D4"),
        TuningPreset.EB to listOf("D#2", "G#2", "C#3", "F#3", "A#3", "D#4"),
        TuningPreset.CHROMATIC to listOf("E2", "A2", "D3", "G3", "B3", "E4"),
    )
    for ((preset, notes) in expected) {
        for (i in 0 until 6) {
            check("preset ${preset.id} label $i", Core.stringLabel(preset, i) == notes[i], Core.stringLabel(preset, i))
            val f = Core.targetHz(preset, i)
            val fr = YinPitchDetector(sampleRate = 44100).detect(ToneSynth.guitarWaveform(f, 44100, 4096))
            val case = "preset=${preset.id} string=$i"
            check("$case detected", fr != null)
            if (fr == null) continue
            val r = Core.analyzePitch(fr.frequencyHz, TunerSettings(preset = preset), i)
            track(case, r.cents)
            check("$case within 1c", abs(r.cents) <= 1.0, "${r.cents}")
            check("$case inTune", r.inTune)
            check("$case note", r.noteName == notes[i], r.noteName)
            check("$case string", r.stringIndex == i)
        }
    }
    // chromatic arbitrary notes
    for ((midi, off) in listOf(61 to 0.0, 63 to 8.0, 66 to -14.0, 70 to 0.0, 73 to 22.0, 59 to -5.0)) {
        val f = Core.midiToHz(midi.toDouble()) * 2.0.pow(off / 1200.0)
        val fr = YinPitchDetector(sampleRate = 48000).detect(ToneSynth.guitarWaveform(f, 48000, 4096))
        val case = "chromatic midi=$midi off=$off"
        check("$case detected", fr != null)
        if (fr == null) continue
        val r = Core.analyzePitch(fr.frequencyHz, TunerSettings(preset = TuningPreset.CHROMATIC), 3)
        track(case, r.cents - off)
        check("$case note", r.noteName == Core.noteName(midi), r.noteName)
        check("$case cents within 1c", abs(r.cents - off) <= 1.0, "${r.cents}")
        check("$case inTune flag", r.inTune == (abs(off) <= 3.0))
        check("$case slot", r.stringIndex == 3)
    }

    // 6. auto vs locked
    val a2 = YinPitchDetector(sampleRate = 48000).detect(ToneSynth.guitarWaveform(110.0, 48000, 4096))!!
    val rAuto = Core.analyzePitch(a2.frequencyHz, TunerSettings(autoDetect = true), 0)
    check("auto picks A2", rAuto.stringIndex == 1 && rAuto.inTune, "${rAuto.stringIndex}")
    val rLock = Core.analyzePitch(a2.frequencyHz, TunerSettings(autoDetect = false), 0)
    check("locked keeps string 0", rLock.stringIndex == 0)
    check("locked cents ~ +498", abs(rLock.cents - Core.centsBetween(110.0, 82.41)) < 1.0, "${rLock.cents}")
    check("locked far shows actual note", rLock.noteName == "A2", rLock.noteName)

    // 7. heavy harmonics (2nd stronger than fundamental)
    val heavy = doubleArrayOf(0.6, 1.0, 0.7, 0.5, 0.3, 0.15)
    val heavyDecay = doubleArrayOf(1.2, 1.8, 2.6, 3.6, 5.0, 6.5)
    for (i in intArrayOf(0, 1, 2)) {
        val f = Core.STANDARD_HZ[i]
        val fr = YinPitchDetector(sampleRate = 48000).detect(ToneSynth.guitarWaveform(f, 48000, 4096, 0.0, heavy, heavyDecay))
        val case = "heavy ${Core.noteName(Core.BASE_MIDI[i])}"
        check("$case detected", fr != null)
        if (fr != null) {
            val err = Core.centsBetween(fr.frequencyHz, f)
            track(case, err)
            check("$case not octave", abs(err) <= 2.0, "$err hz=${fr.frequencyHz}")
            check("$case string", Core.analyzePitch(fr.frequencyHz, TunerSettings(), 0).stringIndex == i)
        }
    }

    // 8. noise gates
    val det48 = YinPitchDetector(sampleRate = 48000)
    check("silence rejected", det48.detect(FloatArray(4096)) == null)
    val hum = FloatArray(4096) { k -> (0.004 * kotlin.math.sin(2.0 * Math.PI * 60.0 * k / 48000.0)).toFloat() }
    check("hum rejected", det48.detect(hum) == null)
    val rndQ = Random(20261231)
    val quiet = FloatArray(4096) { (rndQ.nextGaussian() * 0.003).toFloat() }
    check("quiet noise rejected", det48.detect(quiet) == null)
    var rejected = 0
    for (seed in 0 until 20) {
        val r1 = Random(seed.toLong())
        val wn48 = FloatArray(4096) { (r1.nextGaussian() * 0.15).toFloat() }
        if (YinPitchDetector(sampleRate = 48000).detect(wn48) == null) rejected++
        val r2 = Random(seed.toLong())
        val wn44 = FloatArray(4096) { (r2.nextGaussian() * 0.15).toFloat() }
        if (YinPitchDetector(sampleRate = 44100).detect(wn44) == null) rejected++
    }
    check("white noise rejected 40/40", rejected == 40, "$rejected/40")
    for (i in intArrayOf(0, 3, 5)) {
        val f = Core.STANDARD_HZ[i]
        val clean = ToneSynth.guitarWaveform(f, 48000, 4096)
        val rnd = Random(7L + i)
        val noisy = FloatArray(4096) { k -> clean[k] + (rnd.nextGaussian() * 0.05).toFloat() }
        val fr = YinPitchDetector(sampleRate = 48000).detect(noisy)
        val case = "noisy ${Core.noteName(Core.BASE_MIDI[i])}"
        check("$case detected", fr != null)
        if (fr != null) {
            val err = Core.centsBetween(fr.frequencyHz, f)
            track(case, err)
            check("$case within 3c", abs(err) <= 3.0, "$err")
            check("$case string", Core.analyzePitch(fr.frequencyHz, TunerSettings(), 0).stringIndex == i)
        }
    }

    // 9. range gates
    check("short buffer rejected", det48.detect(FloatArray(100)) == null)
    check("30 Hz rejected", det48.detect(ToneSynth.guitarWaveform(30.0, 48000, 4096)) == null)
    for ((f, preset) in listOf(73.42 to TuningPreset.DROP_D, 77.78 to TuningPreset.EB)) {
        val fr = YinPitchDetector(sampleRate = 48000).detect(ToneSynth.guitarWaveform(f, 48000, 4096))
        check("low $f detected", fr != null && abs(Core.centsBetween(fr.frequencyHz, f)) <= 1.0, "$fr")
        if (fr != null) track("low $f", Core.centsBetween(fr.frequencyHz, f))
    }

    // 10. median filter
    val mf = MedianFilter3()
    val outs = doubleArrayOf(82.0, 83.0, 82.4, 200.0, 82.5).map { mf.push(it) }
    check("median3 outputs", outs == listOf(82.0, 83.0, 82.4, 83.0, 82.5), outs.toString())
    mf.reset()
    check("median3 reset", mf.push(100.0) == 100.0)
    mf.reset()
    val med = listOf(82.41, 82.42, 164.8, 82.40, 82.43, 82.41).map { mf.push(it) }
    check("median removes spike", med.drop(2).all { abs(it - 82.41) < 0.05 }, med.toString())

    // 11. cues
    check("cue -3.01", Core.cueFor(-3.01) == com.hosungna.guitartuner.Cue.TIGHTEN)
    check("cue -3.0", Core.cueFor(-3.0) == com.hosungna.guitartuner.Cue.IN_TUNE)
    check("cue 3.0", Core.cueFor(3.0) == com.hosungna.guitartuner.Cue.IN_TUNE)
    check("cue 3.01", Core.cueFor(3.01) == com.hosungna.guitartuner.Cue.LOOSEN)
    check("cue null", Core.cueFor(null) == null)
    check("formatCents +4", Core.formatCents(4.2) == "+4")
    check("formatCents -12", Core.formatCents(-12.4) == "-12")
    check("formatCents 0", Core.formatCents(-0.2) == "0")
    check("formatHz", Core.formatHz(82.4069) == "82.4", Core.formatHz(82.4069))
    check("gauge hi clamp", Core.gaugeFraction(80.0) == 1.0 && Core.gaugeFraction(-80.0) == -1.0)
    val e0 = Core.targetHz(TuningPreset.STANDARD, 0)
    check("2.9c inTune", Core.analyzePitch(e0 * 2.0.pow(2.9 / 1200.0), TunerSettings(), 0).inTune)
    check("3.1c not inTune", !Core.analyzePitch(e0 * 2.0.pow(3.1 / 1200.0), TunerSettings(), 0).inTune)

    // 12. lock-in tracker
    val in0 = Core.analyzePitch(e0, TunerSettings(), 0)
    val tr = LockInTracker()
    check("lock t=0", !tr.update(in0, 1000))
    check("lock t=250", !tr.update(in0, 1250))
    check("lock progress 0.5", abs(tr.holdProgress(1250) - 0.5) < 1e-9)
    check("lock t=499", !tr.update(in0, 1499))
    check("lock t=500 fires", tr.update(in0, 1500))
    check("lock once", !tr.update(in0, 1540))
    check("lock progress full", tr.holdProgress(1540) == 1.0)
    val flat0 = Core.analyzePitch(e0 * 2.0.pow(-10.0 / 1200.0), TunerSettings(), 0)
    check("flat resets", !tr.update(flat0, 1600) && tr.holdProgress(1600) == 0.0)
    check("restart 1700", !tr.update(in0, 1700))
    check("restart 2199", !tr.update(in0, 2199))
    check("restart 2200 fires", tr.update(in0, 2200))
    val in1 = Core.analyzePitch(Core.targetHz(TuningPreset.STANDARD, 1), TunerSettings(), 0)
    tr.reset()
    tr.update(in0, 0)
    tr.update(in0, 400)
    check("string change resets", !tr.update(in1, 440))
    check("new string 700", !tr.update(in1, 700))
    check("new string 940 fires", tr.update(in1, 940))
    tr.reset()
    tr.update(in0, 0)
    check("null resets", !tr.update(null, 300) && tr.holdProgress(300) == 0.0)

    // 13. next untuned
    check("next untuned 0→1", Core.nextUntuned(booleanArrayOf(true, false, false, false, false, false), 0) == 1)
    check("next untuned all tuned wraps", Core.nextUntuned(BooleanArray(6) { true }, 2) == 3)
    check("next untuned wraps to 0", Core.nextUntuned(booleanArrayOf(false, true, true, true, true, true), 4) == 0)
    val mask = 0b101010
    check("tunedCount", Core.tunedCount(mask) == 3)
    check("tunedArray", Core.tunedArray(mask).toList() == listOf(false, true, false, true, false, true))

    // 14. settings round trip
    val s = TunerSettings(lang = com.hosungna.guitartuner.Lang.KO, preset = TuningPreset.OPEN_D, autoDetect = false, a4 = 443.0, capo = 4, autoAdvance = true)
    val back = Core.settingsFromString(Core.settingsToString(s))
    check("settings roundtrip", back == s, back.toString())
    check("settings default", Core.settingsFromString(null) == TunerSettings())
    val bad = Core.settingsFromString("v1|lang=XX|preset=nope|a4=999|capo=99|auto=maybe")
    check("settings sanitised", bad.preset == TuningPreset.STANDARD && bad.a4 == 445.0 && bad.capo == 12 && bad.autoDetect)
    check("a4 clamp", Core.a4Clamp(400.0) == 432.0 && Core.a4Clamp(500.0) == 445.0)

    // 15. synthesized reference tone and chime
    for (i in 0 until 6) {
        val ref = ToneSynth.pluckReference(Core.STANDARD_HZ[i], 44100)
        check("ref len $i", ref.size == (44100 * 1.6).toInt())
        var peak = 0.0
        var finite = true
        for (v in ref) {
            if (v.isNaN() || v.isInfinite()) finite = false
            if (abs(v.toDouble()) > peak) peak = abs(v.toDouble())
        }
        check("ref peak $i", peak in 0.40..0.5001, "$peak")
        check("ref finite $i", finite)
        check("ref ends soft $i", abs(ref.last()) < 0.01, "${ref.last()}")
        val fr = YinPitchDetector(sampleRate = 44100).detect(ref.copyOfRange(0, 4096))
        check("ref pitch $i", fr != null && abs(Core.centsBetween(fr.frequencyHz, Core.STANDARD_HZ[i])) <= 1.5, "$fr")
        if (fr != null) track("ref tone $i", Core.centsBetween(fr.frequencyHz, Core.STANDARD_HZ[i]))
    }
    val chime = ToneSynth.lockChime(44100)
    check("chime len", chime.size == (44100 * 0.55).toInt())
    var chPeak = 0.0
    for (v in chime) if (abs(v.toDouble()) > chPeak) chPeak = abs(v.toDouble())
    check("chime gentle peak", chPeak in 0.2..0.4001, "$chPeak")
    check("chime ends soft", abs(chime.last()) < 0.005, "${chime.last()}")

    println("SpruceTune Kotlin engine harness (compiled Core.kt + Pitch.kt + ToneSynth.kt)")
    println("PASSED: $pass   FAILED: $fail")
    println("MAX CENT ERROR: " + String.format(java.util.Locale.US, "%+.3f", maxCentError) + "¢  ($maxCentErrorCase)")
    println("MAX CENT ERROR (clean waveforms): " + String.format(java.util.Locale.US, "%+.3f", maxCleanError) + "¢  ($maxCleanErrorCase)")
    for (line in failures.take(40)) println("  - $line")
    if (fail > 0) kotlin.system.exitProcess(1)
}
