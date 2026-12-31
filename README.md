# SpruceTune — Acoustic Guitar Tuner (Android)

A sleek dark-studio acoustic guitar tuner for Android (Kotlin + Jetpack Compose), package
`com.hosungna.guitartuner`, version `1.0.0` (versionCode `1`). 100% offline pitch detection:
audio is analyzed on the device and is never recorded or uploaded.

## Features

- **Top bar:** SpruceTune wordmark + instant **EN / 한국어** toggle (no app restart).
- **Meter card:** large detected note, live Hz readout, live signed cents readout
  (e.g. `-12¢` / `+4¢`), animated curved needle gauge (`FLAT ← 0 → SHARP`), and a clear cue:
  **Tighten ↑ / 감기**, **Loosen ↓ / 풀기**, **In tune ✓ / 정확함**.
- **Start / stop microphone** primary button; microphone permission is requested with a
  rationale dialog and a **Settings** recovery path when blocked.
- **Lock-in feedback:** pitch within **±3 cents for 0.5 s** → gentle synthesized chime,
  green flash glow, subtle haptic, string marked tuned (`X/6 tuned`), and optional
  **Auto-advance** to the next untuned string (default OFF).
- **Interactive acoustic guitar card:** Canvas-drawn spruce/rosewood guitar with tuning pegs
  **outside** the headstock (left: E2/A2/D3, right: G3/B3/E4 — no peg overlaps a string).
  Selected string + its matching peg are highlighted; tuned strings stay mint-green.
  Six string buttons (`6 E2`, `5 A2`, `4 D3`, `3 G3`, `2 B3`, `1 E4`) sit cleanly below the
  guitar body, followed by `Next string`, `♪ Play ref`, `Reset`.
- **Settings / presets (collapsible):** 6 tuning presets (`Standard`, `Drop D`, `Open G`,
  `Open D`, `Half-step down (E♭)`, `Chromatic`), Auto string detect vs Locked string,
  A4 calibration 432–445 Hz, capo 0–12 (shifts targets by 2^(capo/12)), Auto-advance toggle.
- **Bottom AdMob banner slot** (live AdMob IDs: app `ca-app-pub-2947983745736162~7872259618`, banner `ca-app-pub-2947983745736162/6559177947`) + privacy footer:
  “Audio is processed on your device. No recording or upload.”

## Pitch engine

- **YIN** (de Cheveigné & Kawahara 2002): 48 kHz / 44.1 kHz mono PCM → boxcar decimate ×2 →
  2048-sample analysis frame (85 ms of audio), difference function, cumulative mean normalized
  difference, first-dip threshold **0.15**, parabolic interpolation, range gate 55–1400 Hz.
- **Onset trim:** a 2 ms short-time RMS scan starts the difference sum where the sustained tone
  begins — removes the +3–4¢ sharp skew caused by a pluck's attack ramp inside the window.
- **RMS noise gate** (0.010) rejects silence/room hum; the aperiodicity limit (0.30) rejects
  white noise.
- **3-sample median filter** for rock-steady needle motion; 25 readings/s (40 ms hop).
- **ToneSynth.kt** (pure Kotlin): warm decaying plucked-string reference tone (♪ Play ref) and
  the gentle two-note lock-in chime. Nothing is stored or uploaded.

## Project layout

```
app/src/main/java/com/hosungna/guitartuner/
  Models.kt        Lang, TuningPreset, TunerSettings, Cue, PitchReading
  Core.kt          tuning math (presets, A4, capo, auto/locked, chromatic, cues, LockInTracker)
  Pitch.kt         YinPitchDetector + MedianFilter3 (pure Kotlin/JVM)
  ToneSynth.kt     reference tone + lock-in chime synthesis (pure Kotlin/JVM)
  Audio.kt         TunerAudioEngine (AudioRecord 48k/44.1k) + TonePlayer (AudioTrack)
  Theme.kt         dark studio palette (#111718 / #1A2224 / #A6F0A8 / #E6ECEB)
  GuitarArt.kt     GuitarGeometry + GuitarGraphic (Canvas) + NeedleGauge (Canvas)
  TunerScreen.kt   Compose UI (top bar, meter, guitar card, string buttons, settings, banner)
  MainActivity.kt  Activity, state, permission flow, live EN/한국어, lock-in, audio glue
app/src/main/res/  values (EN) + values-ko (KO), adaptive launcher icons
tools/pitch_test.py         synthetic waveform verification suite (Python port of the engine)
tools/Harness.kt            JVM harness against the compiled Kotlin engine
tools/run_kotlin_harness.sh compiles Core/Pitch/ToneSynth + Harness.kt and runs it
tools/make_icons.py         icons + Play feature graphic
tools/make_keystore.py      creates downloads/guitartuner-upload.p12 from the vault password
```

## Build

```bash
# Requires JDK 17 and the Android SDK (platform android-36, build-tools 36.0.0)
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew assembleDebug          # debug APK → app/build/outputs/apk/debug/app-debug.apk
./gradlew bundleRelease          # signed AAB when keystore.properties is present
```

GitHub Actions workflow: `.github/workflows/build.yml` (debug APK + release AAB artifacts).
For release builds copy `keystore.properties.example` → `keystore.properties` and fill it
from the vault (`GUITARTUNER_KEYSTORE_PASSWORD`, `GUITARTUNER_KEYSTORE_BASE64`; alias
`guitartuner`).

## Tests

```bash
python3 tools/pitch_test.py                 # 1242 checks — wave synthesis + ported YIN math + project hygiene
sh tools/run_kotlin_harness.sh              # 1059 checks — runs the compiled Kotlin engine on the same vectors
```

Covers all 6 open strings (E2 82.41 / A2 110.00 / D3 146.83 / G3 196.00 / B3 246.94 / E4 329.63 Hz)
at 44.1 kHz and 48 kHz, flat/sharp offsets (−25, −12, −2, 0, +2, +15, +30¢), A4 432/440/444,
capo 0/2/5/12, all 6 presets, chromatic notes, auto vs locked string, heavy-harmonic and noisy
waveforms, silence/hum/white-noise rejection, median filter, cue thresholds, 0.5 s lock-in
tracker, settings round-trip, synthesized reference tone and chime.

## Live AdMob IDs

| File | Where |
|---|---|
| `app/src/main/AndroidManifest.xml` | `com.google.android.gms.ads.APPLICATION_ID` meta-data — `ca-app-pub-2947983745736162~7872259618` |
| `app/src/main/java/com/hosungna/guitartuner/TunerScreen.kt` | `ADMOB_BANNER_UNIT_ID` — `ca-app-pub-2947983745736162/6559177947` |
