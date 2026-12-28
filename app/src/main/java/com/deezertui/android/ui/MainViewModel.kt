package com.deezertui.android.ui

import android.app.Application
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.deezertui.android.DeezerApp
import com.deezertui.android.core.*
import com.deezertui.android.player.PlaybackUiState
import com.deezertui.android.ui.screens.clearWebViewSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MainTab { EXPLORE, SEARCH, FAVORITES, DOWNLOADS }
enum class ExploreCategory { DISCOVERY, MOODS, CATEGORIES, RADIOS }
enum class SearchCategory(val apiKey: String) {
    ALL("ALL"),
    TRACK("TRACK"),
    ARTIST("ARTIST"),
    ALBUM("ALBUM"),
    PLAYLIST("PLAYLIST"),
    SHOW("SHOW"),
    EPISODE("EPISODE"),
    USER("USER"),
}
enum class FavoritesCategory { RECENT, TRACKS, ARTISTS, ALBUMS, PLAYLISTS, FOLLOWING }
enum class DownloadsCategory { TRACKS, ALBUMS, PLAYLISTS }

sealed interface AuthState {
    data object Checking : AuthState
    data class LoggedOut(val error: String? = null, val isLoading: Boolean = false) : AuthState
    data class FamilyPicker(
        val arl: String,
        val profiles: List<FamilyProfile>,
        val previousProfileId: Long? = null,
    ) : AuthState
    data class Authenticated(
        val session: Session,
        val familyProfiles: List<FamilyProfile>,
        val offlineFallback: Boolean = false,
    ) : AuthState
}

sealed interface DetailRoute {
    data class Album(val albumId: String, val detail: AlbumDetail? = null, val loading: Boolean = true, val error: String? = null) : DetailRoute
    data class Artist(val artistId: String, val detail: ArtistDetail? = null, val loading: Boolean = true, val error: String? = null) : DetailRoute
    data class Playlist(val playlistId: String, val detail: PlaylistDetail? = null, val loading: Boolean = true, val error: String? = null) : DetailRoute
    data class Genre(val genreId: Long, val name: String, val detail: GenreDetail? = null, val loading: Boolean = true, val error: String? = null) : DetailRoute
    data class Podcast(val showId: String, val name: String = "", val episodes: List<EpisodeData> = emptyList(), val loading: Boolean = true, val error: String? = null) : DetailRoute
    data object Settings : DetailRoute
}

data class AppUiState(
    val auth: AuthState = AuthState.Checking,
    val themeId: ThemeId = ThemeId.DARK_PURPLE,
    val language: AppLanguage = AppLanguage.ES,
    val layoutMode: LayoutMode = LayoutMode.MODERN,
    val audioQuality: AudioQuality = AudioQuality.MP3_128,
    val eqSettings: EqSettings = EqSettings(),
    val activeTab: MainTab = MainTab.SEARCH,
    val sidebarDrawerOpen: Boolean = false,

    // Explore
    val exploreCategory: ExploreCategory = ExploreCategory.DISCOVERY,
    val discoveryAlbums: List<AlbumData> = emptyList(),
    val moods: List<MoodItem> = emptyList(),
    val genres: List<GenreData> = emptyList(),
    val radios: List<RadioData> = emptyList(),
    val exploreLoading: Boolean = false,

    // Search
    val searchQuery: String = "",
    val searchCategory: SearchCategory = SearchCategory.ALL,
    val searchResults: List<DisplayItem> = emptyList(),
    val searchLoading: Boolean = false,

    // Favorites
    val favoritesCategory: FavoritesCategory = FavoritesCategory.TRACKS,
    val favoriteItems: List<DisplayItem> = emptyList(),
    val favoritesLoading: Boolean = false,
    val favoriteTrackIds: Set<String> = emptySet(),
    val favoriteAlbumIds: Set<String> = emptySet(),
    val favoriteArtistIds: Set<String> = emptySet(),

    // Downloads
    val downloadsCategory: DownloadsCategory = DownloadsCategory.TRACKS,
    val offlineIndex: OfflineIndex = OfflineIndex(),
    val offlineSizeBytes: Long = 0L,
    val downloadingIds: Set<String> = emptySet(),

    // Navigation & Overlays
    val detailStack: List<DetailRoute> = emptyList(),
    val showNowPlaying: Boolean = false,
    val showQueue: Boolean = false,
    val showEqualizer: Boolean = false,
    val showWebLogin: Boolean = false,
    val contextTrack: TrackData? = null,
    val playlistPickerTrack: TrackData? = null,
    val writablePlaylists: List<PlaylistData> = emptyList(),
    val showCreatePlaylistDialog: Boolean = false,
    val statusMessage: String? = null,

    // In-App Updater (GitHub Releases)
    val availableUpdate: AppUpdateInfo? = null,
    val showUpdateDialog: Boolean = false,
    val checkingUpdate: Boolean = false,
    val updateDownloadProgress: Float? = null,
    val downloadedUpdateApkPath: String? = null,
    val updateError: String? = null,
)

@OptIn(UnstableApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DeezerApp
    val tokenStore = app.tokenStore
    val api = app.apiClient
    val offlineRepo = app.offlineRepo
    val coverArtLoader = app.coverArtLoader
    val playerController = app.playerController

    val playbackState: StateFlow<PlaybackUiState> = playerController.state

    private val _ui = MutableStateFlow(
        AppUiState(
            themeId = tokenStore.getTheme(),
            language = tokenStore.getLanguage(),
            layoutMode = tokenStore.getLayoutMode(),
            audioQuality = tokenStore.getQuality(),
            eqSettings = tokenStore.getEqSettings(),
            offlineIndex = offlineRepo.loadIndex(),
            offlineSizeBytes = offlineRepo.totalOfflineSizeBytes(),
        )
    )
    val ui: StateFlow<AppUiState> = _ui.asStateFlow()

    init {
        autoLoginIfSaved()
        viewModelScope.launch {
            AppUpdater.cleanupOldUpdates(app)
            checkForUpdates(manual = false)
        }
    }

    // ── Auth & Token Management (Token stays 100% intact) ────────────────────

    private fun autoLoginIfSaved() {
        val savedArl = tokenStore.getArl()
        if (savedArl == null) {
            _ui.update { it.copy(auth = AuthState.LoggedOut()) }
            return
        }
        val savedProfile = tokenStore.getFamilyProfileId()
        viewModelScope.launch {
            _ui.update { it.copy(auth = AuthState.Checking) }
            try {
                val session = api.loginArlWithProfile(savedArl, savedProfile)
                val profiles = api.familyProfiles()
                if (savedProfile == null && profiles.size >= 2) {
                    _ui.update {
                        it.copy(auth = AuthState.FamilyPicker(arl = savedArl, profiles = profiles))
                    }
                } else {
                    onLoginSuccess(session, profiles)
                }
            } catch (e: Exception) {
                val offline = offlineRepo.loadIndex()
                if (offline.tracks.isNotEmpty() && e is DeezerException.Http) {
                    // Allow offline listening without touching/deleting the saved ARL!
                    _ui.update {
                        it.copy(
                            auth = AuthState.Authenticated(
                                session = Session("", "", 0L, "Offline", "Offline"),
                                familyProfiles = emptyList(),
                                offlineFallback = true,
                            ),
                            activeTab = MainTab.DOWNLOADS,
                            statusMessage = e.message,
                        )
                    }
                } else {
                    // Keep saved ARL intact unless user explicitly logs out or replaces it
                    _ui.update {
                        it.copy(auth = AuthState.LoggedOut(error = e.message ?: "Login error"))
                    }
                }
            }
        }
    }

    fun loginWithRawTokenInput(rawInput: String) {
        val parsed = DeezerCrypto.parseArlInput(rawInput)
        if (parsed == null) {
            _ui.update {
                it.copy(
                    auth = AuthState.LoggedOut(
                        error = if (it.language == AppLanguage.ES) {
                            "Token ARL inválido (mínimo 128 caracteres hexadecimales)."
                        } else {
                            "Invalid ARL token (minimum 128 hex characters)."
                        }
                    )
                )
            }
            return
        }
        loginWithExactArl(parsed)
    }

    fun loginWithExactArl(arl: String, profileId: Long? = null) {
        viewModelScope.launch {
            _ui.update { it.copy(auth = AuthState.LoggedOut(isLoading = true), showWebLogin = false) }
            try {
                val session = api.loginArlWithProfile(arl, profileId)
                // Persist token intact immediately on valid auth
                tokenStore.setArl(arl)
                if (profileId != null) {
                    tokenStore.setFamilyProfileId(profileId)
                }
                val profiles = api.familyProfiles()
                if (profileId == null && profiles.size >= 2) {
                    _ui.update {
                        it.copy(auth = AuthState.FamilyPicker(arl = arl, profiles = profiles))
                    }
                } else {
                    onLoginSuccess(session, profiles)
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(auth = AuthState.LoggedOut(error = e.message ?: "Authentication failed"))
                }
            }
        }
    }

    fun selectFamilyProfile(profile: FamilyProfile) {
        val picker = _ui.value.auth as? AuthState.FamilyPicker ?: return
        loginWithExactArl(picker.arl, profile.userId)
    }

    fun cancelFamilyPicker() {
        val picker = _ui.value.auth as? AuthState.FamilyPicker ?: return
        val prev = picker.previousProfileId
        if (prev != null) {
            loginWithExactArl(picker.arl, prev)
        } else {
            logout()
        }
    }

    fun startSwitchFamilyProfile() {
        val auth = _ui.value.auth as? AuthState.Authenticated ?: return
        val arl = tokenStore.getArl() ?: return
        if (auth.familyProfiles.size < 2) return
        _ui.update {
            it.copy(
                detailStack = emptyList(),
                auth = AuthState.FamilyPicker(
                    arl = arl,
                    profiles = auth.familyProfiles,
                    previousProfileId = auth.session.userId,
                ),
            )
        }
    }

    fun handleDeepLink(uriString: String?) {
        if (uriString.isNullOrBlank()) return
        val arl = DeezerCrypto.parseArlInput(uriString) ?: return
        // Prevent silent session replacement (Login CSRF) when already authenticated
        if (_ui.value.auth is AuthState.Authenticated) {
            showMessage(
                if (_ui.value.language == AppLanguage.ES) {
                    "Cierra sesión o usa Ajustes para cambiar tu token ARL"
                } else {
                    "Log out or use Settings to replace your active ARL token"
                }
            )
            return
        }
        loginWithExactArl(arl)
    }

    fun importDesktopConfig(jsonText: String) {
        try {
            val arl = tokenStore.importDesktopConfigJson(jsonText)
            _ui.update {
                it.copy(
                    themeId = tokenStore.getTheme(),
                    language = tokenStore.getLanguage(),
                    audioQuality = tokenStore.getQuality(),
                )
            }
            if (!arl.isNullOrEmpty()) {
                loginWithExactArl(arl, tokenStore.getFamilyProfileId())
            } else {
                showMessage("config.json importado (sin campo arl)")
            }
        } catch (e: Exception) {
            showMessage("Error importando config.json: ${e.message}")
        }
    }

    fun updateArlInPlace(rawInput: String) {
        val parsed = DeezerCrypto.parseArlInput(rawInput)
        if (parsed == null) {
            showMessage("Formato de token ARL inválido")
            return
        }
        loginWithExactArl(parsed, tokenStore.getFamilyProfileId())
    }

    fun logout() {
        playerController.stop()
        api.logout()
        tokenStore.setArl(null)
        clearWebViewSession()
        _ui.update {
            it.copy(
                auth = AuthState.LoggedOut(),
                detailStack = emptyList(),
                showNowPlaying = false,
                showQueue = false,
                showEqualizer = false,
                favoriteTrackIds = emptySet(),
                favoriteAlbumIds = emptySet(),
                favoriteArtistIds = emptySet(),
            )
        }
    }

    private fun onLoginSuccess(session: Session, profiles: List<FamilyProfile>) {
        _ui.update {
            it.copy(
                auth = AuthState.Authenticated(session, profiles),
                detailStack = emptyList(),
            )
        }
        refreshFavoritesCache()
        loadExploreCategory(_ui.value.exploreCategory)
        loadFavoritesCategory(_ui.value.favoritesCategory)
        refreshOfflineState()
    }

    // ── Tabs & Data Loading ──────────────────────────────────────────────────

    fun selectTab(tab: MainTab) {
        _ui.update { it.copy(activeTab = tab) }
        when (tab) {
            MainTab.EXPLORE -> loadExploreCategory(_ui.value.exploreCategory, force = false)
            MainTab.FAVORITES -> loadFavoritesCategory(_ui.value.favoritesCategory)
            MainTab.DOWNLOADS -> refreshOfflineState()
            MainTab.SEARCH -> Unit
        }
    }

    fun selectExploreCategory(cat: ExploreCategory) {
        _ui.update { it.copy(exploreCategory = cat) }
        loadExploreCategory(cat, force = cat == ExploreCategory.DISCOVERY)
    }

    fun loadExploreCategory(cat: ExploreCategory, force: Boolean = false) {
        val cur = _ui.value
        if (!force) {
            val alreadyLoaded = when (cat) {
                ExploreCategory.DISCOVERY -> cur.discoveryAlbums.isNotEmpty()
                ExploreCategory.MOODS -> cur.moods.isNotEmpty()
                ExploreCategory.CATEGORIES -> cur.genres.isNotEmpty()
                ExploreCategory.RADIOS -> cur.radios.isNotEmpty()
            }
            if (alreadyLoaded) return
        }
        viewModelScope.launch {
            _ui.update { it.copy(exploreLoading = true) }
            try {
                when (cat) {
                    ExploreCategory.DISCOVERY -> {
                        val albums = api.getNewReleases()
                        _ui.update { it.copy(discoveryAlbums = albums, exploreLoading = false) }
                    }
                    ExploreCategory.MOODS -> {
                        val moods = api.getMoods()
                        _ui.update { it.copy(moods = moods, exploreLoading = false) }
                    }
                    ExploreCategory.CATEGORIES -> {
                        val genres = api.getGenres()
                        _ui.update { it.copy(genres = genres, exploreLoading = false) }
                    }
                    ExploreCategory.RADIOS -> {
                        val radios = api.getRadios()
                        _ui.update { it.copy(radios = radios, exploreLoading = false) }
                    }
                }
            } catch (e: Exception) {
                _ui.update { it.copy(exploreLoading = false) }
                showMessage(e.message ?: "Error loading Explore")
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _ui.update { it.copy(searchQuery = query) }
    }

    fun selectSearchCategory(cat: SearchCategory) {
        _ui.update { it.copy(searchCategory = cat) }
        if (_ui.value.searchQuery.isNotBlank()) {
            executeSearch()
        }
    }

    fun executeSearch() {
        val q = _ui.value.searchQuery.trim()
        if (q.isEmpty()) return
        val cat = _ui.value.searchCategory
        viewModelScope.launch {
            _ui.update { it.copy(searchLoading = true) }
            try {
                val items = if (cat == SearchCategory.ALL) {
                    api.searchAll(q)
                } else {
                    api.searchCategory(q, cat.apiKey)
                }
                _ui.update { it.copy(searchResults = items, searchLoading = false) }
            } catch (e: Exception) {
                _ui.update { it.copy(searchLoading = false) }
                showMessage(e.message ?: "Search failed")
            }
        }
    }

    fun selectFavoritesCategory(cat: FavoritesCategory) {
        _ui.update { it.copy(favoritesCategory = cat) }
        loadFavoritesCategory(cat)
    }

    fun loadFavoritesCategory(cat: FavoritesCategory) {
        viewModelScope.launch {
            _ui.update { it.copy(favoritesLoading = true) }
            try {
                val items: List<DisplayItem> = when (cat) {
                    FavoritesCategory.RECENT -> api.getListeningHistory().map { DisplayItem.fromTrack(it) }
                    FavoritesCategory.TRACKS -> {
                        val tracks = api.getFavorites()
                        _ui.update { it.copy(favoriteTrackIds = tracks.map { t -> t.trackId }.toSet()) }
                        tracks.map { DisplayItem.fromTrack(it) }
                    }
                    FavoritesCategory.ARTISTS -> {
                        val list = api.getFavoriteArtists()
                        _ui.update { it.copy(favoriteArtistIds = list.mapNotNull { a -> a.artistId }.toSet()) }
                        list
                    }
                    FavoritesCategory.ALBUMS -> {
                        val list = api.getFavoriteAlbums()
                        _ui.update { it.copy(favoriteAlbumIds = list.mapNotNull { a -> a.albumId }.toSet()) }
                        list
                    }
                    FavoritesCategory.PLAYLISTS -> api.getPlaylists()
                    FavoritesCategory.FOLLOWING -> api.getFollowing()
                }
                _ui.update { it.copy(favoriteItems = items, favoritesLoading = false) }
            } catch (e: Exception) {
                _ui.update { it.copy(favoritesLoading = false) }
                showMessage(e.message ?: "Error loading favorites")
            }
        }
    }

    private fun refreshFavoritesCache() {
        viewModelScope.launch {
            runCatching {
                val tracks = api.getFavorites()
                _ui.update { it.copy(favoriteTrackIds = tracks.map { t -> t.trackId }.toSet()) }
            }
            runCatching {
                val albums = api.getFavoriteAlbums()
                _ui.update { it.copy(favoriteAlbumIds = albums.mapNotNull { a -> a.albumId }.toSet()) }
            }
            runCatching {
                val artists = api.getFavoriteArtists()
                _ui.update { it.copy(favoriteArtistIds = artists.mapNotNull { a -> a.artistId }.toSet()) }
            }
        }
    }

    // ── Flow, Moods, Radios, Track Mix ───────────────────────────────────────

    fun playFlow() {
        viewModelScope.launch {
            showMessage("Iniciando Deezer Flow...")
            try {
                val tracks = api.getFlow()
                if (tracks.isEmpty()) {
                    showMessage("Flow no devolvió canciones")
                } else {
                    playerController.playTracks(tracks, 0, contextType = "flow")
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error iniciando Flow")
            }
        }
    }

    fun playMood(mood: MoodItem) {
        viewModelScope.launch {
            showMessage("Cargando ${mood.title}...")
            try {
                val tracks = api.getMoodTracks(mood)
                if (tracks.isNotEmpty()) {
                    playerController.playTracks(tracks, 0, contextType = "flow")
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error cargando mood")
            }
        }
    }

    fun playRadio(radio: RadioData) {
        viewModelScope.launch {
            showMessage("Cargando radio ${radio.title}...")
            try {
                val tracks = api.getRadioTracks(radio.id)
                if (tracks.isNotEmpty()) {
                    playerController.playTracks(tracks, 0, contextType = "radio", contextId = radio.id.toString())
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error cargando radio")
            }
        }
    }

    fun playTrackMix(track: TrackData) {
        viewModelScope.launch {
            showMessage("Generando mix basado en ${track.title}...")
            try {
                val tracks = api.getSmartRadio(track.trackId)
                if (tracks.isNotEmpty()) {
                    playerController.playTracks(tracks, 0, contextType = "track_mix", contextId = track.trackId)
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error generando mix")
            }
        }
    }

    // ── Detail Navigation ────────────────────────────────────────────────────

    fun openAlbum(albumId: String) {
        val route = DetailRoute.Album(albumId = albumId)
        _ui.update { it.copy(detailStack = it.detailStack + route, showNowPlaying = false) }
        viewModelScope.launch {
            try {
                val offlineAlbum = _ui.value.offlineIndex.albums.firstOrNull { it.albumId == albumId }
                val detail = try {
                    api.getAlbumDetail(albumId)
                } catch (e: Exception) {
                    offlineAlbum ?: throw e
                }
                replaceTopDetail { if (it is DetailRoute.Album && it.albumId == albumId) it.copy(detail = detail, loading = false) else it }
            } catch (e: Exception) {
                replaceTopDetail { if (it is DetailRoute.Album && it.albumId == albumId) it.copy(loading = false, error = e.message) else it }
            }
        }
    }

    fun openArtist(artistId: String) {
        val route = DetailRoute.Artist(artistId = artistId)
        _ui.update { it.copy(detailStack = it.detailStack + route, showNowPlaying = false) }
        viewModelScope.launch {
            try {
                val detail = api.getArtistDetail(artistId)
                replaceTopDetail { if (it is DetailRoute.Artist && it.artistId == artistId) it.copy(detail = detail, loading = false) else it }
            } catch (e: Exception) {
                replaceTopDetail { if (it is DetailRoute.Artist && it.artistId == artistId) it.copy(loading = false, error = e.message) else it }
            }
        }
    }

    fun openPlaylist(playlistId: String) {
        val route = DetailRoute.Playlist(playlistId = playlistId)
        _ui.update { it.copy(detailStack = it.detailStack + route, showNowPlaying = false) }
        viewModelScope.launch {
            try {
                val offlinePl = _ui.value.offlineIndex.playlists.firstOrNull { it.playlistId == playlistId }
                val detail = try {
                    api.getPlaylistDetail(playlistId)
                } catch (e: Exception) {
                    offlinePl ?: throw e
                }
                replaceTopDetail { if (it is DetailRoute.Playlist && it.playlistId == playlistId) it.copy(detail = detail, loading = false) else it }
            } catch (e: Exception) {
                replaceTopDetail { if (it is DetailRoute.Playlist && it.playlistId == playlistId) it.copy(loading = false, error = e.message) else it }
            }
        }
    }

    fun openGenre(genre: GenreData) {
        val route = DetailRoute.Genre(genreId = genre.id, name = genre.name)
        _ui.update { it.copy(detailStack = it.detailStack + route) }
        viewModelScope.launch {
            try {
                val detail = api.getGenreDetail(genre.id, genre.name)
                replaceTopDetail { if (it is DetailRoute.Genre && it.genreId == genre.id) it.copy(detail = detail, loading = false) else it }
            } catch (e: Exception) {
                replaceTopDetail { if (it is DetailRoute.Genre && it.genreId == genre.id) it.copy(loading = false, error = e.message) else it }
            }
        }
    }

    fun openPodcast(showId: String, initialName: String = "") {
        val route = DetailRoute.Podcast(showId = showId, name = initialName)
        _ui.update { it.copy(detailStack = it.detailStack + route) }
        viewModelScope.launch {
            try {
                val (name, episodes) = api.getShowEpisodes(showId)
                replaceTopDetail {
                    if (it is DetailRoute.Podcast && it.showId == showId) {
                        it.copy(name = name.ifEmpty { initialName }, episodes = episodes, loading = false)
                    } else it
                }
            } catch (e: Exception) {
                replaceTopDetail { if (it is DetailRoute.Podcast && it.showId == showId) it.copy(loading = false, error = e.message) else it }
            }
        }
    }

    fun openSettings() {
        _ui.update { it.copy(detailStack = it.detailStack + DetailRoute.Settings, showNowPlaying = false) }
    }

    fun navigateBack(): Boolean {
        val cur = _ui.value
        return when {
            cur.showUpdateDialog && cur.updateDownloadProgress == null -> { _ui.update { it.copy(showUpdateDialog = false) }; true }
            cur.showWebLogin -> { _ui.update { it.copy(showWebLogin = false) }; true }
            cur.sidebarDrawerOpen -> { _ui.update { it.copy(sidebarDrawerOpen = false) }; true }
            cur.contextTrack != null -> { _ui.update { it.copy(contextTrack = null) }; true }
            cur.playlistPickerTrack != null -> { _ui.update { it.copy(playlistPickerTrack = null) }; true }
            cur.showEqualizer -> { _ui.update { it.copy(showEqualizer = false) }; true }
            cur.showQueue -> { _ui.update { it.copy(showQueue = false) }; true }
            cur.showNowPlaying -> { _ui.update { it.copy(showNowPlaying = false) }; true }
            cur.detailStack.isNotEmpty() -> { _ui.update { it.copy(detailStack = it.detailStack.dropLast(1)) }; true }
            else -> false
        }
    }

    private fun replaceTopDetail(transform: (DetailRoute) -> DetailRoute) {
        _ui.update { cur ->
            val updated = cur.detailStack.map(transform)
            cur.copy(detailStack = updated)
        }
    }

    // ── Favorites / Playlists / Offline Actions ──────────────────────────────

    fun toggleFavoriteTrack(track: TrackData) {
        val liked = track.trackId in _ui.value.favoriteTrackIds
        viewModelScope.launch {
            try {
                if (liked) {
                    api.removeFavorite(track.trackId)
                    _ui.update { it.copy(favoriteTrackIds = it.favoriteTrackIds - track.trackId) }
                    showMessage("Quitado de favoritos: ${track.title}")
                } else {
                    api.addFavorite(track.trackId)
                    _ui.update { it.copy(favoriteTrackIds = it.favoriteTrackIds + track.trackId) }
                    showMessage("Añadido a favoritos: ${track.title}")
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error actualizando favoritos")
            }
        }
    }

    fun toggleFavoriteAlbum(albumId: String) {
        val liked = albumId in _ui.value.favoriteAlbumIds
        viewModelScope.launch {
            try {
                if (liked) {
                    api.removeFavoriteAlbum(albumId)
                    _ui.update { it.copy(favoriteAlbumIds = it.favoriteAlbumIds - albumId) }
                    showMessage("Álbum quitado de favoritos")
                } else {
                    api.addFavoriteAlbum(albumId)
                    _ui.update { it.copy(favoriteAlbumIds = it.favoriteAlbumIds + albumId) }
                    showMessage("Álbum guardado en favoritos")
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error actualizando álbum")
            }
        }
    }

    fun toggleFavoriteArtist(artistId: String) {
        val liked = artistId in _ui.value.favoriteArtistIds
        viewModelScope.launch {
            try {
                if (liked) {
                    api.removeFavoriteArtist(artistId)
                    _ui.update { it.copy(favoriteArtistIds = it.favoriteArtistIds - artistId) }
                    showMessage("Artista quitado de favoritos")
                } else {
                    api.addFavoriteArtist(artistId)
                    _ui.update { it.copy(favoriteArtistIds = it.favoriteArtistIds + artistId) }
                    showMessage("Artista añadido a favoritos")
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error actualizando artista")
            }
        }
    }

    fun dislikeTrack(track: TrackData) {
        viewModelScope.launch {
            runCatching { api.dislikeTrack(track.trackId) }
                .onSuccess { showMessage("No recomendaremos: ${track.title}") }
                .onFailure { showMessage(it.message ?: "Error") }
        }
    }

    fun openPlaylistPicker(track: TrackData) {
        _ui.update { it.copy(contextTrack = null, playlistPickerTrack = track) }
        viewModelScope.launch {
            runCatching { api.getUserWritablePlaylists() }
                .onSuccess { list -> _ui.update { it.copy(writablePlaylists = list) } }
                .onFailure { showMessage(it.message ?: "Error cargando playlists") }
        }
    }

    fun addTrackToPlaylist(playlist: PlaylistData, track: TrackData) {
        _ui.update { it.copy(playlistPickerTrack = null) }
        viewModelScope.launch {
            try {
                api.addToPlaylist(playlist.playlistId, listOf(track.trackId))
                showMessage("Añadido a ${playlist.title}")
            } catch (e: DeezerException.TrackAlreadyInPlaylist) {
                showMessage("Ya estaba en ${playlist.title}")
            } catch (e: Exception) {
                showMessage(e.message ?: "Error añadiendo a playlist")
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, track: TrackData) {
        viewModelScope.launch {
            try {
                api.removeFromPlaylist(playlistId, listOf(track.trackId))
                replaceTopDetail { route ->
                    if (route is DetailRoute.Playlist && route.playlistId == playlistId && route.detail != null) {
                        val updatedTracks = route.detail.tracks.filterNot { it.trackId == track.trackId }
                        route.copy(
                            detail = route.detail.copy(
                                tracks = updatedTracks,
                                nbTracks = updatedTracks.size.toLong(),
                            )
                        )
                    } else {
                        route
                    }
                }
                showMessage(
                    if (_ui.value.language == AppLanguage.ES) {
                        "Quitado de la playlist: ${track.title}"
                    } else {
                        "Removed from playlist: ${track.title}"
                    }
                )
            } catch (e: Exception) {
                showMessage(
                    e.message ?: if (_ui.value.language == AppLanguage.ES) {
                        "Error quitando canción de la playlist"
                    } else {
                        "Error removing track from playlist"
                    }
                )
            }
        }
    }

    fun createPlaylist(title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        _ui.update { it.copy(showCreatePlaylistDialog = false) }
        viewModelScope.launch {
            try {
                api.createPlaylist(clean)
                showMessage("Playlist '$clean' creada")
                if (_ui.value.activeTab == MainTab.FAVORITES && _ui.value.favoritesCategory == FavoritesCategory.PLAYLISTS) {
                    loadFavoritesCategory(FavoritesCategory.PLAYLISTS)
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error creando playlist")
            }
        }
    }

    fun renamePlaylist(playlistId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            try {
                api.renamePlaylist(playlistId, clean)
                showMessage("Playlist renombrada a '$clean'")
                openPlaylist(playlistId)
            } catch (e: Exception) {
                showMessage(e.message ?: "Error renombrando playlist")
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            try {
                api.deletePlaylist(playlistId)
                showMessage("Playlist eliminada")
                navigateBack()
                if (_ui.value.favoritesCategory == FavoritesCategory.PLAYLISTS) {
                    loadFavoritesCategory(FavoritesCategory.PLAYLISTS)
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Error eliminando playlist")
            }
        }
    }

    fun downloadTrack(track: TrackData) {
        if (track.trackId in _ui.value.downloadingIds) return
        _ui.update { it.copy(downloadingIds = it.downloadingIds + track.trackId) }
        viewModelScope.launch {
            try {
                offlineRepo.downloadTrack(api, track, _ui.value.audioQuality)
                refreshOfflineState()
                showMessage("Descargado: ${track.title}")
            } catch (e: Exception) {
                showMessage("Error descargando: ${e.message}")
            } finally {
                _ui.update { it.copy(downloadingIds = it.downloadingIds - track.trackId) }
            }
        }
    }

    fun downloadAlbum(album: AlbumDetail) {
        if (album.albumId in _ui.value.downloadingIds) return
        _ui.update { it.copy(downloadingIds = it.downloadingIds + album.albumId) }
        showMessage("Descargando álbum ${album.title}...")
        viewModelScope.launch {
            try {
                offlineRepo.downloadAlbum(api, album, _ui.value.audioQuality)
                refreshOfflineState()
                showMessage("Álbum descargado: ${album.title}")
            } catch (e: Exception) {
                showMessage("Error descargando álbum: ${e.message}")
            } finally {
                _ui.update { it.copy(downloadingIds = it.downloadingIds - album.albumId) }
            }
        }
    }

    fun downloadPlaylist(playlist: PlaylistDetail) {
        if (playlist.playlistId in _ui.value.downloadingIds) return
        _ui.update { it.copy(downloadingIds = it.downloadingIds + playlist.playlistId) }
        showMessage("Descargando playlist ${playlist.title}...")
        viewModelScope.launch {
            try {
                offlineRepo.downloadPlaylist(api, playlist, _ui.value.audioQuality)
                refreshOfflineState()
                showMessage("Playlist descargada: ${playlist.title}")
            } catch (e: Exception) {
                showMessage("Error descargando playlist: ${e.message}")
            } finally {
                _ui.update { it.copy(downloadingIds = it.downloadingIds - playlist.playlistId) }
            }
        }
    }

    fun removeOfflineTrack(trackId: String) {
        offlineRepo.removeTrack(trackId)
        refreshOfflineState()
        showMessage("Descarga eliminada")
    }

    fun removeOfflineAlbum(albumId: String) {
        offlineRepo.removeAlbum(albumId)
        refreshOfflineState()
        showMessage("Álbum offline eliminado")
    }

    fun removeOfflinePlaylist(playlistId: String) {
        offlineRepo.removePlaylist(playlistId)
        refreshOfflineState()
        showMessage("Playlist offline eliminada")
    }

    fun clearAllOffline() {
        offlineRepo.clearAll()
        coverArtLoader.clearDiskCache()
        refreshOfflineState()
        showMessage("Descargas y caché borradas")
    }

    fun refreshOfflineState() {
        _ui.update {
            it.copy(
                offlineIndex = offlineRepo.loadIndex(),
                offlineSizeBytes = offlineRepo.totalOfflineSizeBytes(),
            )
        }
    }

    fun selectDownloadsCategory(cat: DownloadsCategory) {
        _ui.update { it.copy(downloadsCategory = cat) }
    }

    // ── Settings & Overlays ──────────────────────────────────────────────────

    fun setTheme(themeId: ThemeId) {
        tokenStore.setTheme(themeId)
        _ui.update { it.copy(themeId = themeId) }
    }

    fun setLanguage(lang: AppLanguage) {
        tokenStore.setLanguage(lang)
        _ui.update { it.copy(language = lang) }
    }

    fun setLayoutMode(mode: LayoutMode) {
        tokenStore.setLayoutMode(mode)
        _ui.update { it.copy(layoutMode = mode, sidebarDrawerOpen = false) }
    }

    fun setSidebarDrawerOpen(open: Boolean) {
        _ui.update { it.copy(sidebarDrawerOpen = open) }
    }

    fun toggleSidebarDrawer() {
        _ui.update { it.copy(sidebarDrawerOpen = !it.sidebarDrawerOpen) }
    }

    fun setAudioQuality(quality: AudioQuality) {
        tokenStore.setQuality(quality)
        _ui.update { it.copy(audioQuality = quality) }
    }

    fun updateEq(eq: EqSettings) {
        playerController.applyEq(eq)
        _ui.update { it.copy(eqSettings = eq) }
    }

    fun setShowNowPlaying(show: Boolean) { _ui.update { it.copy(showNowPlaying = show) } }
    fun setShowQueue(show: Boolean) { _ui.update { it.copy(showQueue = show) } }
    fun setShowEqualizer(show: Boolean) { _ui.update { it.copy(showEqualizer = show) } }
    fun setShowWebLogin(show: Boolean) { _ui.update { it.copy(showWebLogin = show) } }
    fun setContextTrack(track: TrackData?) { _ui.update { it.copy(contextTrack = track) } }
    fun closePlaylistPicker() { _ui.update { it.copy(playlistPickerTrack = null) } }
    fun setShowCreatePlaylistDialog(show: Boolean) { _ui.update { it.copy(showCreatePlaylistDialog = show) } }

    fun showMessage(msg: String) {
        _ui.update { it.copy(statusMessage = msg) }
    }

    fun consumeMessage() {
        _ui.update { it.copy(statusMessage = null) }
    }

    // ── In-App Updates (GitHub Releases) ─────────────────────────────────────

    fun checkForUpdates(manual: Boolean) {
        if (_ui.value.checkingUpdate) return
        val now = System.currentTimeMillis()
        if (!manual) {
            val lastCheck = tokenStore.getLastUpdateCheckMs()
            if (lastCheck > 0L && (now - lastCheck) < AppUpdater.AUTO_CHECK_INTERVAL_MS) {
                return
            }
        }
        viewModelScope.launch {
            _ui.update { it.copy(checkingUpdate = true, updateError = null) }
            try {
                val update = AppUpdater.checkLatestRelease()
                tokenStore.setLastUpdateCheckMs(System.currentTimeMillis())
                if (update != null) {
                    val skipped = tokenStore.getSkippedUpdateVersion()
                    val shouldShow = manual || skipped != update.versionName
                    _ui.update {
                        it.copy(
                            checkingUpdate = false,
                            availableUpdate = update,
                            showUpdateDialog = shouldShow,
                            downloadedUpdateApkPath = null,
                            updateDownloadProgress = null,
                            updateError = null,
                        )
                    }
                } else {
                    _ui.update { it.copy(checkingUpdate = false, availableUpdate = null) }
                    if (manual) {
                        showMessage(
                            if (_ui.value.language == AppLanguage.ES) {
                                "Ya tienes la última versión"
                            } else {
                                "You're up to date"
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                _ui.update { it.copy(checkingUpdate = false) }
                if (manual) {
                    showMessage(
                        if (_ui.value.language == AppLanguage.ES) {
                            "No se pudo comprobar actualizaciones: ${e.message}"
                        } else {
                            "Failed to check for updates: ${e.message}"
                        }
                    )
                }
            }
        }
    }

    fun openUpdateDialog() {
        if (_ui.value.availableUpdate != null) {
            _ui.update { it.copy(showUpdateDialog = true, updateError = null) }
        }
    }

    fun dismissUpdateDialog() {
        if (_ui.value.updateDownloadProgress != null) return
        _ui.update { it.copy(showUpdateDialog = false, updateError = null) }
    }

    fun skipAvailableUpdate() {
        val version = _ui.value.availableUpdate?.versionName
        if (version != null) {
            tokenStore.setSkippedUpdateVersion(version)
        }
        _ui.update { it.copy(showUpdateDialog = false, updateError = null) }
    }

    fun downloadAvailableUpdate() {
        val update = _ui.value.availableUpdate ?: return
        if (_ui.value.updateDownloadProgress != null) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    updateDownloadProgress = 0f,
                    downloadedUpdateApkPath = null,
                    updateError = null,
                )
            }
            try {
                val apkFile = AppUpdater.downloadApk(app, update) { downloaded, total ->
                    val fraction = if (total > 0L) {
                        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    _ui.update { it.copy(updateDownloadProgress = fraction) }
                }
                _ui.update {
                    it.copy(
                        updateDownloadProgress = null,
                        downloadedUpdateApkPath = apkFile.absolutePath,
                    )
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        updateDownloadProgress = null,
                        updateError = e.message ?: "Download error",
                    )
                }
            }
        }
    }
}
