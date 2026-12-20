package com.karen.karaoke.tv

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

object SoundboardSynth {
    private const val SAMPLE_RATE = 48000

    fun generateSfx(type: String): ShortArray {
        return when (type.lowercase()) {
            "airhorn" -> generateAirhorn()
            "applause" -> generateApplause()
            "cheer" -> generateCheer()
            "drumroll" -> generateDrumroll()
            else -> generateBeep()
        }
    }

    private fun generateAirhorn(): ShortArray {
        val durationSec = 0.85
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        val freqs = doubleArrayOf(466.16, 587.33, 698.46)
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = when {
                t < 0.03 -> t / 0.03
                t > 0.70 -> (durationSec - t) / 0.15
                else -> 1.0
            }.coerceIn(0.0, 1.0)
            var sum = 0.0
            for (f in freqs) {
                val s1 = sin(2.0 * PI * f * t)
                val s2 = 0.45 * sin(2.0 * PI * (f * 2.0) * t)
                val s3 = 0.25 * sin(2.0 * PI * (f * 3.0) * t)
                sum += (s1 + s2 + s3)
            }
            out[i] = (sum / freqs.size * 11000.0 * env).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun generateApplause(): ShortArray {
        val durationSec = 1.6
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        val rng = Random(42)
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = when {
                t < 0.15 -> t / 0.15
                t > 1.1 -> (durationSec - t) / 0.5
                else -> 1.0
            }.coerceIn(0.0, 1.0)
            val clapMod = 0.55 + 0.45 * sin(2.0 * PI * 11.5 * t) * sin(2.0 * PI * 7.3 * t)
            val white = rng.nextDouble(-1.0, 1.0)
            out[i] = (white * clapMod * env * 14000.0).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun generateCheer(): ShortArray {
        val durationSec = 1.3
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        val rng = Random(99)
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = sin(PI * (t / durationSec).coerceIn(0.0, 1.0))
            val sweepFreq = 520.0 + 380.0 * sin(PI * (t / durationSec))
            val tone = sin(2.0 * PI * sweepFreq * t) + 0.5 * sin(2.0 * PI * (sweepFreq * 1.25) * t)
            val crowd = rng.nextDouble(-0.6, 0.6)
            out[i] = ((tone * 0.55 + crowd * 0.45) * env * 13000.0).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun generateDrumroll(): ShortArray {
        val durationSec = 1.2
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        val rng = Random(7)
        val hitInterval = SAMPLE_RATE / 18
        for (i in 0 until total) {
            val posInHit = i % hitInterval
            val hitEnv = exp(-posInHit.toDouble() / (SAMPLE_RATE * 0.018))
            val globalEnv = (0.35 + 0.65 * (i.toDouble() / total))
            val body = sin(2.0 * PI * 165.0 * (posInHit.toDouble() / SAMPLE_RATE))
            val snare = rng.nextDouble(-1.0, 1.0)
            out[i] = ((body * 0.4 + snare * 0.6) * hitEnv * globalEnv * 16000.0)
                .toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun generateBeep(): ShortArray {
        val total = SAMPLE_RATE / 5
        return ShortArray(total) { i ->
            (sin(2.0 * PI * 880.0 * i / SAMPLE_RATE) * 10000).toInt().toShort()
        }
    }
}
