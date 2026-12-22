package com.deezertui.android.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Lightweight two-tier (memory LRU + disk) cover artwork loader with zero extra dependencies.
 */
class CoverArtLoader(context: Context) {
    private val diskDir = File(context.applicationContext.cacheDir, "covers").apply { mkdirs() }
    private val memoryCache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun getCached(url: String): Bitmap? = memoryCache.get(url)

    /**
     * Fetch a Binder-safe JPEG thumbnail (max 256x256, ~15-45 KB) for MediaMetadata
     * lockscreen/notification artwork to prevent Android's 1 MB Binder TransactionTooLargeException.
     */
    suspend fun loadNotificationArtworkBytes(url: String?): ByteArray? {
        if (url.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            val raw = loadBytes(url) ?: return@withContext null
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@runCatching if (raw.size <= MAX_NOTIFICATION_ART_BYTES) raw else null
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, 256)
                }
                val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return@runCatching null
                try {
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    val compressed = out.toByteArray()
                    if (compressed.size <= MAX_NOTIFICATION_ART_BYTES) compressed else null
                } finally {
                    bmp.recycle()
                }
            }.getOrNull()
        }
    }

    private fun cacheFileFor(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            if (v < 16) sb.append('0')
            sb.append(v.toString(16))
        }
        return File(diskDir, "$sb.jpg")
    }

    companion object {
        private const val MAX_NOTIFICATION_ART_BYTES = 128 * 1024
    }

    /**
     * Fetch raw JPEG bytes (from disk cache or network) for MediaMetadata lockscreen artwork.
     */
    suspend fun loadBytes(url: String?): ByteArray? {
        if (url.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            val file = cacheFileFor(url)
            if (file.exists() && file.length() > 0) {
                runCatching { return@withContext file.readBytes() }
            }
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 8_000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                try {
                    if (conn.responseCode in 200..299) {
                        val bytes = conn.inputStream.use { it.readBytes() }
                        if (bytes.isNotEmpty()) {
                            runCatching { file.writeBytes(bytes) }
                            return@withContext bytes
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (_: Throwable) {
            }
            null
        }
    }

    suspend fun load(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        memoryCache.get(url)?.let { return it }

        return withContext(Dispatchers.IO) {
            val file = cacheFileFor(url)
            if (file.exists() && file.length() > 0) {
                val bmp = runCatching { decodeDownsampledFile(file) }.getOrNull()
                if (bmp != null) {
                    memoryCache.put(url, bmp)
                    return@withContext bmp
                }
            }
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                try {
                    if (conn.responseCode in 200..299) {
                        val bytes = conn.inputStream.use { it.readBytes() }
                        val bmp = decodeDownsampledBytes(bytes)
                        if (bmp != null) {
                            runCatching { file.writeBytes(bytes) }
                            memoryCache.put(url, bmp)
                            return@withContext bmp
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (_: Throwable) {
            }
            null
        }
    }

    private fun decodeDownsampledFile(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, 512)
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun decodeDownsampledBytes(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, 512)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun computeSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val max = maxOf(width, height)
        while (max / sample > maxDim) {
            sample *= 2
        }
        return sample
    }

    fun clearDiskCache() {
        memoryCache.evictAll()
        diskDir.listFiles()?.forEach { it.delete() }
    }
}
