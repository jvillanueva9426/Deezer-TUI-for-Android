package com.deezertui.android.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class OfflineTrack(
    val track: TrackData,
    val quality: AudioQuality,
)

data class OfflineIndex(
    val tracks: List<OfflineTrack> = emptyList(),
    val albums: List<AlbumDetail> = emptyList(),
    val playlists: List<PlaylistDetail> = emptyList(),
)

/**
 * Port of `deezer-core/src/offline.rs`: stores decrypted audio files locally for
 * full offline playback on Android with atomic index persistence.
 */
class OfflineRepository(context: Context) {
    private val offlineDir = File(context.applicationContext.filesDir, "offline")
    private val tracksDir = File(offlineDir, "tracks")
    private val indexFile = File(offlineDir, "index.json")

    @Synchronized
    fun loadIndex(): OfflineIndex {
        if (!indexFile.exists()) return OfflineIndex()
        return try {
            val root = JSONObject(indexFile.readText(Charsets.UTF_8))
            val tracks = mutableListOf<OfflineTrack>()
            root.optJSONArray("tracks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    val t = e.optJSONObject("track")?.let { trackFromJson(it) } ?: continue
                    val q = AudioQuality.fromConfig(e.optString("quality", "MP3_128"))
                    tracks.add(OfflineTrack(t, q))
                }
            }
            val albums = mutableListOf<AlbumDetail>()
            root.optJSONArray("albums")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { albums.add(albumFromJson(it)) }
                }
            }
            val playlists = mutableListOf<PlaylistDetail>()
            root.optJSONArray("playlists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { playlists.add(playlistFromJson(it)) }
                }
            }
            OfflineIndex(tracks = tracks, albums = albums, playlists = playlists)
        } catch (_: Exception) {
            OfflineIndex()
        }
    }

    @Synchronized
    fun saveIndex(index: OfflineIndex) {
        offlineDir.mkdirs()
        val root = JSONObject().apply {
            put(
                "tracks",
                JSONArray().apply {
                    index.tracks.forEach { ot ->
                        put(
                            JSONObject().apply {
                                put("track", trackToJson(ot.track))
                                put("quality", ot.quality.apiFormat)
                            }
                        )
                    }
                }
            )
            put(
                "albums",
                JSONArray().apply {
                    index.albums.forEach { put(albumToJson(it)) }
                }
            )
            put(
                "playlists",
                JSONArray().apply {
                    index.playlists.forEach { put(playlistToJson(it)) }
                }
            )
        }
        val tmp = File(offlineDir, "index.json.tmp")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        tmp.renameTo(indexFile)
    }

    private fun safeTrackFile(trackId: String, suffix: String): File {
        val safeId = if (SAFE_TRACK_ID_REGEX.matches(trackId)) {
            trackId
        } else {
            DeezerCrypto.md5Hex(trackId.toByteArray(Charsets.UTF_8))
        }
        val baseDir = tracksDir.canonicalFile
        val candidate = File(baseDir, "$safeId$suffix").canonicalFile
        require(candidate.path.startsWith(baseDir.path + File.separator)) {
            "Invalid offline track path"
        }
        return candidate
    }

    fun trackFile(trackId: String): File = safeTrackFile(trackId, ".audio")

    fun hasOfflineAudio(trackId: String): Boolean = trackFile(trackId).let { it.exists() && it.length() > 0 }

    fun totalOfflineSizeBytes(): Long =
        tracksDir.listFiles()?.filter { it.isFile && it.name.endsWith(".audio") }?.sumOf { it.length() } ?: 0L

    /**
     * Download and decrypt a track for offline playback using constant-memory streaming
     * (safe for large FLAC files without risking OutOfMemoryError).
     */
    suspend fun downloadTrack(
        api: DeezerApiClient,
        track: TrackData,
        quality: AudioQuality,
    ): OfflineTrack = withContext(Dispatchers.IO) {
        val fullTrack = api.ensureTrackToken(track)
        tracksDir.mkdirs()
        val target = trackFile(fullTrack.trackId)
        val tmp = safeTrackFile(fullTrack.trackId, ".audio.tmp")
        val actualQuality: AudioQuality

        try {
            if (!fullTrack.directStreamUrl.isNullOrEmpty()) {
                streamDownloadToFile(fullTrack.directStreamUrl, tmp, decryptor = null)
                actualQuality = AudioQuality.MP3_128
            } else {
                val (streamUrl, q) = api.getStreamUrl(fullTrack, quality)
                val masterKey = DeezerCrypto.getOrFetchMasterKey()
                val trackKey = DeezerCrypto.deriveTrackKey(fullTrack.trackId, masterKey)
                val decryptor = DeezerCrypto.BlockDecryptor(trackKey)
                streamDownloadToFile(streamUrl, tmp, decryptor = decryptor)
                actualQuality = q
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }

        val offlineTrack = OfflineTrack(fullTrack.withIdentityOf(track), actualQuality)
        synchronized(this@OfflineRepository) {
            val current = loadIndex()
            val updatedTracks = current.tracks.filterNot { it.track.trackId == track.trackId } + offlineTrack
            saveIndex(current.copy(tracks = updatedTracks))
        }
        offlineTrack
    }

    suspend fun downloadAlbum(
        api: DeezerApiClient,
        album: AlbumDetail,
        quality: AudioQuality,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val total = album.tracks.size
        album.tracks.forEachIndexed { idx, track ->
            onProgress(idx + 1, total)
            if (!hasOfflineAudio(track.trackId)) {
                runCatching { downloadTrack(api, track, quality) }
            }
        }
        synchronized(this@OfflineRepository) {
            val current = loadIndex()
            val updatedAlbums = current.albums.filterNot { it.albumId == album.albumId } + album
            saveIndex(current.copy(albums = updatedAlbums))
        }
    }

    suspend fun downloadPlaylist(
        api: DeezerApiClient,
        playlist: PlaylistDetail,
        quality: AudioQuality,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val total = playlist.tracks.size
        playlist.tracks.forEachIndexed { idx, track ->
            onProgress(idx + 1, total)
            if (!hasOfflineAudio(track.trackId)) {
                runCatching { downloadTrack(api, track, quality) }
            }
        }
        synchronized(this@OfflineRepository) {
            val current = loadIndex()
            val updated = current.playlists.filterNot { it.playlistId == playlist.playlistId } + playlist
            saveIndex(current.copy(playlists = updated))
        }
    }

    @Synchronized
    fun removeTrack(trackId: String) {
        trackFile(trackId).delete()
        val current = loadIndex()
        val updated = OfflineIndex(
            tracks = current.tracks.filterNot { it.track.trackId == trackId },
            albums = current.albums.map { a ->
                val kept = a.tracks.filterNot { it.trackId == trackId }
                a.copy(tracks = kept, nbTracks = kept.size.toLong())
            },
            playlists = current.playlists.map { p ->
                val kept = p.tracks.filterNot { it.trackId == trackId }
                p.copy(tracks = kept, nbTracks = kept.size.toLong())
            },
        )
        saveIndex(updated)
    }

    @Synchronized
    fun removeAlbum(albumId: String) {
        val current = loadIndex()
        val album = current.albums.firstOrNull { it.albumId == albumId } ?: return
        val nextAlbums = current.albums.filterNot { it.albumId == albumId }
        val next = pruneOrphans(current.copy(albums = nextAlbums), album.tracks.map { it.trackId })
        saveIndex(next)
    }

    @Synchronized
    fun removePlaylist(playlistId: String) {
        val current = loadIndex()
        val playlist = current.playlists.firstOrNull { it.playlistId == playlistId } ?: return
        val nextPlaylists = current.playlists.filterNot { it.playlistId == playlistId }
        val next = pruneOrphans(current.copy(playlists = nextPlaylists), playlist.tracks.map { it.trackId })
        saveIndex(next)
    }

    @Synchronized
    fun clearAll() {
        tracksDir.deleteRecursively()
        indexFile.delete()
    }

    private fun pruneOrphans(index: OfflineIndex, candidateIds: List<String>): OfflineIndex {
        val used = buildSet {
            index.albums.forEach { a -> a.tracks.forEach { add(it.trackId) } }
            index.playlists.forEach { p -> p.tracks.forEach { add(it.trackId) } }
        }
        val toRemove = candidateIds.filterNot { it in used }.toSet()
        toRemove.forEach { trackFile(it).delete() }
        return index.copy(tracks = index.tracks.filterNot { it.track.trackId in toRemove })
    }

    private fun streamDownloadToFile(
        urlStr: String,
        dest: File,
        decryptor: DeezerCrypto.BlockDecryptor?,
    ) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36")
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw DeezerException.Http("CDN returned status ${conn.responseCode}")
            }
            conn.inputStream.use { input ->
                dest.outputStream().buffered(16 * 1024).use { output ->
                    val blockBuf = ByteArray(DeezerCrypto.BLOCK_SIZE)
                    var blockIdx = 0L
                    while (true) {
                        var filled = 0
                        while (filled < DeezerCrypto.BLOCK_SIZE) {
                            val n = input.read(blockBuf, filled, DeezerCrypto.BLOCK_SIZE - filled)
                            if (n < 0) break
                            filled += n
                        }
                        if (filled == 0) break
                        if (decryptor != null && filled == DeezerCrypto.BLOCK_SIZE) {
                            decryptor.decryptBlockInPlace(blockBuf, 0, filled, blockIdx)
                        }
                        output.write(blockBuf, 0, filled)
                        blockIdx++
                    }
                    output.flush()
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun trackToJson(t: TrackData) = JSONObject().apply {
        put("track_id", t.trackId)
        put("title", t.title)
        put("artist", t.artist)
        put("artist_id", t.artistId ?: "")
        put("album", t.album)
        put("duration", t.duration)
        put("album_picture", t.albumPicture)
        put("album_id", t.albumId ?: "")
    }

    private fun trackFromJson(o: JSONObject) = TrackData(
        trackId = o.optString("track_id"),
        title = o.optString("title"),
        artist = o.optString("artist"),
        artistId = o.optString("artist_id").ifEmpty { null },
        album = o.optString("album"),
        duration = o.optString("duration", "0"),
        albumPicture = o.optString("album_picture"),
        albumId = o.optString("album_id").ifEmpty { null },
    )

    private fun albumToJson(a: AlbumDetail) = JSONObject().apply {
        put("album_id", a.albumId)
        put("title", a.title)
        put("artist", a.artist)
        put("artist_id", a.artistId ?: "")
        put("nb_tracks", a.nbTracks)
        put("release_date", a.releaseDate)
        put("cover_url", a.coverUrl)
        put("label", a.label)
        put("tracks", JSONArray().apply { a.tracks.forEach { put(trackToJson(it)) } })
    }

    private fun albumFromJson(o: JSONObject): AlbumDetail {
        val arr = o.optJSONArray("tracks")
        val tracks = if (arr != null) {
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::trackFromJson) }
        } else {
            emptyList()
        }
        return AlbumDetail(
            albumId = o.optString("album_id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            artistId = o.optString("artist_id").ifEmpty { null },
            nbTracks = o.optLong("nb_tracks", tracks.size.toLong()),
            releaseDate = o.optString("release_date"),
            coverUrl = o.optString("cover_url"),
            label = o.optString("label"),
            tracks = tracks,
        )
    }

    private fun playlistToJson(p: PlaylistDetail) = JSONObject().apply {
        put("playlist_id", p.playlistId)
        put("title", p.title)
        put("creator", p.creator)
        put("nb_tracks", p.nbTracks)
        put("cover_url", p.coverUrl)
        put("tracks", JSONArray().apply { p.tracks.forEach { put(trackToJson(it)) } })
    }

    private fun playlistFromJson(o: JSONObject): PlaylistDetail {
        val arr = o.optJSONArray("tracks")
        val tracks = if (arr != null) {
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::trackFromJson) }
        } else {
            emptyList()
        }
        return PlaylistDetail(
            playlistId = o.optString("playlist_id"),
            title = o.optString("title"),
            creator = o.optString("creator"),
            nbTracks = o.optLong("nb_tracks", tracks.size.toLong()),
            coverUrl = o.optString("cover_url"),
            tracks = tracks,
        )
    }

    companion object {
        private val SAFE_TRACK_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
    }
}
