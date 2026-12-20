package com.deezertui.android.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.deezertui.android.core.EqSettings
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Exact 1:1 port of `deezer-core/src/player/eq.rs` implemented as a Media3 AudioProcessor.
 *
 * - 10 ISO octave bands: 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz
 * - LowShelf (band 0), PeakingEQ (bands 1..8), HighShelf (band 9)
 * - Direct Form I biquad filters per channel with live lock-free coefficient updates
 * - Global preamp gain + instant-attack / 150ms-release peak limiter (0.95 ceiling)
 */
@UnstableApi
class TenBandEqAudioProcessor(initialSettings: EqSettings = EqSettings()) : BaseAudioProcessor() {

    companion object {
        const val BAND_COUNT = 10
        val FREQUENCIES = floatArrayOf(
            31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
        )
        val FREQUENCY_LABELS = listOf(
            "31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k"
        )
        private val PEAK_Q = sqrt(2.0)
        private val SHELF_Q = 1.0 / sqrt(2.0)
        private const val FLAT_EPSILON_DB = 0.05f
        private const val LIMIT_CEILING = 0.95
        private const val LIMIT_RELEASE_SECS = 0.15
    }

    private data class BiquadCoeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double,
    )

    private class DirectForm1(var c: BiquadCoeffs) {
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun run(x0: Double): Double {
            val y0 = c.b0 * x0 + c.b1 * x1 + c.b2 * x2 - c.a1 * y1 - c.a2 * y2
            x2 = x1
            x1 = x0
            y2 = y1
            y1 = y0
            return y0
        }

        fun reset() {
            x1 = 0.0
            x2 = 0.0
            y1 = 0.0
            y2 = 0.0
        }
    }

    private val sharedSettings = AtomicReference(initialSettings)
    private val version = AtomicInteger(1)

    private var seenVersion = 0
    private var sampleRate = 44100
    private var channels = 2
    private var bands: Array<Array<DirectForm1>?> = arrayOfNulls(BAND_COUNT)
    private var eqActive = false
    private var preampLinear = 1.0
    private var limiterGain = 1.0
    private var limiterRelease = 0.001

    fun applySettings(settings: EqSettings) {
        sharedSettings.set(settings)
        version.incrementAndGet()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(1)
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        limiterRelease = 1.0 - exp(-1.0 / (LIMIT_RELEASE_SECS * sampleRate.toDouble() * channels.toDouble()))
        bands = arrayOfNulls(BAND_COUNT)
        rebuildFilters()
        return inputAudioFormat
    }

    override fun onFlush() {
        for (slot in bands) {
            slot?.forEach { it.reset() }
        }
        limiterGain = 1.0
    }

    override fun onReset() {
        bands = arrayOfNulls(BAND_COUNT)
        limiterGain = 1.0
        eqActive = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        if (version.get() != seenVersion) {
            rebuildFilters()
        }

        val out = replaceOutputBuffer(remaining)
        if (!eqActive) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val sampleCount = remaining / 2
        val activeChannels = channels.coerceAtLeast(1)
        var ch = 0
        for (i in 0 until sampleCount) {
            val sample = inputBuffer.short
            var x = (sample.toDouble() / 32768.0) * preampLinear
            for (b in 0 until BAND_COUNT) {
                val filters = bands[b] ?: continue
                if (ch < filters.size) {
                    x = filters[ch].run(x)
                }
            }
            val y = limitSample(x)
            val clamped = (y * 32768.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
            out.putShort(clamped)
            ch++
            if (ch >= activeChannels) ch = 0
        }
        // Drain any trailing odd byte safely
        if (inputBuffer.hasRemaining()) {
            out.put(inputBuffer)
        }
        out.flip()
    }

    private fun limitSample(x: Double): Double {
        val peak = abs(x)
        val needed = if (peak > LIMIT_CEILING) LIMIT_CEILING / peak else 1.0
        if (needed < limiterGain) {
            limiterGain = needed
        } else {
            limiterGain += (needed - limiterGain) * limiterRelease
        }
        return x * limiterGain
    }

    private fun rebuildFilters() {
        seenVersion = version.get()
        val settings = sharedSettings.get()
        val enabled = settings.enabled
        val fs = sampleRate.toDouble()

        var anyBand = false
        for (i in 0 until BAND_COUNT) {
            val gain = settings.gains.getOrElse(i) { 0f }.coerceIn(-12f, 12f)
            val coeffs = if (enabled && abs(gain) >= FLAT_EPSILON_DB) {
                computeBandCoeffs(i, gain.toDouble(), fs)
            } else {
                null
            }
            if (coeffs == null) {
                bands[i] = null
            } else {
                anyBand = true
                val existing = bands[i]
                if (existing != null && existing.size == channels) {
                    existing.forEach { it.c = coeffs }
                } else {
                    bands[i] = Array(channels) { DirectForm1(coeffs) }
                }
            }
        }

        val userPreamp = if (enabled) settings.preamp.coerceIn(-12f, 12f) else 0f
        eqActive = anyBand || abs(userPreamp) >= FLAT_EPSILON_DB
        preampLinear = 10.0.pow(userPreamp.toDouble() / 20.0)
    }

    private fun computeBandCoeffs(index: Int, gainDb: Double, fs: Double): BiquadCoeffs? {
        val freq = FREQUENCIES[index].toDouble()
        if (freq >= fs * 0.45) return null

        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)

        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double

        when (index) {
            0 -> {
                // LowShelf (RBJ Audio EQ Cookbook)
                val alpha = sinW0 / (2.0 * SHELF_Q)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            BAND_COUNT - 1 -> {
                // HighShelf
                val alpha = sinW0 / (2.0 * SHELF_Q)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            else -> {
                // PeakingEQ
                val alpha = sinW0 / (2.0 * PEAK_Q)
                b0 = 1.0 + alpha * a
                b1 = -2.0 * cosW0
                b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha / a
            }
        }

        return BiquadCoeffs(
            b0 = b0 / a0,
            b1 = b1 / a0,
            b2 = b2 / a0,
            a1 = a1 / a0,
            a2 = a2 / a0,
        )
    }

    /**
     * Pure JVM-testable helper to verify filter attenuation / passthrough in unit tests.
     */
    internal fun processSamplesForTest(input: ShortArray, sampleRateHz: Int): ShortArray {
        sampleRate = sampleRateHz
        channels = 1
        limiterRelease = 1.0 - exp(-1.0 / (LIMIT_RELEASE_SECS * sampleRate.toDouble()))
        bands = arrayOfNulls(BAND_COUNT)
        limiterGain = 1.0
        rebuildFilters()

        if (!eqActive) return input.copyOf()
        val out = ShortArray(input.size)
        for (i in input.indices) {
            var x = (input[i].toDouble() / 32768.0) * preampLinear
            for (b in 0 until BAND_COUNT) {
                val filters = bands[b] ?: continue
                x = filters[0].run(x)
            }
            val y = limitSample(x)
            out[i] = (y * 32768.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
        }
        return out
    }
}
