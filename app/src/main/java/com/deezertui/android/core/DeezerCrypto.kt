package com.deezertui.android.core

import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Exact 1:1 port of deezer-core/src/decrypt.rs + web_login ARL parsing.
 *
 * - Runtime master key extraction from Deezer web player JS (NEVER hardcoded)
 * - Blowfish CBC stripe decryption (2048-byte blocks, every 3rd block encrypted)
 * - Fixed IV [0, 1, 2, 3, 4, 5, 6, 7]
 * - Per-track key derived from MD5(trackId) XOR masterKey
 */
object DeezerCrypto {
    const val BLOCK_SIZE: Int = 2048

    private val IV: ByteArray = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07)
    private const val MASTER_KEY_MD5 = "7ebf40da848f4a0fb3cc56ddbe6c2d09"
    private const val WEB_PLAYER_URL = "https://www.deezer.com/en/channels/explore/"
    private const val USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val JS_URL_REGEX = Regex("""https://[^"]+/app-web[^"]*\.js""")
    private val HALF_A_REGEX = Regex("""0x61%2C(0x[0-9a-f]{2}%2C){6}0x67""")
    private val HALF_B_REGEX = Regex("""0x31%2C(0x[0-9a-f]{2}%2C){6}0x34""")

    @Volatile
    private var cachedMasterKey: ByteArray? = null

    /**
     * Extracts and validates the 16-byte Blowfish master key at runtime from
     * Deezer's web player bundle (cached in memory for the process lifetime).
     */
    @Synchronized
    fun getOrFetchMasterKey(): ByteArray {
        cachedMasterKey?.let { return it }
        val key = fetchMasterKey()
        cachedMasterKey = key
        return key
    }

    fun fetchMasterKey(): ByteArray {
        val html = httpGetText(WEB_PLAYER_URL)
        val jsUrl = JS_URL_REGEX.find(html)?.value
            ?: throw DeezerException.Decrypt("Could not find app-web JS bundle URL")

        val jsSource = httpGetText(jsUrl)
        return extractMasterKeyFromJs(jsSource)
    }

    internal fun extractMasterKeyFromJs(jsSource: String): ByteArray {
        val halfAMatch = HALF_A_REGEX.find(jsSource)?.value
            ?: throw DeezerException.Decrypt("Could not find first half of master key")
        val halfBMatch = HALF_B_REGEX.find(jsSource)?.value
            ?: throw DeezerException.Decrypt("Could not find second half of master key")

        val halfA = parseHalf(halfAMatch)
        val halfB = parseHalf(halfBMatch)

        val key = ByteArray(16)
        for (i in 0 until 8) {
            key[i * 2] = halfA[i]
            key[i * 2 + 1] = halfB[i]
        }

        val hash = md5Hex(key)
        if (hash != MASTER_KEY_MD5) {
            throw DeezerException.Decrypt(
                "Master key MD5 mismatch: expected $MASTER_KEY_MD5, got $hash"
            )
        }
        return key
    }

    internal fun parseHalf(half: String): ByteArray {
        val parts = half.split("%2C").reversed()
        val bytes = parts.mapNotNull { part ->
            part.removePrefix("0x").toIntOrNull(16)?.toByte()
        }.toByteArray()
        if (bytes.size != 8) {
            throw DeezerException.Decrypt("Expected 8 bytes in key half, got ${bytes.size}")
        }
        return bytes
    }

    /**
     * Derive the 16-byte per-track Blowfish key: MD5(trackId) XOR masterKey.
     */
    fun deriveTrackKey(trackId: String, masterKey: ByteArray): ByteArray {
        val idMd5Bytes = md5Hex(trackId.toByteArray(Charsets.UTF_8)).toByteArray(Charsets.US_ASCII)
        val key = ByteArray(16)
        for (i in 0 until 16) {
            key[i] = (idMd5Bytes[i].toInt() xor idMd5Bytes[i + 16].toInt() xor masterKey[i].toInt()).toByte()
        }
        return key
    }

    /**
     * Reusable per-stream Blowfish CBC stripe decryptor that avoids repeated
     * `Cipher.getInstance(...)` lookups and per-block heap allocations during playback
     * or offline downloads.
     */
    class BlockDecryptor(trackKey: ByteArray) {
        private val keySpec = SecretKeySpec(trackKey, "Blowfish")
        private val ivSpec = IvParameterSpec(IV)
        private val cipher: Cipher = Cipher.getInstance("Blowfish/CBC/NoPadding")
        private val scratch = ByteArray(BLOCK_SIZE)

        fun decryptBlockInPlace(buffer: ByteArray, offset: Int, length: Int, blockIdx: Long) {
            if (blockIdx % 3L != 0L || length != BLOCK_SIZE) return
            try {
                cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
                val outLen = cipher.doFinal(buffer, offset, BLOCK_SIZE, scratch, 0)
                System.arraycopy(scratch, 0, buffer, offset, outLen)
            } catch (e: Exception) {
                throw DeezerException.Decrypt("Blowfish decryption failed: ${e.message}", e)
            }
        }
    }

    /**
     * Decrypt a single 2048-byte block in place if blockIdx % 3 == 0.
     * Every encrypted block restarts the CBC chain from the fixed IV.
     */
    fun decryptBlockInPlace(
        buffer: ByteArray,
        offset: Int,
        length: Int,
        blockIdx: Long,
        trackKey: ByteArray,
    ) {
        if (blockIdx % 3L != 0L || length != BLOCK_SIZE) return
        BlockDecryptor(trackKey).decryptBlockInPlace(buffer, offset, length, blockIdx)
    }

    /**
     * Decrypt an entire Deezer audio buffer in place.
     */
    fun decryptStreamInPlace(data: ByteArray, trackKey: ByteArray) {
        val decryptor = BlockDecryptor(trackKey)
        val fullBlocks = data.size / BLOCK_SIZE
        for (blockIdx in 0 until fullBlocks) {
            decryptor.decryptBlockInPlace(
                buffer = data,
                offset = blockIdx * BLOCK_SIZE,
                length = BLOCK_SIZE,
                blockIdx = blockIdx.toLong(),
            )
        }
    }

    /**
     * Parse an ARL from raw token, `deezer://autolog/<ARL>`, `autolog/<ARL>`,
     * or cookie header `arl=<ARL>`, keeping the exact hex token intact.
     */
    fun parseArlInput(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val extracted = when {
            trimmed.startsWith("deezer://autolog/", ignoreCase = true) ->
                trimmed.substring("deezer://autolog/".length)
            trimmed.startsWith("autolog/", ignoreCase = true) ->
                trimmed.substring("autolog/".length)
            trimmed.contains("arl=", ignoreCase = true) -> {
                val idx = trimmed.indexOf("arl=", ignoreCase = true) + 4
                trimmed.substring(idx).substringBefore(';').substringBefore('&')
            }
            else -> trimmed
        }.trim().substringBefore('?').substringBefore('#')

        return if (extracted.length >= 128 && extracted.all { it.isAsciiHexDigit() }) {
            extracted
        } else {
            null
        }
    }

    internal fun md5Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        val sb = StringBuilder(32)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            if (v < 16) sb.append('0')
            sb.append(v.toString(16))
        }
        return sb.toString()
    }

    private fun Char.isAsciiHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    private fun httpGetText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", USER_AGENT)
            instanceFollowRedirects = true
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw DeezerException.Http("HTTP $code fetching $urlStr")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: DeezerException) {
            throw e
        } catch (e: Exception) {
            throw DeezerException.Http("Failed to fetch $urlStr: ${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }
}
