package com.deezertui.android.core

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpCookie
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

/**
 * Full native Kotlin port of `deezer-core/src/api/` (`auth.rs`, `gateway.rs`, `media.rs`, `releases.rs`).
 *
 * Preserves the exact Deezer ARL token cookie flow, Family profile switching,
 * automatic CSRF `api_token` refresh, GraphQL JWT caching & refresh, and
 * BF_CBC_STRIPE media URL resolution.
 */
class DeezerApiClient {
    companion object {
        private const val DEEZER_URL = "https://www.deezer.com"
        private const val GW_LIGHT_URL = "https://www.deezer.com/ajax/gw-light.php"
        private const val MEDIA_URL = "https://media.deezer.com/v1/get_url"
        private const val AUTH_JWT_URL = "https://auth.deezer.com/login/arl?jo=p&rto=c&i=c"
        private const val AUTH_PROFILE_JWT_URL = "https://auth.deezer.com/login/arl?jo=p&rto=c&i=p"
        private const val PIPE_GRAPHQL_URL = "https://pipe.deezer.com/api"
        private const val NEW_RELEASES_URL = "https://www.deezer.com/en/channels/new"
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val GENRE_CHANNELS: Map<Long, String> = mapOf(
            2L to "afro",
            52L to "french",
            75L to "brazilian",
            84L to "country",
            85L to "alternative",
            98L to "classical",
            106L to "electronic",
            113L to "dance",
            116L to "rap",
            129L to "jazz",
            132L to "pop",
            144L to "reggae",
            152L to "rock",
            153L to "blues",
            165L to "rnb",
            197L to "latin",
            464L to "metal",
            466L to "folk",
        )
    }

    private var cookieManager = CookieManager(null, CookiePolicy.ACCEPT_ALL)
    private val gwRefreshLock = Mutex()
    private val stateLock = Any()

    @Volatile
    private var currentSession: Session? = null

    @Volatile
    private var cachedFamilyProfiles: List<FamilyProfile> = emptyList()

    @Volatile
    private var profileAuth: Pair<Long, String>? = null

    @Volatile
    private var jwtCache: String? = null

    fun session(): Session? = currentSession
    fun isAuthenticated(): Boolean = currentSession != null
    fun familyProfiles(): List<FamilyProfile> = cachedFamilyProfiles

    fun logout() {
        synchronized(stateLock) {
            cookieManager = CookieManager(null, CookiePolicy.ACCEPT_ALL)
            currentSession = null
            cachedFamilyProfiles = emptyList()
            profileAuth = null
            jwtCache = null
        }
    }

    /**
     * Authenticate with the user's ARL token intact, optionally selecting a Family profile.
     */
    suspend fun loginArlWithProfile(arl: String, profileId: Long? = null): Session =
        withContext(Dispatchers.IO) {
            logout()
            try {
                loginInner(arl, profileId)
            } catch (e: Exception) {
                synchronized(stateLock) {
                    currentSession = null
                    profileAuth = null
                    jwtCache = null
                }
                throw e
            }
        }

    private suspend fun loginInner(arl: String, profileId: Long?): Session {
        val arlCookie = HttpCookie("arl", arl).apply {
            domain = ".deezer.com"
            path = "/"
            version = 0
        }
        cookieManager.cookieStore.add(URI(DEEZER_URL), arlCookie)

        val body = fetchLoginData()
        var session = parseUserData(body, expectedUserId = null)
        val results = body.optJSONObject("results")
        val multi = results?.optJSONObject("USER")?.optJSONObject("MULTI_ACCOUNT")
        val familyAdmin = multi?.optBoolean("ENABLED", false) == true &&
            multi.optBoolean("IS_SUB_ACCOUNT", false) != true

        currentSession = session

        if (familyAdmin) {
            try {
                cachedFamilyProfiles = fetchFamilyProfiles(session.userId)
            } catch (e: Exception) {
                if (profileId == null) throw e
            }
        }

        if (profileId != null && profileId != session.userId) {
            gwCall("user.loginMulti", JSONObject().put("account_id", profileId))
            val switchedBody = fetchLoginData()
            session = parseUserData(switchedBody, expectedUserId = profileId)
            profileAuth = profileId to arl
        }

        currentSession = session
        return session
    }

    private suspend fun fetchFamilyProfiles(currentId: Long): List<FamilyProfile> {
        val results = gwCallAny("deezer.getChildAccounts", JSONObject())
        val arr = results as? JSONArray
            ?: throw DeezerException.Api("Invalid Family profile list")
        val profiles = mutableListOf<FamilyProfile>()
        for (i in 0 until arr.length()) {
            val entry = arr.optJSONObject(i) ?: continue
            val uid = parseJsonLong(entry.opt("USER_ID"))
            val name = entry.optString("BLOG_NAME", "")
            val loggable = entry.optJSONObject("EXTRA_FAMILY")?.optBoolean("IS_LOGGABLE_AS", false) == true
            if (uid > 0 && (uid == currentId || loggable)) {
                profiles.add(FamilyProfile(userId = uid, name = name))
            }
        }
        return profiles
    }

    private fun fetchLoginData(): JSONObject {
        val url = "$GW_LIGHT_URL?method=deezer.getUserData&input=3&api_version=1.0&api_token="
        return postJson(url, JSONObject(), includeCookies = true)
    }

    private fun parseUserData(body: JSONObject, expectedUserId: Long?): Session {
        val results = body.optJSONObject("results")
            ?: throw DeezerException.Api("Missing 'results' in response")
        val user = results.optJSONObject("USER")
            ?: throw DeezerException.Api("Missing 'USER' in response")
        val userId = parseJsonLong(user.opt("USER_ID"))
        if (userId == 0L) {
            throw DeezerException.Auth("Invalid ARL token")
        }
        if (expectedUserId != null && expectedUserId != userId) {
            throw DeezerException.Auth("Deezer did not select the requested Family profile")
        }
        val options = user.optJSONObject("OPTIONS") ?: JSONObject()
        val offerName = results.optJSONObject("OFFER")?.optString("OFFER_NAME", "") ?: ""
        return Session(
            apiToken = results.optString("checkForm", ""),
            licenseToken = options.optString("license_token", ""),
            userId = userId,
            userName = user.optString("BLOG_NAME", ""),
            offerName = offerName,
            webHq = options.optBoolean("web_hq", false),
            webLossless = options.optBoolean("web_lossless", false),
            licenseCountry = options.optString("license_country", ""),
        )
    }

    private fun requireSession(): Session =
        currentSession ?: throw DeezerException.Auth("Not authenticated")

    private suspend fun refreshGwSession(failedToken: String): String = gwRefreshLock.withLock {
        val current = requireSession()
        if (current.apiToken != failedToken && current.apiToken.isNotEmpty()) {
            return@withLock current.apiToken
        }

        val body = fetchLoginData()
        var refreshed = parseUserData(body, expectedUserId = null)

        if (refreshed.userId != current.userId) {
            val pAuth = profileAuth
            if (pAuth != null && pAuth.first == current.userId) {
                gwPostOnce(
                    method = "user.loginMulti",
                    params = JSONObject().put("account_id", pAuth.first),
                    apiToken = refreshed.apiToken,
                )
                val switchedBody = fetchLoginData()
                refreshed = parseUserData(switchedBody, expectedUserId = pAuth.first)
            } else {
                throw DeezerException.Auth("Deezer session switched to an unexpected account")
            }
        }

        currentSession = refreshed
        refreshed.apiToken
    }

    private fun gwPostOnce(method: String, params: JSONObject, apiToken: String): JSONObject {
        val url = "$GW_LIGHT_URL?method=$method&input=3&api_version=1.0&api_token=$apiToken"
        val body = postJson(url, params, includeCookies = true)
        val errObj = body.optJSONObject("error")
        if (errObj != null && errObj.length() > 0) {
            throw DeezerException.Api(errObj.toString())
        }
        return body
    }

    private suspend fun gwPost(method: String, params: JSONObject): JSONObject {
        val token = requireSession().apiToken
        return try {
            gwPostOnce(method, params, token)
        } catch (e: DeezerException.Api) {
            if (e.message?.contains("VALID_TOKEN_REQUIRED") == true) {
                val fresh = refreshGwSession(token)
                gwPostOnce(method, params, fresh)
            } else {
                throw e
            }
        }
    }

    private suspend fun gwCall(method: String, params: JSONObject): JSONObject {
        val body = gwPost(method, params)
        return body.optJSONObject("results")
            ?: throw DeezerException.Api("Missing 'results' object in $method response")
    }

    private suspend fun gwCallAny(method: String, params: JSONObject): Any {
        val body = gwPost(method, params)
        return body.opt("results")
            ?: throw DeezerException.Api("Missing 'results' in $method response")
    }

    private suspend fun gwCallVoid(method: String, params: JSONObject) {
        gwPost(method, params)
    }

    // ── Track & Media URLs ───────────────────────────────────────────────────

    suspend fun getTrack(songId: String): TrackData = withContext(Dispatchers.IO) {
        val res = gwCall("song.getData", JSONObject().put("sng_id", songId))
        parseTrack(res)
    }

    suspend fun getTracks(songIds: List<String>): List<TrackData> = withContext(Dispatchers.IO) {
        if (songIds.isEmpty()) return@withContext emptyList()
        val idArr = JSONArray()
        songIds.forEach { id ->
            val n = id.toLongOrNull()
            if (n != null) idArr.put(n) else idArr.put(id)
        }
        val res = gwCall("song.getListData", JSONObject().put("sng_ids", idArr))
        val data = res.optJSONArray("data") ?: return@withContext emptyList()
        parseTrackArray(data)
    }

    suspend fun ensureTrackToken(track: TrackData): TrackData {
        if (track.hasTrackToken || !track.directStreamUrl.isNullOrEmpty()) return track
        return getTrack(track.trackId)
    }

    suspend fun getStreamUrl(
        track: TrackData,
        quality: AudioQuality,
    ): Pair<String, AudioQuality> = withContext(Dispatchers.IO) {
        val session = requireSession()
        val trackToken = track.trackToken?.takeIf { it.isNotEmpty() }
            ?: throw DeezerException.TrackUnavailable("Missing TRACK_TOKEN")

        val candidates: List<Pair<AudioQuality, String>> = if (track.isUserUploaded) {
            listOf(AudioQuality.MP3_128 to "MP3_MISC")
        } else {
            quality.allFallbacks().map { it to it.apiFormat }
        }

        for ((q, fmt) in candidates) {
            val payload = JSONObject().apply {
                put("license_token", session.licenseToken)
                put(
                    "media",
                    JSONArray().put(
                        JSONObject().apply {
                            put("type", "FULL")
                            put(
                                "formats",
                                JSONArray().put(
                                    JSONObject().apply {
                                        put("cipher", "BF_CBC_STRIPE")
                                        put("format", fmt)
                                    }
                                )
                            )
                        }
                    )
                )
                put("track_tokens", JSONArray().put(trackToken))
            }

            val body = postJson(MEDIA_URL, payload, includeCookies = true)
            val url = body.optJSONArray("data")
                ?.optJSONObject(0)
                ?.optJSONArray("media")
                ?.optJSONObject(0)
                ?.optJSONArray("sources")
                ?.optJSONObject(0)
                ?.optString("url", "")
                ?.takeIf { it.isNotEmpty() }

            if (url != null) {
                return@withContext url to q
            }
        }

        throw DeezerException.QualityUnavailable()
    }

    suspend fun logListen(
        trackId: String,
        format: String,
        ctxtId: String = "0",
        ctxtType: String = "search_page",
    ) = withContext(Dispatchers.IO) {
        val tsListen = System.currentTimeMillis() / 1000L
        val params = JSONObject().put(
            "params",
            JSONObject().apply {
                put("ts_listen", tsListen)
                put("type", 0)
                put(
                    "stat",
                    JSONObject().apply {
                        put("seek", 0)
                        put("pause", 0)
                        put("sync", 1)
                    }
                )
                put(
                    "media",
                    JSONObject().apply {
                        put("id", parseIdValue(trackId))
                        put("type", "song")
                        put("format", format)
                    }
                )
                put(
                    "ctxt",
                    JSONObject().apply {
                        put("id", parseIdValue(ctxtId))
                        put("t", ctxtType)
                    }
                )
            }
        )
        runCatching { gwCallVoid("log.listen", params) }
    }

    // ── Search ───────────────────────────────────────────────────────────────

    suspend fun searchAll(query: String): List<DisplayItem> = withContext(Dispatchers.IO) {
        coroutineScope {
            val gwDeferred = async {
                gwCall(
                    "deezer.pageSearch",
                    JSONObject().apply {
                        put("query", query)
                        put("filter", "ALL")
                        put("output", "TRACK")
                        put("start", 0)
                        put("nb", 40)
                    }
                )
            }
            val albumsDeferred = async {
                runCatching { searchAlbumsPublic(query) }.getOrDefault(emptyList())
            }
            buildAllResults(gwDeferred.await(), albumsDeferred.await())
        }
    }

    suspend fun searchCategory(query: String, category: String): List<DisplayItem> =
        withContext(Dispatchers.IO) {
            if (category == "ALBUM") {
                return@withContext searchAlbumsPublic(query)
            }
            val res = gwCall(
                "deezer.pageSearch",
                JSONObject().apply {
                    put("query", query)
                    put("filter", "ALL")
                    put("output", "TRACK")
                    put("start", 0)
                    put("nb", 40)
                }
            )
            val data = res.optJSONObject(category)?.optJSONArray("data")
                ?: return@withContext emptyList()
            when (category) {
                "TRACK" -> parseTrackArray(data).map { DisplayItem.fromTrack(it) }
                "ARTIST" -> (0 until data.length()).mapNotNull { i ->
                    data.optJSONObject(i)?.let { DisplayItem.fromArtist(parseArtistGw(it)) }
                }
                "PLAYLIST" -> (0 until data.length()).mapNotNull { i ->
                    data.optJSONObject(i)?.let { DisplayItem.fromPlaylist(parsePlaylistGw(it)) }
                }
                "SHOW" -> (0 until data.length()).mapNotNull { i ->
                    data.optJSONObject(i)?.let { DisplayItem.fromPodcast(parsePodcastGw(it)) }
                }
                "EPISODE" -> (0 until data.length()).mapNotNull { i ->
                    data.optJSONObject(i)?.let { DisplayItem.fromEpisode(parseEpisodeGw(it)) }
                }
                "USER" -> (0 until data.length()).mapNotNull { i ->
                    data.optJSONObject(i)?.let { DisplayItem.fromProfile(parseProfileGw(it)) }
                }
                else -> emptyList()
            }
        }

    private fun searchAlbumsPublic(query: String): List<DisplayItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val resp = getJson("https://api.deezer.com/search/album?q=$encoded&limit=40")
        val data = resp.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val e = data.optJSONObject(i) ?: return@mapNotNull null
            val id = e.optLong("id", 0L).takeIf { it > 0 }?.toString() ?: return@mapNotNull null
            DisplayItem.fromAlbum(
                AlbumData(
                    albumId = id,
                    title = e.optString("title", ""),
                    artist = e.optJSONObject("artist")?.optString("name", "") ?: "",
                    nbTracks = e.optLong("nb_tracks", 0L),
                    coverUrl = e.optString("cover_big")
                        .ifEmpty { e.optString("cover_medium") },
                )
            )
        }
    }

    // ── Favorites & Library ──────────────────────────────────────────────────

    suspend fun getFavorites(): List<TrackData> = withContext(Dispatchers.IO) {
        val session = requireSession()
        val res = gwCall(
            "favorite_song.getList",
            JSONObject().apply {
                put("user_id", session.userId)
                put("start", 0)
                put("nb", 2000)
            }
        )
        val data = res.optJSONArray("data") ?: return@withContext emptyList()
        parseTrackArray(data)
    }

    suspend fun getListeningHistory(): List<TrackData> = withContext(Dispatchers.IO) {
        runCatching {
            val res = gwCall("user.getSongsHistory", JSONObject().put("nb", 200))
            extractHistoryTracks(res)
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it }

        val session = requireSession()
        runCatching {
            val res = gwCall(
                "deezer.pageProfile",
                JSONObject().apply {
                    put("user_id", session.userId)
                    put("tab", "listening_history")
                    put("nb", 200)
                }
            )
            res.optJSONObject("TAB")?.optJSONObject("listening_history")?.let {
                extractHistoryTracks(it)
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it }

        getFavorites()
    }

    suspend fun getFavoriteArtists(): List<DisplayItem> = withContext(Dispatchers.IO) {
        val session = requireSession()
        val resp = getJson("https://api.deezer.com/user/${session.userId}/artists?limit=2000")
        val data = resp.optJSONArray("data") ?: return@withContext emptyList()
        (0 until data.length()).mapNotNull { i ->
            val e = data.optJSONObject(i) ?: return@mapNotNull null
            val id = e.optLong("id", 0L).takeIf { it > 0 }?.toString() ?: return@mapNotNull null
            DisplayItem.fromArtist(
                ArtistData(
                    artistId = id,
                    name = e.optString("name", ""),
                    nbFan = e.optLong("nb_fan", 0L),
                    pictureUrl = e.optString("picture_big")
                        .ifEmpty { e.optString("picture_medium") },
                )
            )
        }
    }

    suspend fun getFavoriteAlbums(): List<DisplayItem> = withContext(Dispatchers.IO) {
        val session = requireSession()
        val resp = getJson("https://api.deezer.com/user/${session.userId}/albums?limit=2000")
        val data = resp.optJSONArray("data") ?: return@withContext emptyList()
        (0 until data.length()).mapNotNull { i ->
            val e = data.optJSONObject(i) ?: return@mapNotNull null
            val id = e.optLong("id", 0L).takeIf { it > 0 }?.toString() ?: return@mapNotNull null
            DisplayItem.fromAlbum(
                AlbumData(
                    albumId = id,
                    title = e.optString("title", ""),
                    artist = e.optJSONObject("artist")?.optString("name", "") ?: "",
                    nbTracks = e.optLong("nb_tracks", 0L),
                    releaseDate = e.optString("release_date", ""),
                    coverUrl = e.optString("cover_big")
                        .ifEmpty { e.optString("cover_medium") },
                )
            )
        }
    }

    private suspend fun fetchProfilePlaylistsRaw(): List<JSONObject> {
        val session = requireSession()
        val res = gwCall(
            "deezer.pageProfile",
            JSONObject().apply {
                put("user_id", session.userId)
                put("tab", "playlists")
                put("nb", 2000)
            }
        )
        val arr = res.optJSONObject("TAB")
            ?.optJSONObject("playlists")
            ?.optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    suspend fun getPlaylists(): List<DisplayItem> = withContext(Dispatchers.IO) {
        fetchProfilePlaylistsRaw().map { DisplayItem.fromPlaylist(parsePlaylistGw(it)) }
    }

    suspend fun getUserWritablePlaylists(): List<PlaylistData> = withContext(Dispatchers.IO) {
        val ownerId = requireSession().userId.toString()
        fetchProfilePlaylistsRaw().mapNotNull { v ->
            val parentId = parseJsonIdString(v.opt("PARENT_USER_ID"))
            val status = parseJsonLong(v.opt("STATUS"))
            val ptype = v.optString("TYPE", "")
            val isOwner = parentId == ownerId
            val isCollab = status == 2L
            if (ptype.equals("loved", ignoreCase = true)) return@mapNotNull null
            if (!isOwner && !isCollab) return@mapNotNull null
            parsePlaylistGw(v).copy(collaborative = isCollab)
        }
    }

    suspend fun getFollowing(): List<DisplayItem> = withContext(Dispatchers.IO) {
        val session = requireSession()
        val resp = getJson("https://api.deezer.com/user/${session.userId}/followings?limit=2000")
        val data = resp.optJSONArray("data") ?: return@withContext emptyList()
        (0 until data.length()).mapNotNull { i ->
            val e = data.optJSONObject(i) ?: return@mapNotNull null
            DisplayItem.fromProfile(
                ProfileData(
                    userId = e.optLong("id", 0L),
                    name = e.optString("name", ""),
                    pictureUrl = e.optString("picture_medium", ""),
                )
            )
        }
    }

    // ── Write Actions ────────────────────────────────────────────────────────

    suspend fun addFavorite(songId: String) = withContext(Dispatchers.IO) {
        gwCallVoid("favorite_song.add", JSONObject().put("SNG_ID", songId))
    }

    suspend fun removeFavorite(songId: String) = withContext(Dispatchers.IO) {
        gwCallVoid("favorite_song.remove", JSONObject().put("SNG_ID", songId))
    }

    suspend fun addFavoriteArtist(artistId: String) = withContext(Dispatchers.IO) {
        gwCallVoid("artist.addFavorite", JSONObject().put("ART_ID", parseIdValue(artistId)))
    }

    suspend fun removeFavoriteArtist(artistId: String) = withContext(Dispatchers.IO) {
        gwCallVoid("artist.deleteFavorite", JSONObject().put("ART_ID", parseIdValue(artistId)))
    }

    suspend fun addFavoriteAlbum(albumId: String) = withContext(Dispatchers.IO) {
        gwCallVoid("album.addFavorite", JSONObject().put("ALB_ID", parseIdValue(albumId)))
    }

    suspend fun removeFavoriteAlbum(albumId: String) = withContext(Dispatchers.IO) {
        gwCallVoid("album.deleteFavorite", JSONObject().put("ALB_ID", parseIdValue(albumId)))
    }

    suspend fun dislikeTrack(songId: String) = withContext(Dispatchers.IO) {
        gwCallVoid("song.dislike", JSONObject().put("SNG_ID", songId))
    }

    suspend fun addToPlaylist(playlistId: String, songIds: List<String>) =
        withContext(Dispatchers.IO) {
            val songs = JSONArray()
            songIds.forEach { id -> songs.put(JSONArray().put(id).put(0)) }
            try {
                gwCallVoid(
                    "playlist.addSongs",
                    JSONObject().apply {
                        put("playlist_id", playlistId)
                        put("songs", songs)
                    }
                )
            } catch (e: DeezerException.Api) {
                val lower = e.message?.lowercase().orEmpty()
                if (lower.contains("already") || lower.contains("duplicate")) {
                    throw DeezerException.TrackAlreadyInPlaylist()
                }
                throw e
            }
        }

    suspend fun removeFromPlaylist(playlistId: String, songIds: List<String>) =
        withContext(Dispatchers.IO) {
            val songs = JSONArray()
            songIds.forEach { id -> songs.put(JSONArray().put(id).put(0)) }
            gwCallVoid(
                "playlist.deleteSongs",
                JSONObject().apply {
                    put("playlist_id", playlistId)
                    put("songs", songs)
                }
            )
        }

    suspend fun createPlaylist(title: String): String = withContext(Dispatchers.IO) {
        val res = gwCallAny(
            "playlist.create",
            JSONObject().apply {
                put("title", title)
                put("status", 0)
                put("description", "")
                put("songs", JSONArray())
            }
        )
        when (res) {
            is String -> res
            is Number -> res.toLong().toString()
            is JSONObject -> parseJsonIdString(res.opt("PLAYLIST_ID") ?: res.opt("playlist_id"))
            else -> ""
        }.takeIf { it.isNotEmpty() }
            ?: throw DeezerException.Api("Missing playlist_id in create response")
    }

    suspend fun renamePlaylist(playlistId: String, newTitle: String) = withContext(Dispatchers.IO) {
        gwCallVoid(
            "playlist.update",
            JSONObject().apply {
                put("playlist_id", playlistId)
                put("title", newTitle)
            }
        )
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        gwCallVoid("playlist.delete", JSONObject().put("playlist_id", playlistId))
    }

    // ── Detail Views ─────────────────────────────────────────────────────────

    suspend fun getAlbumDetail(albumId: String): AlbumDetail = withContext(Dispatchers.IO) {
        val resp = getJson("https://api.deezer.com/album/$albumId")
        resp.optJSONObject("error")?.let { err ->
            throw DeezerException.Api(err.optString("message", "Unknown album error"))
        }

        val title = resp.optString("title", "")
        val artistObj = resp.optJSONObject("artist")
        val artist = artistObj?.optString("name", "") ?: ""
        val artistId = artistObj?.optLong("id", 0L)?.takeIf { it > 0 }?.toString()
        val nbTracks = resp.optLong("nb_tracks", 0L)
        val releaseDate = resp.optString("release_date", "")
        val coverUrl = resp.optString("cover_xl")
            .ifEmpty { resp.optString("cover_big") }
            .ifEmpty { resp.optString("cover_medium") }
        val label = resp.optString("label", "")

        val trackIds = mutableListOf<String>()
        var nextUrl: String? = "https://api.deezer.com/album/$albumId/tracks?limit=1000"
        while (nextUrl != null) {
            val page = getJson(nextUrl)
            val arr = page.optJSONArray("data")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optLong("id", 0L) ?: 0L
                    if (id > 0L) trackIds.add(id.toString())
                }
            }
            nextUrl = page.optString("next", "").takeIf { it.isNotEmpty() }
        }

        val tracks = if (trackIds.isNotEmpty()) getTracks(trackIds) else emptyList()
        AlbumDetail(
            albumId = albumId,
            title = title,
            artist = artist,
            artistId = artistId,
            nbTracks = nbTracks,
            releaseDate = releaseDate,
            coverUrl = coverUrl,
            label = label,
            tracks = tracks,
        )
    }

    suspend fun getArtistDetail(artistId: String): ArtistDetail = withContext(Dispatchers.IO) {
        val resp = getJson("https://api.deezer.com/artist/$artistId")
        resp.optJSONObject("error")?.let { err ->
            throw DeezerException.Api(err.optString("message", "Unknown artist error"))
        }

        val name = resp.optString("name", "")
        val nbFan = resp.optLong("nb_fan", 0L)
        val pictureUrl = resp.optString("picture_xl")
            .ifEmpty { resp.optString("picture_big") }
            .ifEmpty { resp.optString("picture_medium") }

        val topResp = getJson("https://api.deezer.com/artist/$artistId/top?limit=50")
        val topIds = mutableListOf<String>()
        topResp.optJSONArray("data")?.let { arr ->
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optLong("id", 0L) ?: 0L
                if (id > 0L) topIds.add(id.toString())
            }
        }
        val topTracks = if (topIds.isNotEmpty()) getTracks(topIds) else emptyList()

        val albumsResp = getJson("https://api.deezer.com/artist/$artistId/albums?limit=500")
        val albums = mutableListOf<ArtistAlbumEntry>()
        albumsResp.optJSONArray("data")?.let { arr ->
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                albums.add(
                    ArtistAlbumEntry(
                        albumId = e.optLong("id", 0L).toString(),
                        title = e.optString("title", ""),
                        releaseDate = e.optString("release_date", ""),
                        fans = e.optLong("fans", 0L),
                        recordType = e.optString("record_type", "album"),
                        coverUrl = e.optString("cover_big")
                            .ifEmpty { e.optString("cover_medium") },
                    )
                )
            }
        }
        albums.sortByDescending { it.releaseDate }

        val relatedResp = getJson("https://api.deezer.com/artist/$artistId/related?limit=50")
        val similar = mutableListOf<SimilarArtistEntry>()
        relatedResp.optJSONArray("data")?.let { arr ->
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                similar.add(
                    SimilarArtistEntry(
                        artistId = e.optLong("id", 0L).toString(),
                        name = e.optString("name", ""),
                        nbFan = e.optLong("nb_fan", 0L),
                        pictureUrl = e.optString("picture_big")
                            .ifEmpty { e.optString("picture_medium") },
                    )
                )
            }
        }

        ArtistDetail(
            artistId = artistId,
            name = name,
            nbFan = nbFan,
            pictureUrl = pictureUrl,
            topTracks = topTracks,
            albums = albums,
            similarArtists = similar,
        )
    }

    suspend fun getPlaylistDetail(playlistId: String): PlaylistDetail = withContext(Dispatchers.IO) {
        val res = gwCall(
            "deezer.pagePlaylist",
            JSONObject().apply {
                put("playlist_id", playlistId)
                put("start", 0)
                put("nb", 2000)
                put("lang", "en")
                put("tab", 0)
                put("tags", true)
                put("header", true)
            }
        )
        val data = res.optJSONObject("DATA")
        val title = data?.optString("TITLE", "") ?: ""
        val creator = data?.optString("PARENT_USERNAME", "") ?: ""
        val picHash = data?.optString("PLAYLIST_PICTURE", "") ?: ""
        val picType = data?.optString("PICTURE_TYPE", "playlist")?.ifEmpty { "playlist" } ?: "playlist"
        val coverUrl = if (picHash.isNotEmpty()) {
            "https://e-cdns-images.dzcdn.net/images/$picType/$picHash/500x500-000000-80-0-0.jpg"
        } else {
            ""
        }
        val songs = res.optJSONObject("SONGS")?.optJSONArray("data")
        val tracks = if (songs != null) parseTrackArray(songs) else emptyList()
        val nbTracks = data?.let { parseJsonLong(it.opt("NB_SONG")) }?.takeIf { it > 0 }
            ?: tracks.size.toLong()
        val ownerId = currentSession?.userId?.toString()
        val parentId = data?.let { parseJsonIdString(it.opt("PARENT_USER_ID")) }.orEmpty()
        val status = data?.let { parseJsonLong(it.opt("STATUS")) } ?: 0L
        val ptype = data?.optString("TYPE", "").orEmpty()
        val isOwner = !ownerId.isNullOrEmpty() && parentId == ownerId
        val isCollab = status == 2L
        val canEdit = !ptype.equals("loved", ignoreCase = true) && (isOwner || isCollab)

        PlaylistDetail(
            playlistId = playlistId,
            title = title,
            creator = creator,
            nbTracks = nbTracks,
            coverUrl = coverUrl,
            tracks = tracks,
            canEdit = canEdit,
        )
    }

    suspend fun getShowEpisodes(showId: String): Pair<String, List<EpisodeData>> =
        withContext(Dispatchers.IO) {
            val res = gwCall(
                "deezer.pageShow",
                JSONObject().apply {
                    put("show_id", showId)
                    put("start", 0)
                    put("nb", 200)
                    put("user_id", JSONObject.NULL)
                }
            )
            val name = res.optJSONObject("DATA")?.optString("SHOW_NAME", "") ?: ""
            val arr = res.optJSONObject("EPISODES")?.optJSONArray("data")
            val episodes = if (arr != null) {
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { parseEpisodeGw(it) }
                }
            } else {
                emptyList()
            }
            name to episodes
        }

    // ── Explore, Flow, Moods, Genres, Radios, Discovery ──────────────────────

    suspend fun getFlow(): List<TrackData> = withContext(Dispatchers.IO) {
        val session = requireSession()
        val res = gwCall("radio.getUserRadio", JSONObject().put("user_id", session.userId))
        val data = res.optJSONArray("data") ?: return@withContext emptyList()
        parseTrackArray(data)
    }

    suspend fun getSmartRadio(songId: String): List<TrackData> = withContext(Dispatchers.IO) {
        val res = gwCall("song.getSearchTrackMix", JSONObject().put("SNG_ID", songId))
        val data = res.optJSONArray("data") ?: return@withContext emptyList()
        parseTrackArray(data)
    }

    suspend fun getGenres(): List<GenreData> = withContext(Dispatchers.IO) {
        val resp = getJson("https://api.deezer.com/genre")
        val data = resp.optJSONArray("data") ?: return@withContext emptyList()
        (0 until data.length()).mapNotNull { i ->
            val e = data.optJSONObject(i) ?: return@mapNotNull null
            val id = e.optLong("id", 0L)
            if (id == 0L) return@mapNotNull null
            GenreData(
                id = id,
                name = e.optString("name", ""),
                picture = e.optString("picture_medium", ""),
            )
        }
    }

    suspend fun getGenreDetail(genreId: Long, name: String): GenreDetail =
        withContext(Dispatchers.IO) {
            val chart = getJson("https://api.deezer.com/chart/$genreId")

            val trackIds = mutableListOf<String>()
            chart.optJSONObject("tracks")?.optJSONArray("data")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optLong("id", 0L) ?: 0L
                    if (id > 0L) trackIds.add(id.toString())
                }
            }
            val tracks = if (trackIds.isNotEmpty()) getTracks(trackIds) else emptyList()

            val albumArr = chart.optJSONObject("albums")?.optJSONArray("data")
            val albums = mutableListOf<AlbumData>()
            val artists = mutableListOf<ArtistData>()
            val seenArtists = HashSet<Long>()
            if (albumArr != null) {
                for (i in 0 until albumArr.length()) {
                    val e = albumArr.optJSONObject(i) ?: continue
                    val id = e.optLong("id", 0L)
                    if (id > 0L) {
                        val art = e.optJSONObject("artist")
                        albums.add(
                            AlbumData(
                                albumId = id.toString(),
                                title = e.optString("title", ""),
                                artist = art?.optString("name", "") ?: "",
                                nbTracks = e.optLong("nb_tracks", 0L),
                                coverUrl = e.optString("cover_big")
                                    .ifEmpty { e.optString("cover_medium") },
                            )
                        )
                        val artId = art?.optLong("id", 0L) ?: 0L
                        if (artId > 0L && seenArtists.add(artId)) {
                            artists.add(
                                ArtistData(
                                    artistId = artId.toString(),
                                    name = art?.optString("name", "") ?: "",
                                    pictureUrl = art?.optString("picture_medium", "") ?: "",
                                )
                            )
                        }
                    }
                }
            }

            val playlists = mutableListOf<PlaylistData>()
            chart.optJSONObject("playlists")?.optJSONArray("data")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    val id = e.optLong("id", 0L)
                    if (id > 0L) {
                        playlists.add(
                            PlaylistData(
                                playlistId = id.toString(),
                                title = e.optString("title", ""),
                                nbSongs = e.optLong("nb_tracks", 0L),
                                author = e.optJSONObject("user")?.optString("name", "") ?: "",
                                pictureUrl = e.optString("picture_big")
                                    .ifEmpty { e.optString("picture_medium") },
                            )
                        )
                    }
                }
            }

            val radios = mutableListOf<RadioData>()
            runCatching {
                val rResp = getJson("https://api.deezer.com/genre/$genreId/radios")
                rResp.optJSONArray("data")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val e = arr.optJSONObject(i) ?: continue
                        val id = e.optLong("id", 0L)
                        if (id > 0L) {
                            radios.add(
                                RadioData(
                                    id = id,
                                    title = e.optString("title", ""),
                                    description = e.optString("description", ""),
                                    pictureUrl = e.optString("picture_big")
                                        .ifEmpty { e.optString("picture_medium") },
                                )
                            )
                        }
                    }
                }
            }

            val newReleases = runCatching { getGenreReleases(genreId) }.getOrDefault(emptyList())

            GenreDetail(
                genreId = genreId,
                name = name,
                tracks = tracks,
                newReleases = newReleases,
                albums = albums,
                artists = artists,
                playlists = playlists,
                radios = radios,
            )
        }

    suspend fun getRadios(): List<RadioData> = withContext(Dispatchers.IO) {
        val resp = getJson("https://api.deezer.com/radio")
        val data = resp.optJSONArray("data") ?: return@withContext emptyList()
        (0 until data.length()).mapNotNull { i ->
            val e = data.optJSONObject(i) ?: return@mapNotNull null
            val id = e.optLong("id", 0L)
            if (id <= 0L) return@mapNotNull null
            RadioData(
                id = id,
                title = e.optString("title", ""),
                description = e.optString("description", ""),
                pictureUrl = e.optString("picture_big")
                    .ifEmpty { e.optString("picture_medium") },
            )
        }
    }

    suspend fun getRadioTracks(radioId: Long): List<TrackData> = withContext(Dispatchers.IO) {
        val resp = getJson("https://api.deezer.com/radio/$radioId/tracks")
        val data = resp.optJSONArray("data") ?: return@withContext emptyList()
        val ids = mutableListOf<String>()
        for (i in 0 until data.length()) {
            val id = data.optJSONObject(i)?.optLong("id", 0L) ?: 0L
            if (id > 0L) ids.add(id.toString())
        }
        if (ids.isEmpty()) emptyList() else getTracks(ids)
    }

    suspend fun getMoods(): List<MoodItem> = withContext(Dispatchers.IO) {
        try {
            val query = "{ me { flowConfigs { moods { edges { node { id title } } } } } }"
            val data = graphqlCall(query)
            val edges = data.optJSONObject("me")
                ?.optJSONObject("flowConfigs")
                ?.optJSONObject("moods")
                ?.optJSONArray("edges")
            val moods = mutableListOf<MoodItem>()
            if (edges != null) {
                for (i in 0 until edges.length()) {
                    val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                    val id = node.optString("id", "")
                    val title = node.optString("title", "")
                    if (id.isNotEmpty() && title.isNotEmpty()) {
                        moods.add(MoodItem(id = id, title = title))
                    }
                }
            }
            if (moods.isNotEmpty()) return@withContext moods
        } catch (_: Exception) {
            // Fall through to hardcoded moods
        }
        hardcodedMoods()
    }

    suspend fun getMoodTracks(mood: MoodItem): List<TrackData> = withContext(Dispatchers.IO) {
        mood.radioId?.let { return@withContext getRadioTracks(it) }
        val escapedId = mood.id.replace("\\", "\\\\").replace("\"", "\\\"")
        val query = """{ flowConfig(flowConfigId: "$escapedId") { tracks { track { id } } } }"""
        val data = graphqlCall(query)
        val arr = data.optJSONObject("flowConfig")?.optJSONArray("tracks")
        val ids = mutableListOf<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optJSONObject("track")?.optString("id", "")
                if (!id.isNullOrEmpty()) ids.add(id)
            }
        }
        if (ids.isEmpty()) throw DeezerException.Api("No tracks in mood Flow config")
        getTracks(ids)
    }

    suspend fun getNewReleases(): List<AlbumData> = withContext(Dispatchers.IO) {
        val page = getText(NEW_RELEASES_URL)
        parseAlbumsFromChannelPage(page) { section ->
            section.optString("section_id", "").split(",").any {
                it == "content_source=album_content-source_unmissables-new-releases"
            }
        }
    }

    private fun getGenreReleases(genreId: Long): List<AlbumData> {
        val slug = GENRE_CHANNELS[genreId] ?: return emptyList()
        val page = getText("https://www.deezer.com/en/channels/$slug")
        return parseAlbumsFromChannelPage(page) { section ->
            val title = section.optString("title", "").lowercase()
            title.endsWith(" releases") && title.split(" ").any { it == "new" }
        }
    }

    // ── GraphQL & JWT ────────────────────────────────────────────────────────

    private fun ensureJwt(force: Boolean): String {
        if (force) {
            jwtCache = null
        } else {
            jwtCache?.let { return it }
        }

        val pAuth = profileAuth
        val resp = if (pAuth != null) {
            postJson(
                urlStr = AUTH_PROFILE_JWT_URL,
                payload = JSONObject().apply {
                    put("arl", pAuth.second)
                    put("account_id", pAuth.first.toString())
                },
                includeCookies = true,
            )
        } else {
            postEmpty(AUTH_JWT_URL, includeCookies = true)
        }

        val jwt = resp.optString("jwt", "").takeIf { it.isNotEmpty() }
            ?: throw DeezerException.Auth("Missing 'jwt' in auth response")

        if (pAuth != null) {
            verifyProfileJwt(jwt, pAuth.first)
        }
        jwtCache = jwt
        return jwt
    }

    private fun verifyProfileJwt(jwt: String, expectedUserId: Long) {
        val parts = jwt.split(".")
        if (parts.size < 2) {
            throw DeezerException.Auth("Malformed profile JWT")
        }
        val decoded = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val payload = JSONObject(String(decoded, Charsets.UTF_8))
        val uid = parseJsonLong(payload.opt("userId"))
        if (uid != expectedUserId) {
            throw DeezerException.Auth("Deezer did not issue a JWT for the requested Family profile")
        }
    }

    private fun graphqlCall(query: String): JSONObject {
        return try {
            graphqlAttempt(query, forceNewJwt = false)
        } catch (e: DeezerException) {
            if (isStaleJwt(e)) {
                graphqlAttempt(query, forceNewJwt = true)
            } else {
                throw e
            }
        }
    }

    private fun graphqlAttempt(query: String, forceNewJwt: Boolean): JSONObject {
        val jwt = ensureJwt(forceNewJwt)
        val includeCookies = profileAuth == null
        val conn = openConnection(PIPE_GRAPHQL_URL, "POST", includeCookies).apply {
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $jwt")
            if (!includeCookies) {
                setRequestProperty("Cookie", "")
            }
            doOutput = true
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                it.write(JSONObject().put("query", query).toString())
            }
            val code = conn.responseCode
            val raw = readBody(conn)
            if (code == 401 || code == 403) {
                throw DeezerException.Auth("GraphQL rejected the JWT (status=$code)")
            }
            val body = JSONObject(raw)
            val errors = body.optJSONArray("errors")
            if (errors != null && errors.length() > 0) {
                val msgs = (0 until errors.length()).mapNotNull {
                    errors.optJSONObject(it)?.optString("message")
                }.joinToString("; ")
                throw DeezerException.Api("GraphQL error: $msgs")
            }
            return body.optJSONObject("data")
                ?: throw DeezerException.Api("Missing 'data' in GraphQL response")
        } catch (e: DeezerException) {
            throw e
        } catch (e: Exception) {
            throw DeezerException.Http("GraphQL request failed: ${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun isStaleJwt(e: DeezerException): Boolean = when (e) {
        is DeezerException.Auth -> e.message?.lowercase()?.contains("jwt") == true
        is DeezerException.Api -> {
            val m = e.message?.lowercase().orEmpty()
            m.contains("jwt") && (m.contains("expired") || m.contains("reauthenticate") || m.contains("invalid"))
        }
        else -> false
    }

    // ── HTTP Plumbing ────────────────────────────────────────────────────────

    private fun openConnection(
        urlStr: String,
        method: String,
        includeCookies: Boolean,
    ): HttpURLConnection {
        val url = URL(urlStr)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", USER_AGENT)
            // Do not auto-follow redirects when carrying authenticated session cookies
            instanceFollowRedirects = !includeCookies
        }
        if (includeCookies) {
            val cookieHeader = buildCookieHeader(url.toURI())
            if (cookieHeader.isNotEmpty()) {
                conn.setRequestProperty("Cookie", cookieHeader)
            }
        }
        return conn
    }

    private fun buildCookieHeader(uri: URI): String {
        val cookies = cookieManager.cookieStore.get(uri)
        if (cookies.isEmpty()) return ""
        return cookies.joinToString("; ") { "${it.name}=${it.value}" }
    }

    private fun saveResponseCookies(uri: URI, conn: HttpURLConnection) {
        val headerFields = conn.headerFields ?: return
        cookieManager.put(uri, headerFields)
    }

    private fun sanitizeUrlForError(urlStr: String): String = urlStr.substringBefore('?')

    private fun postJson(urlStr: String, payload: JSONObject, includeCookies: Boolean): JSONObject {
        val conn = openConnection(urlStr, "POST", includeCookies).apply {
            setRequestProperty("Content-Type", "application/json")
            doOutput = true
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                it.write(payload.toString())
            }
            saveResponseCookies(URL(urlStr).toURI(), conn)
            val raw = readBody(conn)
            return JSONObject(raw)
        } catch (e: DeezerException) {
            throw e
        } catch (e: Exception) {
            throw DeezerException.Http("POST ${sanitizeUrlForError(urlStr)} failed: ${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun postEmpty(urlStr: String, includeCookies: Boolean): JSONObject {
        val conn = openConnection(urlStr, "POST", includeCookies).apply {
            setRequestProperty("Content-Length", "0")
            doOutput = true
        }
        try {
            conn.outputStream.close()
            saveResponseCookies(URL(urlStr).toURI(), conn)
            val raw = readBody(conn)
            return JSONObject(raw)
        } catch (e: Exception) {
            throw DeezerException.Http("POST ${sanitizeUrlForError(urlStr)} failed: ${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun getJson(urlStr: String): JSONObject {
        val raw = getText(urlStr)
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw DeezerException.Http("Invalid JSON from ${sanitizeUrlForError(urlStr)}: ${e.message}", e)
        }
    }

    private fun getText(urlStr: String): String {
        val conn = openConnection(urlStr, "GET", includeCookies = false)
        try {
            val code = conn.responseCode
            val raw = readBody(conn)
            if (code !in 200..299) {
                throw DeezerException.Http("HTTP $code from ${sanitizeUrlForError(urlStr)}")
            }
            return raw
        } catch (e: DeezerException) {
            throw e
        } catch (e: Exception) {
            throw DeezerException.Http("GET ${sanitizeUrlForError(urlStr)} failed: ${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..399) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
    }

    // ── Parsing Helpers ──────────────────────────────────────────────────────

    private fun parseTrackArray(arr: JSONArray): List<TrackData> =
        (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { runCatching { parseTrack(it) }.getOrNull() }
        }

    private fun parseTrack(obj: JSONObject): TrackData {
        val fallbackObj = obj.optJSONObject("FALLBACK")
        return TrackData(
            trackId = parseJsonIdString(obj.opt("SNG_ID")),
            title = obj.optString("SNG_TITLE", ""),
            artist = obj.optString("ART_NAME", ""),
            artistId = parseJsonIdString(obj.opt("ART_ID")).takeIf { it.isNotEmpty() },
            album = obj.optString("ALB_TITLE", ""),
            duration = parseJsonIdString(obj.opt("DURATION")).ifEmpty { "0" },
            albumPicture = obj.optString("ALB_PICTURE", ""),
            albumId = parseJsonIdString(obj.opt("ALB_ID")).takeIf { it.isNotEmpty() },
            trackToken = obj.optString("TRACK_TOKEN", "").takeIf { it.isNotEmpty() },
            md5Origin = obj.optString("MD5_ORIGIN", ""),
            fallbackId = fallbackObj?.let { parseJsonIdString(it.opt("SNG_ID")) }
                ?.takeIf { it.isNotEmpty() },
            directStreamUrl = obj.optString("EPISODE_DIRECT_STREAM_URL", "")
                .takeIf { it.isNotEmpty() },
            dateAdd = parseJsonLong(obj.opt("DATE_ADD")),
        )
    }

    private fun parseArtistGw(obj: JSONObject): ArtistData {
        val pic = obj.optString("ART_PICTURE", "")
        return ArtistData(
            artistId = parseJsonIdString(obj.opt("ART_ID")),
            name = obj.optString("ART_NAME", ""),
            nbFan = parseJsonLong(obj.opt("NB_FAN")),
            pictureUrl = if (pic.isNotEmpty()) {
                "https://e-cdns-images.dzcdn.net/images/artist/$pic/264x264-000000-80-0-0.jpg"
            } else {
                ""
            },
        )
    }

    private fun parseAlbumGw(obj: JSONObject): AlbumData {
        val pic = obj.optString("ALB_PICTURE", "")
        return AlbumData(
            albumId = parseJsonIdString(obj.opt("ALB_ID")),
            title = obj.optString("ALB_TITLE", ""),
            artist = obj.optString("ART_NAME", ""),
            nbTracks = parseJsonLong(obj.opt("NUMBER_TRACK") ?: obj.opt("NB_SONG")),
            releaseDate = obj.optString("PHYSICAL_RELEASE_DATE")
                .ifEmpty { obj.optString("DIGITAL_RELEASE_DATE") },
            nbFan = parseJsonLong(obj.opt("NB_FAN")),
            coverUrl = if (pic.isNotEmpty()) {
                "https://e-cdns-images.dzcdn.net/images/cover/$pic/264x264-000000-80-0-0.jpg"
            } else {
                ""
            },
        )
    }

    private fun parsePlaylistGw(obj: JSONObject): PlaylistData {
        val pic = obj.optString("PLAYLIST_PICTURE", "")
        val picType = obj.optString("PICTURE_TYPE", "playlist").ifEmpty { "playlist" }
        return PlaylistData(
            playlistId = parseJsonIdString(obj.opt("PLAYLIST_ID")),
            title = obj.optString("TITLE", ""),
            nbSongs = parseJsonLong(obj.opt("NB_SONG")),
            author = obj.optString("PARENT_USERNAME", ""),
            pictureUrl = if (pic.isNotEmpty()) {
                "https://e-cdns-images.dzcdn.net/images/$picType/$pic/264x264-000000-80-0-0.jpg"
            } else {
                ""
            },
        )
    }

    private fun parsePodcastGw(obj: JSONObject): PodcastData {
        val pic = obj.optString("SHOW_ART_MD5", "")
        return PodcastData(
            showId = parseJsonIdString(obj.opt("SHOW_ID")),
            name = obj.optString("SHOW_NAME", ""),
            description = obj.optString("SHOW_DESCRIPTION", ""),
            pictureUrl = if (pic.isNotEmpty()) {
                "https://e-cdns-images.dzcdn.net/images/talk/$pic/264x264-000000-80-0-0.jpg"
            } else {
                ""
            },
        )
    }

    private fun parseEpisodeGw(obj: JSONObject): EpisodeData {
        val pic = obj.optString("SHOW_ART_MD5", "")
        return EpisodeData(
            episodeId = parseJsonIdString(obj.opt("EPISODE_ID")),
            title = obj.optString("EPISODE_TITLE", ""),
            showId = parseJsonIdString(obj.opt("SHOW_ID")).takeIf { it.isNotEmpty() },
            showName = obj.optString("SHOW_NAME", ""),
            duration = parseJsonIdString(obj.opt("DURATION")).ifEmpty { "0" },
            directStreamUrl = obj.optString("EPISODE_DIRECT_STREAM_URL", "")
                .takeIf { it.isNotEmpty() },
            trackToken = obj.optString("TRACK_TOKEN", "").takeIf { it.isNotEmpty() },
            md5Origin = obj.optString("MD5_ORIGIN", ""),
            pictureUrl = if (pic.isNotEmpty()) {
                "https://e-cdns-images.dzcdn.net/images/talk/$pic/264x264-000000-80-0-0.jpg"
            } else {
                ""
            },
        )
    }

    private fun parseProfileGw(obj: JSONObject): ProfileData {
        val pic = obj.optString("USER_PICTURE", "")
        return ProfileData(
            userId = parseJsonLong(obj.opt("USER_ID")),
            name = obj.optString("BLOG_NAME", ""),
            pictureUrl = if (pic.isNotEmpty()) {
                "https://e-cdns-images.dzcdn.net/images/user/$pic/264x264-000000-80-0-0.jpg"
            } else {
                ""
            },
        )
    }

    private fun buildAllResults(
        results: JSONObject,
        albums: List<DisplayItem>,
    ): List<DisplayItem> {
        val items = mutableListOf<DisplayItem>()
        val seenKeys = HashSet<String>()

        fun itemKey(item: DisplayItem): String? {
            val id = item.track?.trackId
                ?: item.artistId
                ?: item.albumId
                ?: item.playlistId
                ?: item.showId
                ?: return null
            return "${item.kind.name}:$id"
        }

        fun pushUnique(item: DisplayItem) {
            val key = itemKey(item)
            if (key == null || seenKeys.add(key)) {
                items.add(item)
            }
        }

        results.optJSONArray("TOP_RESULT")?.let { top ->
            for (i in 0 until top.length()) {
                val entry = top.optJSONObject(i) ?: continue
                val type = entry.optString("__TYPE__", "").uppercase()
                parseSearchEntry(type, entry)?.let { pushUnique(it) }
            }
        }

        val sections = listOf(
            "TRACK" to 10,
            "ARTIST" to 5,
            "ALBUM" to 5,
            "PLAYLIST" to 5,
            "SHOW" to 3,
            "EPISODE" to 3,
            "USER" to 3,
        )
        for ((sec, limit) in sections) {
            if (sec == "ALBUM") {
                albums.take(limit).forEach { pushUnique(it) }
                continue
            }
            val arr = results.optJSONObject(sec)?.optJSONArray("data") ?: continue
            val count = minOf(arr.length(), limit)
            for (i in 0 until count) {
                val entry = arr.optJSONObject(i) ?: continue
                parseSearchEntry(sec, entry)?.let { pushUnique(it) }
            }
        }
        return items
    }

    private fun parseSearchEntry(type: String, entry: JSONObject): DisplayItem? = when (type) {
        "TRACK" -> DisplayItem.fromTrack(parseTrack(entry))
        "ARTIST" -> DisplayItem.fromArtist(parseArtistGw(entry))
        "ALBUM" -> DisplayItem.fromAlbum(parseAlbumGw(entry))
        "PLAYLIST" -> DisplayItem.fromPlaylist(parsePlaylistGw(entry))
        "SHOW" -> DisplayItem.fromPodcast(parsePodcastGw(entry))
        "EPISODE" -> DisplayItem.fromEpisode(parseEpisodeGw(entry))
        "USER" -> DisplayItem.fromProfile(parseProfileGw(entry))
        else -> null
    }

    private fun extractHistoryTracks(node: JSONObject): List<TrackData> {
        val array = node.optJSONArray("data") ?: return emptyList()
        var isDayGrouped = false
        for (i in 0 until array.length()) {
            if (array.optJSONObject(i)?.optJSONArray("data") != null) {
                isDayGrouped = true
                break
            }
        }
        val pairs = mutableListOf<Pair<Long, TrackData>>()
        if (isDayGrouped) {
            for (i in 0 until array.length()) {
                val group = array.optJSONObject(i) ?: continue
                val groupTs = extractTs(group)
                val inner = group.optJSONArray("data") ?: continue
                for (j in 0 until inner.length()) {
                    val item = inner.optJSONObject(j) ?: continue
                    val ts = extractTs(item).takeIf { it > 0 } ?: groupTs
                    runCatching { parseTrack(item) }.getOrNull()?.let { pairs.add(ts to it) }
                }
            }
        } else {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val ts = extractTs(item)
                runCatching { parseTrack(item) }.getOrNull()?.let { pairs.add(ts to it) }
            }
        }
        if (pairs.any { it.first > 0 }) {
            pairs.sortByDescending { it.first }
        }
        return pairs.map { it.second }
    }

    private fun extractTs(obj: JSONObject): Long {
        for (key in listOf("TS", "DATE", "DATE_ADD", "TIMESTAMP")) {
            val v = parseJsonLong(obj.opt(key))
            if (v > 0L) return v
        }
        return 0L
    }

    private fun parseAlbumsFromChannelPage(
        page: String,
        wanted: (JSONObject) -> Boolean,
    ): List<AlbumData> {
        val marker = "window.__DZR_APP_STATE__ ="
        val idx = page.indexOf(marker)
        if (idx < 0) return emptyList()
        val after = page.substring(idx + marker.length).trimStart()
        val jsonEnd = extractBalancedJsonObjectEnd(after) ?: return emptyList()
        val state = JSONObject(after.substring(0, jsonEnd))
        val sections = state.optJSONArray("sections") ?: return emptyList()

        val result = mutableListOf<AlbumData>()
        val seen = HashSet<String>()
        for (i in 0 until sections.length()) {
            val section = sections.optJSONObject(i) ?: continue
            if (!wanted(section)) continue
            val items = section.optJSONArray("items") ?: continue
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                if (item.optString("type") != "album") continue
                val data = item.optJSONObject("data") ?: continue
                if (data.has("AVAILABLE") && !data.optBoolean("AVAILABLE", true)) continue
                val idStr = parseJsonIdString(item.opt("id"))
                if (idStr.isEmpty() || !idStr.all { it.isDigit() }) continue
                if (!seen.add(idStr)) continue
                val title = data.optString("ALB_TITLE", "").ifEmpty { continue }
                val artist = data.optString("ART_NAME", "")
                val pic = data.optString("ALB_PICTURE", "")
                val releaseDate = listOf(
                    "ORIGINAL_RELEASE_DATE",
                    "PHYSICAL_RELEASE_DATE",
                    "DIGITAL_RELEASE_DATE",
                ).map { data.optString(it, "") }
                    .firstOrNull { it.isNotEmpty() && it != "0000-00-00" }
                    .orEmpty()
                result.add(
                    AlbumData(
                        albumId = idStr,
                        title = title,
                        artist = artist,
                        releaseDate = releaseDate,
                        coverUrl = if (pic.isNotEmpty()) {
                            "https://e-cdns-images.dzcdn.net/images/cover/$pic/500x500-000000-80-0-0.jpg"
                        } else {
                            ""
                        },
                    )
                )
            }
        }
        result.sortByDescending { it.releaseDate }
        return result
    }

    private fun extractBalancedJsonObjectEnd(s: String): Int? {
        if (!s.startsWith("{")) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in s.indices) {
            val c = s[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i + 1
                    }
                }
            }
        }
        return null
    }

    private fun hardcodedMoods(): List<MoodItem> = listOf(
        "Chill" to 132L,
        "Workout" to 75L,
        "Pop" to 137L,
        "Rock" to 152L,
        "Electro" to 144L,
        "Hip Hop" to 116L,
        "Latin" to 84L,
        "R&B" to 153L,
        "Reggae" to 117L,
        "Indie" to 113L,
    ).map { (title, rid) -> MoodItem(id = rid.toString(), title = title, radioId = rid) }

    private fun parseIdValue(id: String): Any = id.toLongOrNull() ?: id

    private fun parseJsonIdString(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is String -> value
        is Number -> value.toLong().toString()
        else -> value.toString()
    }

    private fun parseJsonLong(value: Any?): Long = when (value) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: 0L
        else -> 0L
    }
}
