package com.example.engine

import com.example.model.AudioMixSettings
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Pure Kotlin PCM DSP utilities for dual-track audio mixing, resampling, auto-ducking,
 * fade-out shaping, and soft-clipping limiting.
 */
object AudioMixMath {

    const val TARGET_SAMPLE_RATE = 44_100

    /**
     * Converts interleaved PCM-16 samples from arbitrary channel count and sample rate
     * to mono 44.1 kHz PCM-16 via linear interpolation.
     */
    fun resampleToMono(
        interleavedPcm: ShortArray,
        sourceSampleRate: Int,
        sourceChannels: Int,
        targetSampleRate: Int = TARGET_SAMPLE_RATE,
    ): ShortArray {
        val channels = sourceChannels.coerceAtLeast(1)
        val srcFrames = interleavedPcm.size / channels
        if (srcFrames <= 0 || sourceSampleRate <= 0) return ShortArray(0)

        // Downmix to mono floats
        val mono = FloatArray(srcFrames)
        if (channels == 1) {
            for (i in 0 until srcFrames) {
                mono[i] = interleavedPcm[i] / 32768f
            }
        } else {
            val invCh = 1f / channels
            for (i in 0 until srcFrames) {
                var sum = 0f
                val base = i * channels
                for (c in 0 until channels) {
                    sum += interleavedPcm[base + c]
                }
                mono[i] = (sum * invCh) / 32768f
            }
        }

        if (sourceSampleRate == targetSampleRate) {
            return ShortArray(srcFrames) { i ->
                (mono[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
            }
        }

        val ratio = sourceSampleRate.toDouble() / targetSampleRate.toDouble()
        val outFrames = ((srcFrames.toDouble() / ratio).toInt()).coerceAtLeast(1)
        val out = ShortArray(outFrames)
        for (i in 0 until outFrames) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = (idx0 + 1).coerceAtMost(srcFrames - 1)
            val frac = (srcPos - idx0).toFloat()
            val sample = mono[idx0] * (1f - frac) + mono[idx1] * frac
            out[i] = (sample * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    /**
     * Mixes voiceover PCM and background score PCM with independent volume gains,
     * optional music looping, smooth auto-ducking, fade-out tail, and soft-clipping limiter.
     */
    fun mixTracks(
        voicePcm: ShortArray?,
        scorePcm: ShortArray?,
        outputSampleCount: Int,
        mix: AudioMixSettings,
        loopScore: Boolean,
        fadeOutScore: Boolean,
        sampleRate: Int = TARGET_SAMPLE_RATE,
    ): ShortArray {
        val count = outputSampleCount.coerceAtLeast(0)
        if (count == 0) return ShortArray(0)

        val output = ShortArray(count)
        val voiceGain = mix.effectiveVoiceGain.toDouble()
        val scoreGain = mix.effectiveScoreGain.toDouble()
        val hasVoice = voicePcm != null && voicePcm.isNotEmpty() && voiceGain > 0.0001
        val hasScore = scorePcm != null && scorePcm.isNotEmpty() && scoreGain > 0.0001

        if (!hasVoice && !hasScore) return output

        val fadeSamples = if (fadeOutScore) (sampleRate * 1.4).toInt().coerceAtMost(count / 2) else 0
        val fadeStartIndex = count - fadeSamples

        // Smooth envelope follower for optional auto-ducking
        var voiceEnvelope = 0.0
        var duckGain = 1.0
        val attackCoeff = 0.003
        val releaseCoeff = 0.00025

        for (i in 0 until count) {
            val vRaw = if (hasVoice && i < voicePcm!!.size) voicePcm[i] / 32768.0 else 0.0
            val vScaled = vRaw * voiceGain

            if (mix.autoDucking && hasVoice) {
                val level = abs(vRaw)
                voiceEnvelope = if (level > voiceEnvelope) {
                    voiceEnvelope + (level - voiceEnvelope) * 0.02
                } else {
                    voiceEnvelope + (level - voiceEnvelope) * 0.0008
                }
                val targetDuck = if (voiceEnvelope > 0.035) 0.35 else 1.0
                val coeff = if (targetDuck < duckGain) attackCoeff else releaseCoeff
                duckGain += (targetDuck - duckGain) * coeff
            } else {
                duckGain = 1.0
            }

            val sRaw = if (hasScore) {
                val scoreLen = scorePcm!!.size
                val scoreIdx = if (loopScore) i % scoreLen else i
                if (scoreIdx < scoreLen) scorePcm[scoreIdx] / 32768.0 else 0.0
            } else {
                0.0
            }

            val fadeMult = if (fadeSamples > 0 && i >= fadeStartIndex) {
                ((count - i).toDouble() / fadeSamples.toDouble()).coerceIn(0.0, 1.0)
            } else {
                1.0
            }

            val sScaled = sRaw * scoreGain * duckGain * fadeMult
            val summed = vScaled + sScaled
            val limited = if (summed > -0.94 && summed < 0.94) summed else tanh(summed)
            output[i] = (limited * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort()
        }

        return output
    }
}
