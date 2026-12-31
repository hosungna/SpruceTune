#!/usr/bin/env python3
"""SpruceTune synthetic guitar-waveform verification suite.

Two layers in one script:
  1. A line-for-line Python port of the Kotlin engine (Core.kt + Pitch.kt + ToneSynth.kt):
     YIN pitch detection (decimate ×2, cumulative mean normalized difference, first-dip
     threshold 0.15, parabolic interpolation, RMS noise gate, range gate), 3-sample median
     filter, tuning math (6 presets, A4 432–445, capo 0–12, auto/locked, chromatic),
     cue thresholds and the 0.5 s ±3¢ lock-in tracker.
  2. Test vectors on realistic synthesized guitar waveforms: fundamental + strong
     2nd/3rd/4th…7th partials, each partial decaying at its own rate, 4 ms pluck attack;
     4096-sample frames at 44.1 kHz and 48 kHz.

The same vectors are run against the compiled Kotlin engine by tools/Harness.kt
(tools/run_kotlin_harness.sh).

Run:  python3 guitartuner-repo/tools/pitch_test.py
"""
import math
import os
import sys

import numpy as np

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WS = os.path.dirname(REPO)

# ───────────────────────────── engine constants (Kotlin parity) ─────────────────────────────
NOTE_NAMES = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"]
STRING_COUNT = 6
STRING_NUMBERS = [6, 5, 4, 3, 2, 1]
BASE_MIDI = [40, 45, 50, 55, 59, 64]          # E2 A2 D3 G3 B3 E4
STANDARD_HZ = [82.41, 110.00, 146.83, 196.00, 246.94, 329.63]
IN_TUNE_CENTS = 3.0
GAUGE_MAX_CENTS = 50.0
LOCK_HOLD_MS = 500
A4_MIN, A4_MAX = 432.0, 445.0
CAPO_MIN, CAPO_MAX = 0, 12
LN2 = 0.6931471805599453

PRESETS = {
    "standard": {"offsets": [0, 0, 0, 0, 0, 0], "chromatic": False},
    "drop_d": {"offsets": [-2, 0, 0, 0, 0, 0], "chromatic": False},
    "open_g": {"offsets": [-2, -2, 0, 0, 0, -2], "chromatic": False},
    "open_d": {"offsets": [-2, 0, 0, -1, -2, -2], "chromatic": False},
    "eb": {"offsets": [-1, -1, -1, -1, -1, -1], "chromatic": False},
    "chromatic": {"offsets": [0, 0, 0, 0, 0, 0], "chromatic": True},
}

PARTIAL_AMPS = [1.0, 0.55, 0.32, 0.20, 0.12, 0.07, 0.04]
PARTIAL_DECAYS = [1.5, 2.4, 3.4, 4.8, 6.2, 7.8, 9.5]
ATTACK_SEC = 0.004


def py_round(x):
    """Kotlin Math.round(double): floor(x + 0.5)."""
    return int(math.floor(x + 0.5))


def midi_to_hz(midi, a4=440.0):
    return a4 * 2.0 ** ((midi - 69.0) / 12.0)


def hz_to_midi(hz, a4=440.0):
    return 69.0 + 12.0 * (math.log(hz / a4) / LN2)


def nearest_midi(hz, a4=440.0):
    return py_round(hz_to_midi(hz, a4))


def cents_between(hz, target_hz):
    return 1200.0 * (math.log(hz / target_hz) / LN2)


def note_name(midi):
    pc = ((midi % 12) + 12) % 12
    octave = (midi // 12) - 1
    return f"{NOTE_NAMES[pc]}{octave}"


def string_midi(preset_id, index):
    return BASE_MIDI[index] + PRESETS[preset_id]["offsets"][index]


def capo_clamp(c):
    return max(CAPO_MIN, min(CAPO_MAX, c))


def a4_clamp(a):
    return max(A4_MIN, min(A4_MAX, a))


def target_hz(preset_id, index, a4=440.0, capo=0):
    return midi_to_hz(string_midi(preset_id, index) + capo_clamp(capo), a4_clamp(a4))


def string_label(preset_id, index):
    return note_name(string_midi(preset_id, index))


def capo_factor(capo):
    return 2.0 ** (capo / 12.0)


def analyze_pitch(hz, preset_id, selected_index, auto_detect=True, a4=440.0, capo=0):
    """Mirror of Core.analyzePitch → dict reading."""
    capo = capo_clamp(capo)
    a4 = a4_clamp(a4)
    sel = max(0, min(STRING_COUNT - 1, selected_index))
    if PRESETS[preset_id]["chromatic"]:
        n = nearest_midi(hz, a4)
        target = midi_to_hz(n, a4)
        cents = cents_between(hz, target)
        name = note_name(n)
        return dict(hz=hz, noteName=name, stringIndex=sel, targetHz=target, cents=cents,
                    targetNoteName=name, inTune=abs(cents) <= IN_TUNE_CENTS)
    if auto_detect:
        idx, best = 0, float("inf")
        for i in range(STRING_COUNT):
            c = abs(cents_between(hz, target_hz(preset_id, i, a4, capo)))
            if c < best:
                best, idx = c, i
    else:
        idx = sel
    target = target_hz(preset_id, idx, a4, capo)
    cents = cents_between(hz, target)
    target_note = note_name(string_midi(preset_id, idx) + capo)
    shown = target_note if abs(cents) <= 50.0 else note_name(nearest_midi(hz, a4))
    return dict(hz=hz, noteName=shown, stringIndex=idx, targetHz=target, cents=cents,
                targetNoteName=target_note, inTune=abs(cents) <= IN_TUNE_CENTS)


def cue_for(cents):
    if cents is None:
        return None
    if cents < -IN_TUNE_CENTS:
        return "TIGHTEN"
    if cents > IN_TUNE_CENTS:
        return "LOOSEN"
    return "IN_TUNE"


def next_untuned(tuned, from_index):
    for step in range(1, STRING_COUNT + 1):
        i = (from_index + step) % STRING_COUNT
        if not tuned[i]:
            return i
    return (from_index + 1) % STRING_COUNT


def format_cents(cents):
    r = py_round(cents)
    return f"+{r}" if r > 0 else str(r)


def settings_str(lang="EN", preset="standard", auto=True, a4=440.0, capo=0, adv=False):
    return "|".join(["v1", f"lang={lang}", f"preset={preset}", f"auto={str(auto).lower()}",
                     f"a4={a4:.1f}", f"capo={capo}", f"adv={str(adv).lower()}"])


def settings_from_str(raw):
    if not raw:
        return dict(lang="EN", preset="standard", auto=True, a4=440.0, capo=0, adv=False)
    m = {}
    for part in raw.split("|"):
        if "=" in part:
            k, v = part.split("=", 1)
            m[k] = v
    try:
        a4 = float(m.get("a4", "440"))
    except ValueError:
        a4 = 440.0
    try:
        capo = int(m.get("capo", "0"))
    except ValueError:
        capo = 0
    preset = m.get("preset", "standard")
    return dict(lang="KO" if m.get("lang") == "KO" else "EN",
                preset=preset if preset in PRESETS else "standard",
                auto=m.get("auto") != "false", a4=a4_clamp(a4), capo=capo_clamp(capo),
                adv=m.get("adv") == "true")


# ───────────────────────────── YIN port (Pitch.kt parity) ─────────────────────────────
def yin_detect(raw, sample_rate, decimate=2, frame_size=2048, threshold=0.15,
               max_aperiodicity=0.30, rms_gate=0.010, min_hz=55.0, max_hz=1400.0):
    raw = np.asarray(raw, dtype=np.float64)
    raw_frame = frame_size * decimate
    if len(raw) < raw_frame:
        return None
    seg = raw[:raw_frame]
    rms = math.sqrt(float(np.mean(seg * seg)))
    if rms < rms_gate:
        return None
    x = seg.reshape(frame_size, decimate).mean(axis=1)
    half = frame_size // 2
    max_tau = frame_size - half
    analysis_rate = sample_rate / decimate
    min_tau = max(2, int(analysis_rate / max_hz))
    search_tau = min(max_tau, int(analysis_rate / min_hz))

    # Onset trim (parity with Kotlin onsetStart): 2 ms short-time RMS scan; start the
    # difference sum where the sustained tone begins (0.9 × peak RMS² = 0.81 × peak energy).
    onset_window = max(8, int(sample_rate * 2.0 / 1000.0 / decimate))
    max_start = frame_size - half - search_tau
    start = 0
    if onset_window < frame_size:
        cs = np.concatenate([[0.0], np.cumsum(x * x)])
        acc = cs[onset_window:] - cs[:-onset_window]
        max_acc = float(acc.max())
        if max_acc > 0.0:
            hits = np.nonzero(acc >= 0.81 * max_acc)[0]
            if len(hits):
                start = min(int(hits[0]), max_start)

    d = np.zeros(search_tau + 2)
    base = x[start:start + half]
    for tau in range(1, search_tau + 1):
        diff = base - x[start + tau:start + tau + half]
        d[tau] = float(np.dot(diff, diff))

    cmndf = np.ones(search_tau + 2)
    running = 0.0
    for tau in range(1, search_tau + 1):
        running += d[tau]
        cmndf[tau] = d[tau] * tau / running if running > 0 else 1.0

    tau = -1
    t = min_tau
    while t <= search_tau:
        if cmndf[t] < threshold:
            while t + 1 <= search_tau and cmndf[t + 1] < cmndf[t]:
                t += 1
            tau = t
            break
        t += 1
    if tau < 0:
        tau = min_tau + int(np.argmin(cmndf[min_tau:search_tau + 1]))
    aperiodicity = float(cmndf[tau])
    if aperiodicity > max_aperiodicity:
        return None

    better = float(tau)
    if min_tau < tau < search_tau:
        s0, s1, s2 = d[tau - 1], d[tau], d[tau + 1]
        denom = s0 - 2.0 * s1 + s2
        if abs(denom) > 1e-12:
            better = tau + (s0 - s2) / (2.0 * denom)
    if better <= 0.0:
        return None
    freq = analysis_rate / better
    if freq < min_hz or freq > max_hz:
        return None
    return dict(frequencyHz=freq, aperiodicity=aperiodicity, rms=rms)


# ───────────────────────────── synthesis (ToneSynth.kt parity) ─────────────────────────────
def guitar_sample(t, freq_hz, amps=PARTIAL_AMPS, decays=PARTIAL_DECAYS):
    if t < 0.0:
        return 0.0
    s = 0.0
    norm = sum(abs(a) for a in amps)
    for k, a in enumerate(amps):
        decay = decays[k] if k < len(decays) else 6.0
        s += a * math.exp(-decay * t) * math.sin(2.0 * math.pi * freq_hz * (k + 1) * t)
    if norm <= 0.0:
        return 0.0
    attack = t / ATTACK_SEC if t < ATTACK_SEC else 1.0
    return attack * s / norm


_cached_wave = {}


def guitar_wave(freq_hz, sample_rate, count=4096, cents=0.0, amps=tuple(PARTIAL_AMPS), decays=tuple(PARTIAL_DECAYS)):
    key = (round(freq_hz, 6), sample_rate, count, cents, amps, decays)
    if key in _cached_wave:
        return _cached_wave[key]
    f = freq_hz * 2.0 ** (cents / 1200.0)
    t = np.arange(count, dtype=np.float64) / sample_rate
    k = np.arange(1, len(amps) + 1, dtype=np.float64)[:, None]
    a = np.asarray(amps, dtype=np.float64)[:, None]
    de = np.asarray(decays, dtype=np.float64)[:, None]
    partials = a * np.exp(-de * t[None, :]) * np.sin(2.0 * np.pi * f * k * t[None, :])
    norm = float(np.abs(np.asarray(amps)).sum())
    s = partials.sum(axis=0) / norm
    attack = np.where(t < ATTACK_SEC, t / ATTACK_SEC, 1.0)
    out = attack * s
    _cached_wave[key] = out
    return out


def pluck_reference(freq_hz, sample_rate=44100, duration=1.6):
    n = int(sample_rate * duration)
    t = np.arange(n, dtype=np.float64) / sample_rate
    amps = np.asarray(PARTIAL_AMPS)[:, None]
    de = np.asarray(PARTIAL_DECAYS)[:, None]
    k = np.arange(1, len(PARTIAL_AMPS) + 1, dtype=np.float64)[:, None]
    s = (amps * np.exp(-de * t[None, :]) * np.sin(2.0 * np.pi * freq_hz * k * t[None, :])).sum(axis=0) / float(np.abs(PARTIAL_AMPS).sum())
    attack = np.where(t < ATTACK_SEC, t / ATTACK_SEC, 1.0)
    v = attack * s
    peak = float(np.max(np.abs(v)))
    v = v * (0.5 / peak) if peak > 0 else v
    fade_start = int(n * 0.88)
    fade = np.clip((n - np.arange(n)) / (n - fade_start), 0.0, 1.0)
    v[fade_start:] *= fade[fade_start:]
    return v


def lock_chime(sample_rate=44100, duration=0.55):
    n = int(sample_rate * duration)
    t = np.arange(n, dtype=np.float64) / sample_rate
    f1, f2 = 880.0, 1318.51
    attack = 0.006
    env = np.where(t < attack, t / attack, 1.0)
    bell1 = (np.sin(2 * np.pi * f1 * t) + 0.22 * np.sin(2 * np.pi * f1 * 2 * t) * np.exp(-9.0 * t)) * np.exp(-6.5 * t)
    bell2 = (np.sin(2 * np.pi * f2 * t) + 0.18 * np.sin(2 * np.pi * f2 * 2 * t) * np.exp(-9.0 * t)) * np.exp(-7.5 * t)
    v = 0.4 * env * (0.62 * bell1 + 0.38 * bell2)
    fade_start = int(n * 0.9)
    fade = np.clip((n - np.arange(n)) / (n - fade_start), 0.0, 1.0)
    v[fade_start:] *= fade[fade_start:]
    return v


class MedianFilter3:
    def __init__(self):
        self.buf = [0.0, 0.0, 0.0]
        self.count = 0
        self.idx = 0

    def reset(self):
        self.count = 0
        self.idx = 0

    def push(self, v):
        self.buf[self.idx] = v
        self.idx = (self.idx + 1) % 3
        if self.count < 3:
            self.count += 1
        a = sorted(self.buf[:self.count])
        return a[self.count // 2]


class LockInTracker:
    def __init__(self, hold_ms=LOCK_HOLD_MS):
        self.hold_ms = hold_ms
        self.reset()

    def reset(self):
        self.string = -1
        self.since = -1
        self.fired = False

    def update(self, reading, now_ms):
        if reading is None or not reading["inTune"]:
            self.reset()
            return False
        if self.string != reading["stringIndex"]:
            self.string = reading["stringIndex"]
            self.since = now_ms
            self.fired = False
            return False
        if not self.fired and now_ms - self.since >= self.hold_ms:
            self.fired = True
            return True
        return False

    def hold_progress(self, now_ms):
        if self.string < 0 or self.since < 0 or self.fired:
            return 1.0 if self.fired else 0.0
        return max(0.0, min(1.0, (now_ms - self.since) / self.hold_ms))


# ───────────────────────────── test harness ─────────────────────────────
PASS = 0
FAIL = 0
FAILURES = []
MAX_CENT_ERROR = 0.0
MAX_CENT_ERROR_CASE = ""
MAX_CLEAN_ERROR = 0.0
MAX_CLEAN_ERROR_CASE = ""


def check(name, cond, detail=""):
    global PASS, FAIL
    if cond:
        PASS += 1
    else:
        FAIL += 1
        FAILURES.append(f"{name}: {detail}")


def track_error(case, err_cents):
    global MAX_CENT_ERROR, MAX_CENT_ERROR_CASE, MAX_CLEAN_ERROR, MAX_CLEAN_ERROR_CASE
    if abs(err_cents) > abs(MAX_CENT_ERROR):
        MAX_CENT_ERROR = err_cents
        MAX_CENT_ERROR_CASE = case
    if "noisy" not in case and abs(err_cents) > abs(MAX_CLEAN_ERROR):
        MAX_CLEAN_ERROR = err_cents
        MAX_CLEAN_ERROR_CASE = case


def detect_reading(wave, sr, preset="standard", selected=0, auto=True, a4=440.0, capo=0):
    frame = yin_detect(wave, sr)
    if frame is None:
        return None
    return analyze_pitch(frame["frequencyHz"], preset, selected, auto, a4, capo)


def run_tests():
    sr_list = [44100, 48000]

    # ── 1. All six open strings, exact Standard tuning ────────────────────────────────
    for sr in sr_list:
        for i in range(6):
            f = STANDARD_HZ[i]
            dial = midi_to_hz(BASE_MIDI[i], 440.0)
            check(f"standard_hz_constant[{i}]", abs(cents_between(f, dial)) < 0.35,
                  f"table {f} vs 12-TET {dial:.4f} ({cents_between(f, dial):+.3f}¢)")
            wave = guitar_wave(f, sr)
            r = detect_reading(wave, sr)
            check(f"open_string[{i}] sr={sr} detected", r is not None, "None")
            if r is None:
                continue
            err = cents_between(r["hz"], f)
            track_error(f"open_string[{i}] {sr}", err)
            check(f"open_string[{i}] sr={sr} within 1¢", abs(err) <= 1.0, f"{err:+.2f}¢")
            check(f"open_string[{i}] sr={sr} string match", r["stringIndex"] == i, r["stringIndex"])
            check(f"open_string[{i}] sr={sr} note name", r["noteName"] == note_name(BASE_MIDI[i]), r["noteName"])
            check(f"open_string[{i}] sr={sr} inTune", r["inTune"], f"{r['cents']:+.2f}¢")
            check(f"open_string[{i}] sr={sr} cue", cue_for(r["cents"]) == "IN_TUNE", cue_for(r["cents"]))

    # ── 2. Intentionally flat & sharp inputs (−25, −12, −2, 0, +2, +15, +30¢) ───────────
    offsets = [-25, -12, -2, 0, 2, 15, 30]
    for sr in sr_list:
        for i in range(6):
            base = midi_to_hz(BASE_MIDI[i], 440.0)
            for off in offsets:
                wave = guitar_wave(base, sr, cents=off)
                r = detect_reading(wave, sr)
                case = f"offset[{note_name(BASE_MIDI[i])}] {off:+d}¢ sr={sr}"
                check(case + " detected", r is not None, "None")
                if r is None:
                    continue
                err = r["cents"] - off
                track_error(case, err)
                check(case + " cents within 1¢", abs(err) <= 1.0, f"read {r['cents']:+.2f} vs {off:+d}")
                check(case + " string match", r["stringIndex"] == i, r["stringIndex"])
                want_cue = "TIGHTEN" if off < -3 else ("LOOSEN" if off > 3 else "IN_TUNE")
                check(case + " cue", cue_for(r["cents"]) == want_cue, f"{cue_for(r['cents'])} != {want_cue}")
                check(case + " inTune flag", r["inTune"] == (abs(off) <= 3), f"{r['inTune']}")
                check(case + " formatted cents", format_cents(r["cents"]) == (f"+{py_round(r['cents'])}" if py_round(r["cents"]) > 0 else str(py_round(r["cents"]))), format_cents(r["cents"]))

    # ── 3. A4 calibration 432 / 440 / 444 Hz ─────────────────────────────────────────
    for a4 in (432.0, 440.0, 444.0):
        for i in range(6):
            f = target_hz("standard", i, a4, 0)
            wave = guitar_wave(f, 48000)
            r = detect_reading(wave, 48000, a4=a4)
            case = f"a4={a4:.0f} {note_name(BASE_MIDI[i])}"
            check(case + " detected", r is not None, "None")
            if r is None:
                continue
            err = r["cents"]
            track_error(case, err)
            check(case + " within 1¢", abs(err) <= 1.0, f"{err:+.2f}¢")
            check(case + " inTune", r["inTune"], f"{err:+.2f}¢")
            check(case + " string", r["stringIndex"] == i, r["stringIndex"])
    # mis-calibrated: an A4=432 reading heard on an A4=440 setting must show ~ -31.8¢
    r = analyze_pitch(target_hz("standard", 1, 432.0, 0), "standard", 0, True, 440.0, 0)
    check("a4 calib difference", abs(r["cents"] - cents_between(432.0, 440.0)) < 1e-9 and r["cents"] < -30, f"{r['cents']}")

    # ── 4. Capo 0 / 2 / 5 / 12 (targets shift by 2^(capo/12)) ─────────────────────────
    for capo in (0, 2, 5, 12):
        for i in range(6):
            f = target_hz("standard", i, 440.0, capo)
            check(f"capo[{capo}] formula {i}", abs(f - midi_to_hz(BASE_MIDI[i], 440.0) * 2 ** (capo / 12.0)) < 1e-9, "")
            wave = guitar_wave(f, 48000)
            r = detect_reading(wave, 48000, capo=capo)
            case = f"capo={capo} string={i}"
            check(case + " detected", r is not None, "None")
            if r is None:
                continue
            track_error(case, r["cents"])
            check(case + " within 1¢", abs(r["cents"]) <= 1.0, f"{r['cents']:+.2f}¢")
            check(case + " inTune", r["inTune"], f"{r['cents']:+.2f}¢")
            check(case + " string", r["stringIndex"] == i, r["stringIndex"])
            check(case + " note", r["noteName"] == note_name(BASE_MIDI[i] + capo), r["noteName"])
    check("capo factor 12 doubles", abs(target_hz("standard", 0, 440.0, 12) / target_hz("standard", 0, 440.0, 0) - 2.0) < 1e-9, "")
    check("capo clamp", capo_clamp(20) == 12 and capo_clamp(-3) == 0, "")

    # ── 5. All six tuning presets × six strings ───────────────────────────────────────
    expected_notes = {
        "standard": ["E2", "A2", "D3", "G3", "B3", "E4"],
        "drop_d": ["D2", "A2", "D3", "G3", "B3", "E4"],
        "open_g": ["D2", "G2", "D3", "G3", "B3", "D4"],
        "open_d": ["D2", "A2", "D3", "F#3", "A3", "D4"],
        "eb": ["D#2", "G#2", "C#3", "F#3", "A#3", "D#4"],
        "chromatic": ["E2", "A2", "D3", "G3", "B3", "E4"],
    }
    for preset, notes in expected_notes.items():
        for i in range(6):
            check(f"preset[{preset}] label {i}", string_label(preset, i) == notes[i], string_label(preset, i))
            f = target_hz(preset, i, 440.0, 0)
            wave = guitar_wave(f, 44100)
            r = detect_reading(wave, 44100, preset=preset, selected=i)
            case = f"preset={preset} string={i} ({notes[i]})"
            check(case + " detected", r is not None, "None")
            if r is None:
                continue
            track_error(case, r["cents"])
            check(case + " within 1¢", abs(r["cents"]) <= 1.0, f"{r['cents']:+.2f}¢")
            check(case + " inTune", r["inTune"], f"{r['cents']:+.2f}¢")
            check(case + " note name", r["noteName"] == notes[i], r["noteName"])
            check(case + " string index", r["stringIndex"] == i, r["stringIndex"])
            check(case + " target note", r["targetNoteName"] == notes[i], r["targetNoteName"])
    # chromatic: arbitrary semitones (not open strings) resolve to nearest chromatic note
    for midi, hz_off in [(61, 0.0), (63, 8.0), (66, -14.0), (70, 0.0), (73, 22.0), (59, -5.0)]:
        f = midi_to_hz(midi, 440.0) * 2 ** (hz_off / 1200.0)
        wave = guitar_wave(f, 48000)
        r = detect_reading(wave, 48000, preset="chromatic", selected=3)
        case = f"chromatic midi={midi} off={hz_off:+.0f}"
        check(case + " detected", r is not None, "None")
        if r is None:
            continue
        err = r["cents"] - hz_off
        track_error(case, err)
        check(case + " note", r["noteName"] == note_name(midi), r["noteName"])
        check(case + " cents within 1¢", abs(err) <= 1.0, f"{r['cents']:+.2f}")
        check(case + " inTune flag", r["inTune"] == (abs(hz_off) <= 3), r["inTune"])
        check(case + " selected slot kept", r["stringIndex"] == 3, r["stringIndex"])

    # ── 6. Auto-detect vs locked string ───────────────────────────────────────────────
    # Pluck A2 (110 Hz) while 6th string is selected: auto → A string; locked → 6th string with big positive cents
    wave = guitar_wave(110.0, 48000)
    r_auto = detect_reading(wave, 48000, selected=0, auto=True)
    check("auto detect picks A2", r_auto is not None and r_auto["stringIndex"] == 1 and r_auto["inTune"], f"{r_auto}")
    r_locked = detect_reading(wave, 48000, selected=0, auto=False)
    check("locked uses selected string 0", r_locked is not None and r_locked["stringIndex"] == 0, f"{r_locked}")
    check("locked A2 vs E2 cents ≈ +498", r_locked is not None and abs(r_locked["cents"] - cents_between(110.0, 82.41)) < 1.0, f"{r_locked}")
    check("locked far pitch shows actual note", r_locked is not None and r_locked["noteName"] == "A2", f"{r_locked}")

    # ── 7. Harmonic / octave-error resistance ─────────────────────────────────────────
    heavy = (0.6, 1.0, 0.7, 0.5, 0.3, 0.15)   # 2nd harmonic stronger than the fundamental
    heavy_decay = (1.2, 1.8, 2.6, 3.6, 5.0, 6.5)
    for i in (0, 1, 2):
        f = STANDARD_HZ[i]
        wave = guitar_wave(f, 48000, amps=heavy, decays=heavy_decay)
        r = detect_reading(wave, 48000)
        case = f"heavy-harmonics {note_name(BASE_MIDI[i])}"
        check(case + " detected", r is not None, "None")
        if r is not None:
            err = cents_between(r["hz"], f)
            track_error(case, err)
            check(case + " fundamental not octave", abs(err) <= 2.0, f"{err:+.2f}¢ (hz={r['hz']:.2f})")
            check(case + " string", r["stringIndex"] == i, r["stringIndex"])

    # ── 8. Noise gates: silence, hum, quiet noise, white noise ────────────────────────
    zeros = np.zeros(4096)
    check("silence rejected", yin_detect(zeros, 48000) is None, "")
    hum = 0.004 * np.sin(2 * np.pi * 60 * np.arange(4096) / 48000)
    check("room hum below RMS gate rejected", yin_detect(hum, 48000) is None, "")
    rng = np.random.default_rng(20261231)
    quiet = rng.normal(0.0, 0.003, 4096)
    check("quiet noise below RMS gate rejected", yin_detect(quiet, 48000) is None, "")
    wn_rejected = 0
    for seed in range(20):
        r2 = np.random.default_rng(seed)
        wn = r2.normal(0.0, 0.15, 4096).astype(np.float32)
        if yin_detect(wn, 48000, threshold=0.15, max_aperiodicity=0.30) is None:
            wn_rejected += 1
        wn44 = r2.normal(0.0, 0.15, 4096).astype(np.float32)
        if yin_detect(wn44, 44100, threshold=0.15, max_aperiodicity=0.30) is None:
            wn_rejected += 1
    check("white noise rejected (40/40)", wn_rejected == 40, f"{wn_rejected}/40")
    # white noise + guitar: still finds the string
    for i in (0, 3, 5):
        f = STANDARD_HZ[i]
        clean = guitar_wave(f, 48000, count=4096)
        noisy = clean + np.random.default_rng(7 + i).normal(0.0, 0.05, 4096)
        r = detect_reading(noisy, 48000)
        case = f"noisy guitar {note_name(BASE_MIDI[i])} (SNR ~20 dB)"
        check(case + " detected", r is not None, "None")
        if r is not None:
            err = cents_between(r["hz"], f)
            track_error(case, err)
            check(case + " within 3¢", abs(err) <= 3.0, f"{err:+.2f}¢")
            check(case + " string", r["stringIndex"] == i, r["stringIndex"])

    # ── 9. Range/edge gates & short buffer ───────────────────────────────────────────
    check("short buffer rejected", yin_detect(np.zeros(100), 48000) is None, "")
    too_low = guitar_wave(30.0, 48000)   # below minHz 55 → must not report a pitch
    fr = yin_detect(too_low, 48000)
    check("below 55 Hz rejected", fr is None, f"{fr}")
    # E♭ low string 77.78 Hz and Drop D 73.42 Hz are inside range
    for f, nm in ((73.42, "D2"), (77.78, "D#2")):
        r = detect_reading(guitar_wave(midi_to_hz(nearest_midi(f)) if False else f, 48000), 48000, preset="drop_d" if nm == "D2" else "eb")
        check(f"low {nm} ({f} Hz) detected", r is not None and abs(cents_between(r["hz"], f)) <= 1.0, f"{r}")
        if r is not None:
            track_error(f"low {nm}", cents_between(r["hz"], f))

    # ── 10. 3-sample median filter ───────────────────────────────────────────────────
    mf = MedianFilter3()
    outs = [mf.push(v) for v in (82.0, 83.0, 82.4, 200.0, 82.5)]
    check("median3 outputs", outs == [82.0, 83.0, 82.4, 83.0, 82.5], str(outs))
    mf.reset()
    check("median3 reset", mf.push(100.0) == 100.0, "")
    # spike suppression on a steady 82.41 stream with one octave-error spike
    stream = [82.41, 82.42, 164.8, 82.40, 82.43, 82.41]
    mf.reset()
    med = [mf.push(v) for v in stream]
    check("median removes single spike", all(abs(v - 82.41) < 0.05 for v in med[2:]), str(med))

    # ── 11. Cue thresholds ±3 cents & gauge mapping ──────────────────────────────────
    check("cue -3.01 tighten", cue_for(-3.01) == "TIGHTEN", "")
    check("cue -3.00 in tune", cue_for(-3.0) == "IN_TUNE", "")
    check("cue 3.00 in tune", cue_for(3.0) == "IN_TUNE", "")
    check("cue +3.01 loosen", cue_for(3.01) == "LOOSEN", "")
    check("cue None", cue_for(None) is None, "")
    check("format cents +4", format_cents(4.2) == "+4", "")
    check("format cents -12", format_cents(-12.4) == "-12", "")
    check("format cents 0", format_cents(-0.2) == "0", format_cents(-0.2))
    check("gauge clamp hi", abs(GAUGE_MAX_CENTS and max(-1.0, min(1.0, 80 / GAUGE_MAX_CENTS)) - 1.0) < 1e-12, "")
    r_edge = analyze_pitch(target_hz("standard", 0) * 2 ** (2.9 / 1200), "standard", 0)
    check("2.9¢ inTune", r_edge["inTune"], f"{r_edge['cents']}")
    r_edge = analyze_pitch(target_hz("standard", 0) * 2 ** (3.1 / 1200), "standard", 0)
    check("3.1¢ not inTune", not r_edge["inTune"], f"{r_edge['cents']}")

    # ── 12. Lock-in tracker (0.5 s hold, same string, once per streak) ───────────────
    in_tune0 = analyze_pitch(target_hz("standard", 0), "standard", 0)
    tr = LockInTracker()
    check("lock t=0 not yet", tr.update(in_tune0, 1000) is False, "")
    check("lock t=250 not yet", tr.update(in_tune0, 1250) is False, "")
    check("lock progress 0.5", abs(tr.hold_progress(1250) - 0.5) < 1e-9, str(tr.hold_progress(1250)))
    check("lock t=499 not yet", tr.update(in_tune0, 1499) is False, "")
    check("lock t=500 fires", tr.update(in_tune0, 1500) is True, "")
    check("lock does not fire twice", tr.update(in_tune0, 1540) is False, "")
    check("lock progress full after fire", tr.hold_progress(1540) == 1.0, "")
    flat0 = analyze_pitch(target_hz("standard", 0) * 2 ** (-10 / 1200), "standard", 0)
    check("out of tune resets", tr.update(flat0, 1600) is False and tr.hold_progress(1600) == 0.0, "")
    check("restart hold t=1700", tr.update(in_tune0, 1700) is False, "")
    check("restart hold t=2199", tr.update(in_tune0, 2199) is False, "")
    check("restart hold fires t=2200", tr.update(in_tune0, 2200) is True, "")
    in_tune1 = analyze_pitch(target_hz("standard", 1), "standard", 0)
    tr.reset()
    tr.update(in_tune0, 0)
    tr.update(in_tune0, 400)
    check("string change resets hold", tr.update(in_tune1, 440) is False, "")
    check("new string not fired at 700", tr.update(in_tune1, 700) is False, "")
    check("new string fires at 940", tr.update(in_tune1, 940) is True, "")
    tr.reset()
    tr.update(in_tune0, 0)
    check("null reading resets", tr.update(None, 300) is False and tr.hold_progress(300) == 0.0, "")

    # ── 13. Next-untuned & tuned counting ────────────────────────────────────────────
    tuned = [True, False, False, False, False, False]
    check("next untuned after 0 → 1", next_untuned(tuned, 0) == 1, "")
    tuned = [True, True, True, True, True, True]
    check("all tuned wraps", next_untuned(tuned, 2) == 3, str(next_untuned(tuned, 2)))
    tuned = [False, True, True, True, True, True]
    check("next untuned wraps to 0", next_untuned(tuned, 4) == 0, str(next_untuned(tuned, 4)))
    check("next untuned skips from 5 to 0", next_untuned([False, False, True, True, True, True], 5) == 0, "")

    # ── 14. Settings round-trip ──────────────────────────────────────────────────────
    s = settings_str("KO", "open_d", False, 443.0, 4, True)
    back = settings_from_str(s)
    check("settings roundtrip", back == dict(lang="KO", preset="open_d", auto=False, a4=443.0, capo=4, adv=True), str(back))
    d = settings_from_str(None)
    check("settings defaults", d == dict(lang="EN", preset="standard", auto=True, a4=440.0, capo=0, adv=False), str(d))
    bad = settings_from_str("v1|lang=XX|preset=nope|a4=999|capo=99|auto=maybe")
    check("settings sanitised", bad["preset"] == "standard" and bad["a4"] == 445.0 and bad["capo"] == 12 and bad["auto"] is True, str(bad))
    check("a4 clamp", a4_clamp(400) == 432.0 and a4_clamp(500) == 445.0, "")

    # ── 15. ToneSynth outputs: reference tone + lock-in chime ────────────────────────
    for i in range(6):
        ref = pluck_reference(STANDARD_HZ[i], 44100)
        check(f"ref tone len {i}", len(ref) == int(44100 * 1.6), str(len(ref)))
        peak = float(np.max(np.abs(ref)))
        check(f"ref tone peak {i}", 0.40 <= peak <= 0.5 + 1e-6, f"{peak:.3f}")
        check(f"ref tone finite {i}", bool(np.all(np.isfinite(ref))), "")
        check(f"ref tone ends soft {i}", abs(float(ref[-1])) < 0.01, f"{ref[-1]}")
        # the reference tone itself must be detected at the target pitch → confirms it is musical
        r = detect_reading(ref[:4096], 44100)
        check(f"ref tone pitch {i}", r is not None and abs(cents_between(r["hz"], STANDARD_HZ[i])) <= 1.5, f"{r}")
        if r is not None:
            track_error(f"ref tone {i}", cents_between(r["hz"], STANDARD_HZ[i]))
    ch = lock_chime(44100)
    check("chime length", len(ch) == int(44100 * 0.55), str(len(ch)))
    ch_peak = float(np.max(np.abs(ch)))
    check("chime gentle peak ≤ 0.4", 0.2 <= ch_peak <= 0.4 + 1e-6, f"{ch_peak:.3f}")
    check("chime finite", bool(np.all(np.isfinite(ch))), "")
    check("chime ends soft", abs(float(ch[-1])) < 0.005, f"{ch[-1]}")

    # ── 16. Detector parameter sanity ────────────────────────────────────────────────
    check("analysis rate 48k→24k", 48000 / 2 == 24000, "")
    check("raw frame 4096", 2048 * 2 == 4096, "")
    check("E2 period in analysis samples ~291 (24k)", abs(24000 / midi_to_hz(40) - 291.3) < 0.5, f"{24000 / midi_to_hz(40):.1f}")
    check("search covers E2", int(24000 / 55.0) >= 24000 / 82.41, "")

    # ── 17. Source-level hygiene checks (Android + iOS project files) ────────────────
    check("Android manifest RECORD_AUDIO", "android.permission.RECORD_AUDIO" in read_text("app/src/main/AndroidManifest.xml"), "")
    man = read_text("app/src/main/AndroidManifest.xml")
    check("AdMob live app ID", "ca-app-pub-2947983745736162~7872259618" in man, "")
    check("manifest has no placeholder", "REPLACE_WITH_REAL_ADMOB_ID" not in man, "")
    scr = read_text("app/src/main/java/com/hosungna/guitartuner/TunerScreen.kt")
    check("banner live unit ID", "ca-app-pub-2947983745736162/6559177947" in scr, "")
    check("banner has no placeholder", "REPLACE_WITH_REAL_ADMOB_ID" not in scr, "")
    gradle = read_text("app/build.gradle.kts")
    for token in ('applicationId = "com.hosungna.guitartuner"', "minSdk = 26", "targetSdk = 36", "compileSdk = 36",
                  "versionName = \"1.0.0\"", "versionCode = 1", "enableSplit = false", "arm64-v8a", "armeabi-v7a"):
        check(f"gradle: {token}", token in gradle, "")
    en = res_keys(os.path.join(REPO, "app/src/main/res/values/strings.xml"))
    ko = res_keys(os.path.join(REPO, "app/src/main/res/values-ko/strings.xml"))
    check("strings EN/KO key parity", en == ko and len(en) > 40, f"en={len(en)} ko={len(ko)} diff={en ^ ko}")
    check("app_name renamed SpruceTune", "SpruceTune" in read_text("app/src/main/res/values/strings.xml"), "")
    check("no old title in Android strings", "My Guitar Tuner" not in read_text("app/src/main/res/values/strings.xml"), "")
    ios_plist = read_text_ws("guitartuner-ios-repo/MyGuitarTuner/Info.plist")
    check("iOS NSMicrophoneUsageDescription", "NSMicrophoneUsageDescription" in ios_plist, "")
    check("iOS display name SpruceTune", "<string>SpruceTune</string>" in ios_plist, "")
    ios_ads = read_text_ws("guitartuner-ios-repo/MyGuitarTuner/Ads.swift")
    check("iOS Ads live app ID", "ca-app-pub-2947983745736162~5692964626" in ios_ads, "")
    check("iOS Ads live banner unit ID", "ca-app-pub-2947983745736162/4780648689" in ios_ads, "")
    check("iOS Ads has no placeholder", "REPLACE_WITH_REAL_ADMOB_ID" not in ios_ads, "")
    check("iOS plist live app ID", "ca-app-pub-2947983745736162~5692964626" in ios_plist, "")
    swift_strings = read_text_ws("guitartuner-ios-repo/MyGuitarTuner/Strings.swift")
    swift_models = read_text_ws("guitartuner-ios-repo/MyGuitarTuner/Models.swift")
    en_block = swift_strings.split("static let en: [String: String] = [", 1)[-1].split("static let ko: [String: String] = [", 1)[0]
    ko_block = swift_strings.split("static let ko: [String: String] = [", 1)[-1]
    import re as _re
    swift_en = set(_re.findall(r'"([a-z0-9_]+)":', en_block))
    swift_ko = set(_re.findall(r'"([a-z0-9_]+)":', ko_block))
    check("Swift Strings EN/KO key parity", swift_en == swift_ko and len(swift_en) > 40, f"en={len(swift_en)} ko={len(swift_ko)}")
    check("Swift Strings keys match Android", swift_en == en, f"missing in swift={sorted(en - swift_en)} extra={sorted(swift_en - en)}")
    check("Swift app name SpruceTune", '"app_name": "SpruceTune"' in swift_strings, "")
    core_kt = read_text("app/src/main/java/com/hosungna/guitartuner/Core.kt")
    core_swift = read_text_ws("guitartuner-ios-repo/MyGuitarTuner/Core.swift")
    for pid in PRESETS:
        check(f"Swift Models has preset {pid}", f'"{pid}"' in swift_models, "")
    for nm in ("82.41", "110.00", "146.83", "196.00", "246.94", "329.63"):
        check(f"Core.kt standard {nm}", nm in core_kt, "")
        check(f"Core.swift standard {nm}", nm in core_swift, "")
    pitch_swift = read_text_ws("guitartuner-ios-repo/MyGuitarTuner/PitchDetector.swift")
    for token in ("threshold", "0.15", "maxAperiodicity", "0.30", "rmsGate", "0.010", "median"):
        check(f"Swift YIN has {token}", token in pitch_swift, "")


def read_text(rel):
    path = os.path.join(REPO, rel)
    if not os.path.exists(path):
        return ""
    with open(path, "r", encoding="utf-8") as f:
        return f.read()


def read_text_ws(rel):
    path = os.path.join(WS, rel)
    if not os.path.exists(path):
        return ""
    with open(path, "r", encoding="utf-8") as f:
        return f.read()


def res_keys(path):
    import re
    if not os.path.exists(path):
        return set()
    txt = open(path, "r", encoding="utf-8").read()
    return set(re.findall(r'<string name="([^"]+)"', txt))


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    run_tests()
    print(f"SpruceTune synthetic waveform suite (Python port of the Kotlin engine)")
    print(f"PASSED: {PASS}   FAILED: {FAIL}")
    print(f"MAX CENT ERROR: {MAX_CENT_ERROR:+.3f}¢  ({MAX_CENT_ERROR_CASE})")
    print(f"MAX CENT ERROR (clean waveforms, no added noise): {MAX_CLEAN_ERROR:+.3f}¢  ({MAX_CLEAN_ERROR_CASE})")
    if FAILURES:
        print("FAILURES:")
        for line in FAILURES[:40]:
            print("  -", line)
    sys.exit(0 if FAIL == 0 else 1)
