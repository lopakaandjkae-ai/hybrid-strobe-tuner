package com.tuner.hybrid

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val RATE = 44100
private const val LENGTH = 4096      // analysis window, about 93 ms
private const val HOP = 1024         // new samples per reading (about 43 a second)
private const val GATE = 0.0008      // RMS noise gate (lower = more sensitive)
private const val THRESHOLD = 0.18f  // YIN confidence
private const val MIN_HZ = 27.5f
private const val MAX_HZ = 1220f

class PitchDetector {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val _pitch = MutableStateFlow<Float?>(null)
    val pitch = _pitch.asStateFlow()

    /** Caller must hold RECORD_AUDIO. */
    @SuppressLint("MissingPermission")
    fun start() {
        if (job?.isActive == true) return
        val previous = job
        job = scope.launch {
            previous?.join() // let the old recorder release the mic
            val min = AudioRecord.getMinBufferSize(
                RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (min <= 0) return@launch
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(min, LENGTH * 4)
            )
            try {
                if (record.state != AudioRecord.STATE_INITIALIZED) return@launch
                record.startRecording()
                val window = FloatArray(LENGTH)
                val chunk = ShortArray(HOP)
                val recent = ArrayDeque<Float>()
                var misses = 0
                var smooth = 0f    // value shown on screen
                var candidate = 0f // possible new note
                var seen = 0
                while (isActive) {
                    val n = record.read(chunk, 0, HOP)
                    if (n <= 0) break
                    window.copyInto(window, 0, n, LENGTH)
                    for (i in 0 until n) window[LENGTH - n + i] = chunk[i] / 32768f
                    val hz = detect(window)
                    if (hz == null) {
                        if (++misses >= 150) {
                            recent.clear()
                            _pitch.value = null
                        }
                        continue
                    }
                    misses = 0
                    // Only switch notes once the new pitch repeats, so stray readings are ignored
                    if (recent.isNotEmpty() && abs(hz / smooth - 1f) > 0.03f) {
                        seen = if (seen > 0 && abs(hz / candidate - 1f) <= 0.03f) seen + 1 else 1
                        candidate = hz
                        if (seen < 4) continue
                        recent.clear()
                    }
                    seen = 0
                    val fresh = recent.isEmpty()
                    recent.addLast(hz)
                    if (recent.size > 7) recent.removeFirst()
                    val median = recent.sorted()[recent.size / 2]
                    // Ease toward the new value instead of jumping to it
                    smooth = if (fresh) median else smooth + 0.2f * (median - smooth)
                    _pitch.value = smooth
                }
            } finally {
                record.release()
                _pitch.value = null
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun release() {
        scope.cancel()
    }

    private fun detect(x: FloatArray): Float? {
        val length = x.size
        val tauMax = length / 2
        val minTau = (RATE / MAX_HZ).toInt()
        val maxTau = (RATE / MIN_HZ).toInt() + 1
        if (length < 2 || maxTau >= tauMax) return null

        var energy = 0.0
        for (s in x) energy += s * s
        if (sqrt(energy / length) < GATE) return null

        // i < tauMax and tau <= maxTau < tauMax, so i + tau < 2 * tauMax <= length
        val diff = FloatArray(maxTau + 1)
        val norm = FloatArray(maxTau + 1) { 1f }
        var sum = 0f
        for (tau in 1..maxTau) {
            var d = 0f
            for (i in 0 until tauMax) {
                val delta = x[i] - x[i + tau]
                d += delta * delta
            }
            diff[tau] = d
            sum += d
            if (sum > 0f) norm[tau] = d * tau / sum
        }

        var tau = minTau
        while (tau < maxTau && norm[tau] >= THRESHOLD) tau++
        if (tau >= maxTau) return null
        while (tau + 1 < maxTau && norm[tau + 1] < norm[tau]) tau++

        // Parabolic interpolation for sub-sample (fraction of a cent) accuracy
        val a = diff[tau - 1]
        val b = diff[tau]
        val c = diff[tau + 1]
        val curve = a - 2 * b + c
        val shift = if (curve > 0f) (0.5f * (a - c) / curve).coerceIn(-1f, 1f) else 0f
        val hz = RATE / (tau + shift)
        return hz.takeIf { it in MIN_HZ..MAX_HZ }
    }
}
