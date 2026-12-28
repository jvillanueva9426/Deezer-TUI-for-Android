package com.deezertui.android.core

import androidx.compose.ui.graphics.Color

sealed class DeezerException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Http(message: String, cause: Throwable? = null) : DeezerException(message, cause)
    class Api(message: String) : DeezerException(message)
    class Auth(message: String) : DeezerException(message)
    class Decrypt(message: String, cause: Throwable? = null) : DeezerException(message, cause)
    class TrackUnavailable(message: String) : DeezerException(message)
    class QualityUnavailable : DeezerException("No track available in requested quality")
    class TrackAlreadyInPlaylist : DeezerException("Track is already in this playlist")
}

enum class AudioQuality(val apiFormat: String, val label: String, val badge: String) {
    MP3_64("MP3_64", "MP3 64 kbps", "MP3 64"),
    MP3_128("MP3_128", "MP3 128 kbps", "MP3 128"),
    MP3_320("MP3_320", "MP3 320 kbps (Premium)", "MP3 320"),
    FLAC("FLAC", "FLAC (HiFi Lossless)", "FLAC");

    fun fallback(): AudioQuality? = when (this) {
        FLAC -> MP3_320
        MP3_320 -> MP3_128
        MP3_128 -> MP3_64
        MP3_64 -> null
    }

    /**
     * Exact fallback order from deezer-core: self and below first, then above.
     */
    fun allFallbacks(): List<AudioQuality> {
        val allDesc = listOf(FLAC, MP3_320, MP3_128, MP3_64)
        val result = mutableListOf<AudioQuality>()
        var q: AudioQuality? = this
        while (q != null) {
            result.add(q)
            q = q.fallback()
        }
        for (quality in allDesc) {
            if (quality == this) break
            if (quality !in result) result.add(quality)
        }
        return result
    }

    companion object {
        fun fromConfig(value: String?): AudioQuality = when (value?.uppercase()) {
            "MP3_64" -> MP3_64
            "MP3_128" -> MP3_128
            "MP3_320" -> MP3_320
            "FLAC" -> FLAC
            else -> MP3_128
        }
    }
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE;

    fun next(): RepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

enum class AppLanguage(val code: String, val label: String) {
    ES("es", "Español"),
    EN("en", "English");

    companion object {
        fun fromCode(code: String?): AppLanguage = when (code?.lowercase()) {
            "en" -> EN
            else -> ES
        }
    }
}

enum class LayoutMode(val key: String, val label: String) {
    MODERN("modern", "Modern (Sidebar)"),
    CLASSIC("classic", "Classic (Tabs)");

    companion object {
        fun fromKey(key: String?): LayoutMode = when (key?.lowercase()) {
            "classic" -> CLASSIC
            else -> MODERN
        }
    }
}

/**
 * All 11 official Deezer themes ported faithfully from deezer-tui/src/theme.rs.
 */
enum class ThemeId(
    val key: String,
    val label: String,
    val primary: Color,
    val secondary: Color,
    val background: Color,
    val surface: Color,
    val border: Color,
) {
    DARK_PURPLE(
        key = "dark_purple",
        label = "Dark Purple",
        primary = Color(162, 0, 255),
        secondary = Color(239, 84, 105),
        background = Color(18, 18, 18),
        surface = Color(30, 30, 30),
        border = Color(60, 60, 60),
    ),
    CRIMSON(
        key = "crimson",
        label = "Crimson",
        primary = Color(220, 40, 60),
        secondary = Color(255, 107, 107),
        background = Color(46, 10, 10),
        surface = Color(58, 20, 20),
        border = Color(90, 58, 58),
    ),
    EMERALD(
        key = "emerald",
        label = "Emerald",
        primary = Color(46, 204, 113),
        secondary = Color(0, 210, 255),
        background = Color(10, 36, 24),
        surface = Color(20, 48, 34),
        border = Color(58, 90, 74),
    ),
    AMBER(
        key = "amber",
        label = "Amber",
        primary = Color(240, 165, 0),
        secondary = Color(255, 209, 102),
        background = Color(36, 22, 8),
        surface = Color(50, 34, 16),
        border = Color(90, 74, 58),
    ),
    MAGENTA(
        key = "magenta",
        label = "Magenta",
        primary = Color(255, 0, 200),
        secondary = Color(255, 105, 180),
        background = Color(36, 10, 30),
        surface = Color(50, 20, 42),
        border = Color(90, 58, 80),
    ),
    HALLOWEEN(
        key = "halloween",
        label = "Halloween",
        primary = Color(255, 140, 0),
        secondary = Color(162, 0, 255),
        background = Color(30, 10, 50),
        surface = Color(42, 18, 65),
        border = Color(80, 50, 90),
    ),
    DARK_ORANGE(
        key = "dark_orange",
        label = "Dark Orange",
        primary = Color(255, 140, 0),
        secondary = Color(255, 165, 0),
        background = Color(18, 18, 18),
        surface = Color(30, 30, 30),
        border = Color(60, 60, 60),
    ),
    DARK_PINK(
        key = "dark_pink",
        label = "Dark Pink",
        primary = Color(255, 20, 147),
        secondary = Color(255, 105, 180),
        background = Color(18, 18, 18),
        surface = Color(30, 30, 30),
        border = Color(60, 60, 60),
    ),
    DARK_RED(
        key = "dark_red",
        label = "Dark Red",
        primary = Color(220, 20, 60),
        secondary = Color(255, 68, 68),
        background = Color(18, 18, 18),
        surface = Color(30, 30, 30),
        border = Color(60, 60, 60),
    ),
    DARK_YELLOW(
        key = "dark_yellow",
        label = "Dark Yellow",
        primary = Color(240, 200, 0),
        secondary = Color(255, 230, 100),
        background = Color(18, 18, 18),
        surface = Color(30, 30, 30),
        border = Color(60, 60, 60),
    ),
    DARK_BLUE(
        key = "dark_blue",
        label = "Dark Blue",
        primary = Color(60, 120, 255),
        secondary = Color(100, 160, 255),
        background = Color(14, 16, 22),
        surface = Color(22, 26, 36),
        border = Color(50, 55, 75),
    );

    companion object {
        fun fromKey(key: String?): ThemeId =
            entries.firstOrNull { it.key == key } ?: DARK_PURPLE
    }
}

data class Session(
    val apiToken: String,
    val licenseToken: String,
    val userId: Long,
    val userName: String,
    val offerName: String = "",
    val webHq: Boolean = false,
    val webLossless: Boolean = false,
    val licenseCountry: String = "",
)

data class FamilyProfile(
    val userId: Long,
    val name: String,
)

data class TrackData(
    val trackId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String = "",
    val duration: String = "0",
    val albumPicture: String = "",
    val albumId: String? = null,
    val trackToken: String? = null,
    val md5Origin: String = "",
    val fallbackId: String? = null,
    val directStreamUrl: String? = null,
    val dateAdd: Long = 0L,
) {
    val durationSecs: Long get() = duration.toLongOrNull() ?: 0L
    val hasTrackToken: Boolean get() = !trackToken.isNullOrEmpty()
    val isUserUploaded: Boolean get() = trackId.startsWith("-")

    fun coverUrl(size: Int = 500): String? {
        if (albumPicture.isBlank()) return null
        if (albumPicture.startsWith("http://") || albumPicture.startsWith("https://")) {
            return albumPicture
        }
        return "https://e-cdns-images.dzcdn.net/images/cover/$albumPicture/${size}x${size}-000000-80-0-0.jpg"
    }

    /**
     * Exact equivalent of TrackData::with_identity_of from deezer-core:
     * keeps requested track identity when a FALLBACK SNG_ID was substituted.
     */
    fun withIdentityOf(requested: TrackData): TrackData {
        if (trackId == requested.trackId) return this
        return requested.copy(duration = duration)
    }
}

data class ArtistData(
    val artistId: String,
    val name: String,
    val nbFan: Long = 0L,
    val pictureUrl: String = "",
)

data class AlbumData(
    val albumId: String,
    val title: String,
    val artist: String,
    val nbTracks: Long = 0L,
    val releaseDate: String = "",
    val nbFan: Long = 0L,
    val coverUrl: String = "",
)

data class PlaylistData(
    val playlistId: String,
    val title: String,
    val nbSongs: Long = 0L,
    val author: String = "",
    val collaborative: Boolean = false,
    val pictureUrl: String = "",
)

data class PodcastData(
    val showId: String,
    val name: String,
    val description: String = "",
    val pictureUrl: String = "",
)

data class EpisodeData(
    val episodeId: String,
    val title: String,
    val showId: String? = null,
    val showName: String = "",
    val duration: String = "0",
    val directStreamUrl: String? = null,
    val trackToken: String? = null,
    val md5Origin: String = "",
    val pictureUrl: String = "",
) {
    fun toTrack(): TrackData = TrackData(
        trackId = episodeId,
        title = title,
        artist = showName,
        artistId = null,
        album = "",
        duration = duration,
        albumPicture = pictureUrl,
        albumId = null,
        trackToken = trackToken,
        md5Origin = md5Origin,
        fallbackId = null,
        directStreamUrl = directStreamUrl,
        dateAdd = 0L,
    )
}

data class ProfileData(
    val userId: Long,
    val name: String,
    val pictureUrl: String = "",
)

data class RadioData(
    val id: Long,
    val title: String,
    val description: String = "",
    val pictureUrl: String = "",
)

data class MoodItem(
    val id: String,
    val title: String,
    val target: String = "",
    val radioId: Long? = null,
)

data class GenreData(
    val id: Long,
    val name: String,
    val picture: String = "",
)

data class GenreDetail(
    val genreId: Long,
    val name: String,
    val tracks: List<TrackData> = emptyList(),
    val newReleases: List<AlbumData> = emptyList(),
    val albums: List<AlbumData> = emptyList(),
    val artists: List<ArtistData> = emptyList(),
    val playlists: List<PlaylistData> = emptyList(),
    val radios: List<RadioData> = emptyList(),
)

data class AlbumDetail(
    val albumId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val nbTracks: Long,
    val releaseDate: String,
    val coverUrl: String,
    val label: String,
    val tracks: List<TrackData>,
)

data class ArtistAlbumEntry(
    val albumId: String,
    val title: String,
    val releaseDate: String,
    val fans: Long,
    val recordType: String,
    val coverUrl: String = "",
) {
    fun isLive(): Boolean {
        val lower = title.lowercase()
        return lower.contains("live") || lower.contains("concert") || lower.contains("en direct")
    }
}

data class SimilarArtistEntry(
    val artistId: String,
    val name: String,
    val nbFan: Long,
    val pictureUrl: String = "",
)

enum class ArtistSubTab {
    TOP_TRACKS, ALBUMS, LIVES, OTHER, SIMILAR
}

data class ArtistDetail(
    val artistId: String,
    val name: String,
    val nbFan: Long,
    val pictureUrl: String,
    val topTracks: List<TrackData>,
    val albums: List<ArtistAlbumEntry>,
    val similarArtists: List<SimilarArtistEntry> = emptyList(),
) {
    fun albumsForTab(tab: ArtistSubTab): List<ArtistAlbumEntry> = albums.filter { a ->
        when (tab) {
            ArtistSubTab.ALBUMS -> a.recordType == "album" && !a.isLive()
            ArtistSubTab.LIVES -> a.isLive()
            ArtistSubTab.OTHER -> a.recordType != "album" && !a.isLive()
            ArtistSubTab.TOP_TRACKS, ArtistSubTab.SIMILAR -> false
        }
    }
}

data class PlaylistDetail(
    val playlistId: String,
    val title: String,
    val creator: String,
    val nbTracks: Long,
    val coverUrl: String = "",
    val tracks: List<TrackData>,
    val canEdit: Boolean = false,
)

enum class PlaylistSortMode(val labelEs: String, val labelEn: String) {
    DEFAULT("Por defecto", "Default"),
    RECENTLY_ADDED("Recientes", "Recently added"),
    TITLE("Título", "Title"),
    ARTIST("Artista", "Artist"),
    ALBUM("Álbum", "Album"),
    DURATION("Duración", "Duration"),
}

enum class ItemKind {
    TRACK, ARTIST, ALBUM, PLAYLIST, PODCAST, EPISODE, PROFILE
}

data class DisplayItem(
    val title: String,
    val subtitle: String,
    val extra: String = "",
    val durationOrCount: String = "",
    val imageUrl: String? = null,
    val track: TrackData? = null,
    val albumId: String? = null,
    val playlistId: String? = null,
    val artistId: String? = null,
    val showId: String? = null,
    val kind: ItemKind,
) {
    companion object {
        fun fromTrack(track: TrackData) = DisplayItem(
            title = track.title,
            subtitle = track.artist,
            extra = track.album,
            durationOrCount = formatDuration(track.durationSecs),
            imageUrl = track.coverUrl(264),
            track = track,
            albumId = track.albumId,
            artistId = track.artistId,
            kind = ItemKind.TRACK,
        )

        fun fromArtist(artist: ArtistData) = DisplayItem(
            title = artist.name,
            subtitle = formatFans(artist.nbFan),
            imageUrl = artist.pictureUrl.ifBlank { null },
            artistId = artist.artistId,
            kind = ItemKind.ARTIST,
        )

        fun fromAlbum(album: AlbumData) = DisplayItem(
            title = album.title,
            subtitle = album.artist,
            extra = album.releaseDate,
            durationOrCount = if (album.nbTracks > 0) "${album.nbTracks}" else "",
            imageUrl = album.coverUrl.ifBlank { null },
            albumId = album.albumId,
            kind = ItemKind.ALBUM,
        )

        fun fromPlaylist(playlist: PlaylistData) = DisplayItem(
            title = playlist.title,
            subtitle = playlist.author,
            durationOrCount = "${playlist.nbSongs}",
            imageUrl = playlist.pictureUrl.ifBlank { null },
            playlistId = playlist.playlistId,
            kind = ItemKind.PLAYLIST,
        )

        fun fromPodcast(podcast: PodcastData) = DisplayItem(
            title = podcast.name,
            subtitle = podcast.description,
            imageUrl = podcast.pictureUrl.ifBlank { null },
            showId = podcast.showId,
            kind = ItemKind.PODCAST,
        )

        fun fromEpisode(episode: EpisodeData) = DisplayItem(
            title = episode.title,
            subtitle = episode.showName,
            durationOrCount = formatDuration(episode.duration.toLongOrNull() ?: 0L),
            imageUrl = episode.pictureUrl.ifBlank { null },
            track = episode.toTrack(),
            showId = episode.showId,
            kind = ItemKind.EPISODE,
        )

        fun fromProfile(profile: ProfileData) = DisplayItem(
            title = profile.name,
            subtitle = "",
            imageUrl = profile.pictureUrl.ifBlank { null },
            kind = ItemKind.PROFILE,
        )
    }
}

enum class EqPreset(val label: String, val gains: FloatArray?) {
    FLAT("Flat", floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    BASS_BOOST("Bass Boost", floatArrayOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)),
    BASS_REDUCER("Bass Reducer", floatArrayOf(-6f, -5f, -4f, -2f, 0f, 0f, 0f, 0f, 0f, 0f)),
    TREBLE_BOOST("Treble Boost", floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 2f, 4f, 5f, 6f)),
    VOCAL("Vocal", floatArrayOf(-2f, -2f, -1f, 1f, 3f, 4f, 3f, 1f, 0f, -1f)),
    ROCK("Rock", floatArrayOf(5f, 4f, 2f, -1f, -2f, -1f, 1f, 3f, 4f, 5f)),
    POP("Pop", floatArrayOf(-1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 0f, 1f)),
    ELECTRONIC("Electronic", floatArrayOf(5f, 4f, 1f, 0f, -2f, 1f, 0f, 1f, 4f, 5f)),
    CLASSICAL("Classical", floatArrayOf(4f, 3f, 2f, 1f, -1f, -1f, 0f, 2f, 3f, 4f)),
    CUSTOM("Custom", null);

    companion object {
        val SELECTABLE = listOf(
            FLAT, BASS_BOOST, BASS_REDUCER, TREBLE_BOOST, VOCAL, ROCK, POP, ELECTRONIC, CLASSICAL
        )
    }
}

data class EqSettings(
    val enabled: Boolean = false,
    val preset: EqPreset = EqPreset.FLAT,
    val gains: List<Float> = List(10) { 0f },
    val preamp: Float = 0f,
) {
    fun withPreset(newPreset: EqPreset): EqSettings {
        val newGains = newPreset.gains?.toList() ?: gains
        return copy(preset = newPreset, gains = newGains)
    }

    fun withBandGain(band: Int, gainDb: Float): EqSettings {
        if (band !in 0 until 10) return this
        val next = gains.toMutableList()
        next[band] = gainDb.coerceIn(-12f, 12f)
        return copy(preset = EqPreset.CUSTOM, gains = next)
    }

    fun withPreamp(gainDb: Float): EqSettings =
        copy(preamp = gainDb.coerceIn(-12f, 12f))
}

fun formatDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60
    val secs = safe % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}

fun formatFans(n: Long): String = when {
    n >= 1_000_000 -> String.format("%.1fM fans", n / 1_000_000.0)
    n >= 1_000 -> String.format("%.1fK fans", n / 1_000.0)
    else -> "$n fans"
}
