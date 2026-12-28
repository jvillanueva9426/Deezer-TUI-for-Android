package com.deezertui.android

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.deezertui.android.core.AppUpdater
import com.deezertui.android.core.AudioQuality
import com.deezertui.android.core.DeezerCrypto
import com.deezertui.android.core.EqPreset
import com.deezertui.android.core.EqSettings
import com.deezertui.android.core.ReleaseAsset
import com.deezertui.android.player.TenBandEqAudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class DeezerCoreTests {

    @Test
    fun parseHalfReversesBytesLikeRustCore() {
        val input = "0x61%2C0x32%2C0x33%2C0x34%2C0x35%2C0x36%2C0x37%2C0x67"
        val result = DeezerCrypto.parseHalf(input)
        val expected = byteArrayOf(0x67, 0x37, 0x36, 0x35, 0x34, 0x33, 0x32, 0x61)
        assertArrayEquals(expected, result)
    }

    @Test
    fun deriveTrackKeyIsDeterministicAndTrackSpecific() {
        val masterKey = "g4el58wc0zvf9na1".toByteArray(Charsets.US_ASCII)
        val k1 = DeezerCrypto.deriveTrackKey("123456", masterKey)
        val k2 = DeezerCrypto.deriveTrackKey("123456", masterKey)
        val k3 = DeezerCrypto.deriveTrackKey("654321", masterKey)
        assertEquals(16, k1.size)
        assertArrayEquals(k1, k2)
        assertNotEquals(k1.toList(), k3.toList())
    }

    @Test
    fun blowfishCbcStripeRoundTripDecryptsEveryThirdBlockOnly() {
        val masterKey = "g4el58wc0zvf9na1".toByteArray(Charsets.US_ASCII)
        val trackKey = DeezerCrypto.deriveTrackKey("3135556", masterKey)
        val iv = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)

        // 4 full 2048-byte blocks + 123 trailing cleartext bytes
        val original = ByteArray(DeezerCrypto.BLOCK_SIZE * 4 + 123) { i -> ((i * 31) and 0xFF).toByte() }
        val encrypted = original.copyOf()

        // Encrypt blocks 0 and 3 (every 3rd block) exactly like Deezer BF_CBC_STRIPE
        for (blockIdx in listOf(0, 3)) {
            val cipher = Cipher.getInstance("Blowfish/CBC/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(trackKey, "Blowfish"), IvParameterSpec(iv))
            val encBlock = cipher.doFinal(encrypted, blockIdx * DeezerCrypto.BLOCK_SIZE, DeezerCrypto.BLOCK_SIZE)
            System.arraycopy(encBlock, 0, encrypted, blockIdx * DeezerCrypto.BLOCK_SIZE, DeezerCrypto.BLOCK_SIZE)
        }

        // Verify block 0 actually changed while block 1 stayed cleartext
        assertNotEquals(
            original.copyOfRange(0, 32).toList(),
            encrypted.copyOfRange(0, 32).toList(),
        )
        assertArrayEquals(
            original.copyOfRange(DeezerCrypto.BLOCK_SIZE, DeezerCrypto.BLOCK_SIZE * 2),
            encrypted.copyOfRange(DeezerCrypto.BLOCK_SIZE, DeezerCrypto.BLOCK_SIZE * 2),
        )

        DeezerCrypto.decryptStreamInPlace(encrypted, trackKey)
        assertArrayEquals(original, encrypted)
    }

    @Test
    fun parseArlInputKeepsTokenIntactAcrossFormats() {
        val fakeArl = "a1b2c3d4e5f60718293a4b5c6d7e8f90".repeat(6) // 192 hex chars
        assertEquals(fakeArl, DeezerCrypto.parseArlInput(fakeArl))
        assertEquals(fakeArl, DeezerCrypto.parseArlInput("  deezer://autolog/$fakeArl  "))
        assertEquals(fakeArl, DeezerCrypto.parseArlInput("autolog/$fakeArl"))
        assertEquals(fakeArl, DeezerCrypto.parseArlInput("sid=xyz; arl=$fakeArl; dzr_uniq_id=123"))
        assertNull(DeezerCrypto.parseArlInput("too-short"))
        assertNull(DeezerCrypto.parseArlInput("z".repeat(192)))
    }

    @Test
    fun audioQualityFallbacksMatchDeezerCore() {
        assertEquals(
            listOf(AudioQuality.MP3_128, AudioQuality.MP3_64, AudioQuality.FLAC, AudioQuality.MP3_320),
            AudioQuality.MP3_128.allFallbacks(),
        )
        assertEquals(
            listOf(AudioQuality.FLAC, AudioQuality.MP3_320, AudioQuality.MP3_128, AudioQuality.MP3_64),
            AudioQuality.FLAC.allFallbacks(),
        )
    }

    @OptIn(UnstableApi::class)
    @Test
    fun equalizerPassthroughCutAndPreampBehaveLikeRustCore() {
        val fs = 44100
        val n = (fs * 0.2).toInt()
        val sine1k = ShortArray(n) { i ->
            val t = i.toDouble() / fs.toDouble()
            (sin(2.0 * PI * 1000.0 * t) * 8000.0).toInt().toShort()
        }

        // Disabled -> bit-exact passthrough
        val eqOff = TenBandEqAudioProcessor(EqSettings(enabled = false).withPreset(EqPreset.ROCK))
        assertArrayEquals(sine1k, eqOff.processSamplesForTest(sine1k, fs))

        // -12 dB cut at 1 kHz (band 5) -> RMS drops below 40%
        val eqCut = TenBandEqAudioProcessor(EqSettings(enabled = true).withBandGain(5, -12f))
        val cutOut = eqCut.processSamplesForTest(sine1k, fs)
        val cutRatio = rms(cutOut) / rms(sine1k)
        assertTrue("Expected 1kHz cut ratio < 0.4, got $cutRatio", cutRatio < 0.4)

        // -6 dB preamp -> ~0.5x amplitude
        val eqPreamp = TenBandEqAudioProcessor(EqSettings(enabled = true).withPreamp(-6f))
        val preampOut = eqPreamp.processSamplesForTest(sine1k, fs)
        val preampRatio = rms(preampOut) / rms(sine1k)
        assertTrue("Expected -6dB preamp ratio ~0.5, got $preampRatio", abs(preampRatio - 0.5) < 0.03)
    }

    private fun rms(samples: ShortArray): Double {
        val start = samples.size / 2
        var sum = 0.0
        for (i in start until samples.size) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / (samples.size - start))
    }

    @Test
    fun appUpdaterSemanticVersionComparison() {
        assertTrue(AppUpdater.isNewerVersion("v1.0.3", "1.0.2"))
        assertTrue(AppUpdater.isNewerVersion("1.1.0", "1.0.9"))
        assertTrue(AppUpdater.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(AppUpdater.isNewerVersion("v1.0.2", "1.0.2"))
        assertFalse(AppUpdater.isNewerVersion("1.0.1", "1.0.2"))
    }

    @Test
    fun appUpdaterSelectsBestApkForDeviceAbi() {
        val assets = listOf(
            ReleaseAsset("deezer-tui-android-v1.0.3-armeabi-v7a.apk", "https://example.com/v7a.apk", 10L),
            ReleaseAsset("deezer-tui-android-v1.0.3-arm64-v8a.apk", "https://example.com/v8a.apk", 11L),
            ReleaseAsset("deezer-tui-android-v1.0.3-universal.apk", "https://example.com/uni.apk", 15L),
            ReleaseAsset("checksums.sha256", "https://example.com/sha256", 1L),
        )
        assertEquals(
            "deezer-tui-android-v1.0.3-arm64-v8a.apk",
            AppUpdater.selectBestApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))?.name,
        )
        assertEquals(
            "deezer-tui-android-v1.0.3-universal.apk",
            AppUpdater.selectBestApkAsset(assets, listOf("x86_64"))?.name,
        )
    }
}
