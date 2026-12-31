package com.hosungna.guitartuner

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.math.max

/**
 * Live microphone → YIN pitch engine.
 *
 * AudioRecord (mono 16-bit PCM, 48 kHz preferred / 44.1 kHz fallback) is read in ~40 ms hops
 * (25 readings/s). A sliding 4096-sample window (~85 ms) is analysed by [YinPitchDetector];
 * voiced frequencies pass through a 3-sample [MedianFilter3]. Nothing is stored or uploaded:
 * raw PCM lives only in the ring buffer below and is discarded after each frame.
 *
 * [onFrame] is invoked on the capture thread with a voiced frame or null (silence/noise).
 */
class TunerAudioEngine {

    @Volatile
    var onFrame: ((PitchFrame?) -> Unit)? = null

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null

    var sampleRate: Int = 48000
        private set

    val isRunning: Boolean get() = running

    @SuppressLint("MissingPermission") // called only after RECORD_AUDIO is granted
    fun start(): Boolean {
        if (running) return true
        var rec: AudioRecord? = null
        var sr = 48000

        val rates = intArrayOf(48000, 44100)
        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        for (rate in rates) {
            val minBuf = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) continue
            for (source in sources) {
                var candidate: AudioRecord? = null
                try {
                    candidate = AudioRecord.Builder()
                        .setAudioSource(source)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(rate)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(max(minBuf * 2, 16384))
                        .build()
                    if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                        rec = candidate
                        sr = rate
                        break
                    } else {
                        candidate.release()
                    }
                } catch (_: Throwable) {
                    try {
                        candidate?.release()
                    } catch (_: Throwable) {
                    }
                }
            }
            if (rec != null) break
        }
        val r = rec ?: return false

        try {
            r.startRecording()
        } catch (_: Throwable) {
            r.release()
            return false
        }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            r.stop()
            r.release()
            return false
        }

        record = r
        sampleRate = sr
        running = true
        thread = Thread({ captureLoop(r, sr) }, "TunerAudio").apply { start() }
        return true
    }

    fun stop() {
        if (!running && record == null) return
        running = false
        try {
            record?.stop()
        } catch (_: Throwable) {
        }
        val t = thread
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(600)
            } catch (_: Throwable) {
            }
        }
        thread = null
        try {
            record?.release()
        } catch (_: Throwable) {
        }
        record = null
    }

    private fun captureLoop(r: AudioRecord, sr: Int) {
        val detector = YinPitchDetector(sampleRate = sr)
        val median = MedianFilter3()
        val rawLen = detector.rawFrameSize
        val ring = FloatArray(rawLen)
        val window = FloatArray(rawLen)
        val hop = max(256, sr / 25) // 40 ms → 25 readings/s
        val chunk = ShortArray(hop)
        var pos = 0
        var filled = 0

        while (running) {
            val n = try {
                r.read(chunk, 0, chunk.size)
            } catch (_: Throwable) {
                -1
            }
            if (n <= 0) {
                if (n < 0) break
                continue
            }
            for (i in 0 until n) {
                ring[pos] = chunk[i] / 32768.0f
                pos = (pos + 1) % rawLen
                if (filled < rawLen) filled++
            }
            if (filled < rawLen) continue

            for (i in 0 until rawLen) window[i] = ring[(pos + i) % rawLen]
            val frame = detector.detect(window)
            if (frame == null) {
                median.reset()
                onFrame?.invoke(null)
            } else {
                val smoothHz = median.push(frame.frequencyHz)
                onFrame?.invoke(frame.copy(frequencyHz = smoothHz))
            }
        }
    }
}

/** Plays synthesized reference tones and the lock-in chime (static AudioTrack, no files). */
class TonePlayer {
    private var track: AudioTrack? = null

    fun playPcm(samples: FloatArray, sampleRate: Int) {
        stop()
        if (samples.isEmpty()) return
        val shorts = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * 32000f).toInt().toShort()
        }
        try {
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(shorts.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            t.write(shorts, 0, shorts.size)
            t.play()
            track = t
        } catch (_: Throwable) {
        }
    }

    fun playReference(freqHz: Double, sampleRate: Int = 44100) {
        playPcm(ToneSynth.pluckReference(freqHz, sampleRate), sampleRate)
    }

    fun playChime(sampleRate: Int = 44100) {
        playPcm(ToneSynth.lockChime(sampleRate), sampleRate)
    }

    fun stop() {
        try {
            track?.stop()
        } catch (_: Throwable) {
        }
        try {
            track?.release()
        } catch (_: Throwable) {
        }
        track = null
    }
}
