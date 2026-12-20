package com.karen.karaoke.mic

import kotlin.math.tanh

/**
 * Real-time zero-allocation vocal DSP processor:
 * - High-frequency vocal presence crispness filter (cuts through Bluetooth SBC/AAC compression cleanly)
 * - Preamp gain + dual-tap hall echo + smooth saturation limiter
 */
class VocalDspProcessor(sampleRate: Int = 48000) {
    private val bufferSize = (sampleRate * 0.35).toInt()
    private val delayLine = FloatArray(bufferSize)
    private var writePos = 0

    private val tap1Offset = (sampleRate * 0.17).toInt()
    private val tap2Offset = (sampleRate * 0.29).toInt()

    private var prevSample = 0f

    @Volatile
    var gain: Float = 1.2f

    @Volatile
    var echoMix: Float = 0.30f

    fun processInPlace(samples: ShortArray) {
        val g = gain
        val mix = echoMix
        val feedback = 0.34f
        var lastIn = prevSample

        for (i in samples.indices) {
            val raw = (samples[i].toFloat() / 32768f) * g
            // Subtle high-presence lift (+2.5dB transient edge) so vocals feel immediate on Bluetooth speakers
            val crisp = raw + 0.22f * (raw - lastIn)
            lastIn = raw

            var readPos1 = writePos - tap1Offset
            if (readPos1 < 0) readPos1 += bufferSize

            var readPos2 = writePos - tap2Offset
            if (readPos2 < 0) readPos2 += bufferSize

            val delayed = delayLine[readPos1] * 0.68f + delayLine[readPos2] * 0.32f
            delayLine[writePos] = (crisp + delayed * feedback).coerceIn(-1.2f, 1.2f)

            writePos++
            if (writePos >= bufferSize) writePos = 0

            val combined = crisp + delayed * mix
            val limited = tanh(combined.toDouble()).toFloat()
            samples[i] = (limited * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        prevSample = lastIn
    }
}
