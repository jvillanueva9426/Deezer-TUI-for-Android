package com.deezertui.android.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import com.deezertui.android.core.DeezerCrypto
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Custom Media3 DataSource that transparently handles:
 *  - `deezer-stream://track/<trackId>?url=<encodedCdnUrl>` -> progressive HTTP streaming with
 *    on-the-fly Blowfish CBC stripe decryption (2048-byte blocks, every 3rd block encrypted) and
 *    block-aligned HTTP Range seeking for instant MP3 & FLAC scrubbing.
 *  - `file://...` -> local decrypted offline files.
 *  - `http://` / `https://` -> unencrypted direct streams (e.g. external podcast episodes).
 */
@UnstableApi
class DeezerDecryptingDataSource : BaseDataSource(/* isNetwork = */ true) {

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = DeezerDecryptingDataSource()
    }

    companion object {
        const val SCHEME = "deezer-stream"
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun buildStreamUri(trackId: String, cdnUrl: String): Uri =
            Uri.Builder()
                .scheme(SCHEME)
                .authority("track")
                .appendPath(trackId)
                .appendQueryParameter("url", cdnUrl)
                .build()
    }

    private var delegateSource: DataSource? = null
    private var connection: HttpURLConnection? = null
    private var inputStream: InputStream? = null
    private var currentUri: Uri? = null

    private var blockDecryptor: DeezerCrypto.BlockDecryptor? = null
    private val blockBuf = ByteArray(DeezerCrypto.BLOCK_SIZE)
    private var blockValidLen = 0
    private var blockCursor = 0
    private var currentBlockIdx = 0L
    private var bytesRemainingInSpec = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        currentUri = uri

        if (uri.scheme != SCHEME) {
            val delegate: DataSource = if (uri.scheme == "file") {
                FileDataSource()
            } else {
                DefaultHttpDataSource.Factory()
                    .setUserAgent(USER_AGENT)
                    .setAllowCrossProtocolRedirects(false)
                    .createDataSource()
            }
            delegateSource = delegate
            return delegate.open(dataSpec)
        }

        val trackId = uri.lastPathSegment
            ?: throw IOException("Missing trackId in $uri")
        val cdnUrl = uri.getQueryParameter("url")
            ?: throw IOException("Missing cdnUrl in $uri")

        val masterKey = try {
            DeezerCrypto.getOrFetchMasterKey()
        } catch (e: Exception) {
            throw IOException("Failed to obtain Deezer master key: ${e.message}", e)
        }
        val trackKey = DeezerCrypto.deriveTrackKey(trackId, masterKey)
        blockDecryptor = DeezerCrypto.BlockDecryptor(trackKey)

        transferInitializing(dataSpec)

        val requestedPosition = dataSpec.position.coerceAtLeast(0L)
        val startBlockIdx = requestedPosition / DeezerCrypto.BLOCK_SIZE
        val alignedStart = startBlockIdx * DeezerCrypto.BLOCK_SIZE
        val skipInFirstBlock = (requestedPosition - alignedStart).toInt()

        val conn = (URL(cdnUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            if (alignedStart > 0L) {
                setRequestProperty("Range", "bytes=$alignedStart-")
            }
        }

        val responseCode = conn.responseCode
        if (responseCode !in 200..299 && responseCode != 206) {
            conn.disconnect()
            throw IOException("Deezer CDN returned HTTP $responseCode")
        }

        connection = conn
        inputStream = conn.inputStream
        currentBlockIdx = startBlockIdx
        blockValidLen = 0
        blockCursor = 0

        val contentLen = conn.contentLengthLong
        val totalRemainingFromAligned = when {
            responseCode == 206 && contentLen >= 0L -> contentLen
            responseCode == 200 && contentLen >= 0L -> {
                // Server ignored Range header; skip manually to alignedStart
                if (alignedStart > 0L) {
                    skipFully(inputStream!!, alignedStart)
                }
                (contentLen - alignedStart).coerceAtLeast(0L)
            }
            else -> C.LENGTH_UNSET.toLong()
        }

        // Prime first block if we need to skip intra-block offset
        if (skipInFirstBlock > 0) {
            val loaded = loadNextBlock()
            if (!loaded || skipInFirstBlock > blockValidLen) {
                close()
                throw IOException("Seek position $requestedPosition beyond end of stream")
            }
            blockCursor = skipInFirstBlock
        }

        val availableFromRequested = if (totalRemainingFromAligned == C.LENGTH_UNSET.toLong()) {
            C.LENGTH_UNSET.toLong()
        } else {
            (totalRemainingFromAligned - skipInFirstBlock).coerceAtLeast(0L)
        }

        bytesRemainingInSpec = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            if (availableFromRequested == C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else {
                minOf(dataSpec.length, availableFromRequested)
            }
        } else {
            availableFromRequested
        }

        opened = true
        transferStarted(dataSpec)
        return bytesRemainingInSpec
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        delegateSource?.let { return it.read(buffer, offset, length) }
        if (length == 0) return 0
        if (bytesRemainingInSpec == 0L) return C.RESULT_END_OF_INPUT

        val maxToRead = if (bytesRemainingInSpec == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemainingInSpec).toInt()
        }
        if (maxToRead <= 0) return C.RESULT_END_OF_INPUT

        if (blockCursor >= blockValidLen) {
            if (!loadNextBlock()) {
                return C.RESULT_END_OF_INPUT
            }
        }

        val available = blockValidLen - blockCursor
        val toCopy = minOf(maxToRead, available)
        System.arraycopy(blockBuf, blockCursor, buffer, offset, toCopy)
        blockCursor += toCopy

        if (bytesRemainingInSpec != C.LENGTH_UNSET.toLong()) {
            bytesRemainingInSpec -= toCopy.toLong()
        }
        bytesTransferred(toCopy)
        return toCopy
    }

    private fun loadNextBlock(): Boolean {
        val stream = inputStream ?: return false
        var filled = 0
        while (filled < DeezerCrypto.BLOCK_SIZE) {
            val n = stream.read(blockBuf, filled, DeezerCrypto.BLOCK_SIZE - filled)
            if (n < 0) break
            filled += n
        }
        if (filled == 0) {
            blockValidLen = 0
            blockCursor = 0
            return false
        }
        if (filled == DeezerCrypto.BLOCK_SIZE) {
            try {
                blockDecryptor?.decryptBlockInPlace(
                    buffer = blockBuf,
                    offset = 0,
                    length = filled,
                    blockIdx = currentBlockIdx,
                )
            } catch (e: Exception) {
                throw IOException("Failed to decrypt block $currentBlockIdx: ${e.message}", e)
            }
        }
        currentBlockIdx++
        blockValidLen = filled
        blockCursor = 0
        return true
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val scratch = ByteArray(8192)
        while (remaining > 0L) {
            val n = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
            if (n < 0) throw IOException("Unexpected EOF while skipping to $bytesToSkip")
            remaining -= n.toLong()
        }
    }

    override fun getUri(): Uri? = delegateSource?.uri ?: currentUri

    override fun close() {
        delegateSource?.let {
            try {
                it.close()
            } finally {
                delegateSource = null
            }
            return
        }
        try {
            inputStream?.close()
        } finally {
            inputStream = null
            connection?.disconnect()
            connection = null
            blockDecryptor = null
            blockValidLen = 0
            blockCursor = 0
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
