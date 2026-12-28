package com.deezertui.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import com.deezertui.android.core.DisplayItem
import com.deezertui.android.core.ItemKind
import com.deezertui.android.core.LayoutMode
import com.deezertui.android.player.PlaybackUiState
import com.deezertui.android.ui.*
import com.deezertui.android.ui.components.*
import com.deezertui.android.ui.i18n.AppStrings
import com.deezertui.android.ui.i18n.stringsFor
import com.deezertui.android.ui.screens.*
import com.deezertui.android.ui.theme.DeezerAndroidTheme
import com.deezertui.android.ui.theme.LocalDeezerPalette
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission on Android 13+ */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        requestNotificationPermissionIfNeeded()
        handleIntentDeepLink(intent)

        setContent {
            val ui by viewModel.ui.collectAsState()
            val playback by viewModel.playbackState.collectAsState()
            val strings = remember(ui.language) { stringsFor(ui.language) }

            DeezerAndroidTheme(themeId = ui.themeId) {
                BackHandler(
                    enabled = ui.showUpdateDialog ||
                        ui.showWebLogin ||
                        ui.sidebarDrawerOpen ||
                        ui.contextTrack != null ||
                        ui.playlistPickerTrack != null ||
                        ui.showEqualizer ||
                        ui.showQueue ||
                        ui.showNowPlaying ||
                        ui.detailStack.isNotEmpty()
                ) {
                    viewModel.navigateBack()
                }

                DeezerAndroidRoot(
                    viewModel = viewModel,
                    ui = ui,
                    playback = playback,
                    strings = strings,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.playerController.ensureMediaSessionConnected()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentDeepLink(intent)
    }

    private fun handleIntentDeepLink(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("deezer://autolog/", ignoreCase = true)) {
            viewModel.handleDeepLink(data)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun DeezerAndroidRoot(
    viewModel: MainViewModel,
    ui: AppUiState,
    playback: PlaybackUiState,
    strings: AppStrings,
) {
    val palette = LocalDeezerPalette.current

    val activeNotification = playback.errorMessage ?: ui.statusMessage
    LaunchedEffect(activeNotification) {
        if (activeNotification != null) {
            delay(3200L)
            viewModel.consumeMessage()
            viewModel.playerController.clearError()
        }
    }

    if (ui.showWebLogin) {
        WebLoginScreen(
            onArlCaptured = { arl -> viewModel.loginWithExactArl(arl) },
            onClose = { viewModel.setShowWebLogin(false) },
        )
        return
    }

    when (val auth = ui.auth) {
        AuthState.Checking -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.background),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DeezerBrandHeader(subtitle = strings.connecting)
                    Spacer(Modifier.height(18.dp))
                    CircularProgressIndicator(color = palette.primary, strokeWidth = 2.5.dp)
                }
            }
            return
        }

        is AuthState.LoggedOut -> {
            LoginScreen(
                state = auth,
                strings = strings,
                onLoginWithToken = { viewModel.loginWithRawTokenInput(it) },
                onOpenWebLogin = { viewModel.setShowWebLogin(true) },
                onImportDesktopConfig = { viewModel.importDesktopConfig(it) },
            )
            return
        }

        is AuthState.FamilyPicker -> {
            FamilyProfilePickerScreen(
                profiles = auth.profiles,
                strings = strings,
                onSelect = { viewModel.selectFamilyProfile(it) },
                onCancel = { viewModel.cancelFamilyPicker() },
            )
            return
        }

        is AuthState.Authenticated -> Unit
    }

    val offlineTrackIds = remember(ui.offlineIndex) {
        ui.offlineIndex.tracks.map { it.track.trackId }.toSet()
    }

    fun handleDisplayItemClick(item: DisplayItem, list: List<DisplayItem>) {
        when (item.kind) {
            ItemKind.TRACK, ItemKind.EPISODE -> {
                val playable = list.mapNotNull { it.track }
                val targetId = item.track?.trackId
                val idx = playable.indexOfFirst { it.trackId == targetId }.coerceAtLeast(0)
                if (playable.isNotEmpty()) {
                    viewModel.playerController.playTracks(playable, idx)
                }
            }
            ItemKind.ALBUM -> item.albumId?.let { viewModel.openAlbum(it) }
            ItemKind.ARTIST -> item.artistId?.let { viewModel.openArtist(it) }
            ItemKind.PLAYLIST -> item.playlistId?.let { viewModel.openPlaylist(it) }
            ItemKind.PODCAST -> item.showId?.let { viewModel.openPodcast(it, item.title) }
            ItemKind.PROFILE -> Unit
        }
    }

    val topDetail = ui.detailStack.lastOrNull()
    val backDestination: String? = if (topDetail == null) {
        null
    } else {
        when (topDetail) {
            is DetailRoute.Album -> topDetail.detail?.title ?: "Album"
            is DetailRoute.Artist -> topDetail.detail?.name ?: "Artist"
            is DetailRoute.Playlist -> topDetail.detail?.title ?: "Playlist"
            is DetailRoute.Genre -> topDetail.name
            is DetailRoute.Podcast -> topDetail.name.ifBlank { "Podcast" }
            DetailRoute.Settings -> strings.settingsTitle
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        val isWideScreen = maxWidth >= 680.dp
        val showDockedSidebar = isWideScreen && ui.layoutMode == LayoutMode.MODERN && topDetail == null

        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar (when docked sidebar is visible, menu icon isn't needed)
            TuiTopHeader(
                ui = ui,
                strings = strings,
                backDestination = backDestination,
                showMenuButton = !showDockedSidebar,
                onBack = { viewModel.navigateBack() },
                onToggleSidebar = { viewModel.toggleSidebarDrawer() },
                onSelectTab = { viewModel.selectTab(it) },
                onOpenQueue = { viewModel.setShowQueue(true) },
                onOpenEqualizer = { viewModel.setShowEqualizer(true) },
                onOpenSettings = { viewModel.openSettings() },
            )

            // Main workspace (docked sidebar + content on tablets/landscape, full width on phones)
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (showDockedSidebar) {
                    TuiSidebarPanel(
                        ui = ui,
                        playback = playback,
                        strings = strings,
                        loader = viewModel.coverArtLoader,
                        isDrawer = false,
                        onClose = {},
                        onSelectSearch = { viewModel.selectTab(MainTab.SEARCH) },
                        onSelectFavorites = { cat ->
                            viewModel.selectTab(MainTab.FAVORITES)
                            viewModel.selectFavoritesCategory(cat)
                        },
                        onSelectExplore = { cat ->
                            viewModel.selectTab(MainTab.EXPLORE)
                            viewModel.selectExploreCategory(cat)
                        },
                        onSelectDownloads = { cat ->
                            viewModel.selectTab(MainTab.DOWNLOADS)
                            viewModel.selectDownloadsCategory(cat)
                        },
                        onOpenNowPlaying = { viewModel.setShowNowPlaying(true) },
                    )
                    VerticalDivider(thickness = 1.dp, color = palette.border)
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (topDetail != null) {
                        when (topDetail) {
                            is DetailRoute.Album -> AlbumDetailScreen(
                                route = topDetail,
                                strings = strings,
                                loader = viewModel.coverArtLoader,
                                currentTrackId = playback.currentTrack?.trackId,
                                isActuallyPlaying = playback.isPlaying,
                                favoriteTrackIds = ui.favoriteTrackIds,
                                favoriteAlbumIds = ui.favoriteAlbumIds,
                                offlineTrackIds = offlineTrackIds,
                                downloadingIds = ui.downloadingIds,
                                onPlayTracks = { tracks, idx, albId ->
                                    viewModel.playerController.playTracks(tracks, idx, "album_page", albId)
                                },
                                onShuffleTracks = { tracks, albId ->
                                    viewModel.playerController.playTracks(tracks.shuffled(), 0, "album_page", albId)
                                },
                                onToggleFavoriteAlbum = { viewModel.toggleFavoriteAlbum(it) },
                                onDownloadAlbum = { viewModel.downloadAlbum(it) },
                                onOpenArtist = { viewModel.openArtist(it) },
                                onToggleLikeTrack = { viewModel.toggleFavoriteTrack(it) },
                                onMoreTrack = { viewModel.setContextTrack(it) },
                            )

                            is DetailRoute.Artist -> ArtistDetailScreen(
                                route = topDetail,
                                layoutMode = ui.layoutMode,
                                strings = strings,
                                loader = viewModel.coverArtLoader,
                                currentTrackId = playback.currentTrack?.trackId,
                                isActuallyPlaying = playback.isPlaying,
                                favoriteTrackIds = ui.favoriteTrackIds,
                                favoriteArtistIds = ui.favoriteArtistIds,
                                offlineTrackIds = offlineTrackIds,
                                downloadingIds = ui.downloadingIds,
                                onPlayTracks = { tracks, idx ->
                                    viewModel.playerController.playTracks(tracks, idx, "artist_top", topDetail.artistId)
                                },
                                onToggleFavoriteArtist = { viewModel.toggleFavoriteArtist(it) },
                                onOpenAlbum = { viewModel.openAlbum(it) },
                                onOpenArtist = { viewModel.openArtist(it) },
                                onToggleLikeTrack = { viewModel.toggleFavoriteTrack(it) },
                                onMoreTrack = { viewModel.setContextTrack(it) },
                            )

                            is DetailRoute.Playlist -> PlaylistDetailScreen(
                                route = topDetail,
                                strings = strings,
                                language = ui.language,
                                loader = viewModel.coverArtLoader,
                                currentTrackId = playback.currentTrack?.trackId,
                                isActuallyPlaying = playback.isPlaying,
                                favoriteTrackIds = ui.favoriteTrackIds,
                                offlineTrackIds = offlineTrackIds,
                                downloadingIds = ui.downloadingIds,
                                onPlayTracks = { tracks, idx, plId ->
                                    viewModel.playerController.playTracks(tracks, idx, "playlist_page", plId)
                                },
                                onShuffleTracks = { tracks, plId ->
                                    viewModel.playerController.playTracks(tracks.shuffled(), 0, "playlist_page", plId)
                                },
                                onDownloadPlaylist = { viewModel.downloadPlaylist(it) },
                                onRenamePlaylist = { id, name -> viewModel.renamePlaylist(id, name) },
                                onDeletePlaylist = { viewModel.deletePlaylist(it) },
                                onToggleLikeTrack = { viewModel.toggleFavoriteTrack(it) },
                                onMoreTrack = { viewModel.setContextTrack(it) },
                            )

                            is DetailRoute.Genre -> GenreDetailScreen(
                                route = topDetail,
                                layoutMode = ui.layoutMode,
                                strings = strings,
                                loader = viewModel.coverArtLoader,
                                currentTrackId = playback.currentTrack?.trackId,
                                isActuallyPlaying = playback.isPlaying,
                                favoriteTrackIds = ui.favoriteTrackIds,
                                offlineTrackIds = offlineTrackIds,
                                downloadingIds = ui.downloadingIds,
                                onPlayTracks = { tracks, idx -> viewModel.playerController.playTracks(tracks, idx) },
                                onOpenAlbum = { viewModel.openAlbum(it) },
                                onOpenArtist = { viewModel.openArtist(it) },
                                onOpenPlaylist = { viewModel.openPlaylist(it) },
                                onPlayRadio = { viewModel.playRadio(it) },
                                onToggleLikeTrack = { viewModel.toggleFavoriteTrack(it) },
                                onMoreTrack = { viewModel.setContextTrack(it) },
                            )

                            is DetailRoute.Podcast -> PodcastDetailScreen(
                                route = topDetail,
                                strings = strings,
                                loader = viewModel.coverArtLoader,
                                currentTrackId = playback.currentTrack?.trackId,
                                isActuallyPlaying = playback.isPlaying,
                                onPlayTracks = { tracks, idx -> viewModel.playerController.playTracks(tracks, idx) },
                                onMoreTrack = { viewModel.setContextTrack(it) },
                            )

                            DetailRoute.Settings -> SettingsScreen(
                                ui = ui,
                                strings = strings,
                                currentArl = viewModel.tokenStore.getArl(),
                                onExportDesktopConfig = { viewModel.tokenStore.exportDesktopConfigJson() },
                                onUpdateArl = { viewModel.updateArlInPlace(it) },
                                onSwitchFamilyProfile = { viewModel.startSwitchFamilyProfile() },
                                onSelectLayout = { viewModel.setLayoutMode(it) },
                                onSelectQuality = { viewModel.setAudioQuality(it) },
                                onSelectTheme = { viewModel.setTheme(it) },
                                onSelectLanguage = { viewModel.setLanguage(it) },
                                onCheckUpdates = { viewModel.checkForUpdates(manual = true) },
                                onOpenAvailableUpdate = { viewModel.openUpdateDialog() },
                                onClearOffline = { viewModel.clearAllOffline() },
                                onLogout = { viewModel.logout() },
                                onToast = { viewModel.showMessage(it) },
                            )
                        }
                    } else {
                        when (ui.activeTab) {
                            MainTab.SEARCH -> SearchTabScreen(
                                ui = ui,
                                strings = strings,
                                loader = viewModel.coverArtLoader,
                                currentTrackId = playback.currentTrack?.trackId,
                                isActuallyPlaying = playback.isPlaying,
                                onQueryChange = { viewModel.updateSearchQuery(it) },
                                onExecuteSearch = { viewModel.executeSearch() },
                                onSelectCategory = { viewModel.selectSearchCategory(it) },
                                onItemClick = ::handleDisplayItemClick,
                                onToggleLikeTrack = { viewModel.toggleFavoriteTrack(it) },
                                onMoreTrack = { viewModel.setContextTrack(it) },
                            )

                            MainTab.FAVORITES -> FavoritesTabScreen(
                                ui = ui,
                                strings = strings,
                                loader = viewModel.coverArtLoader,
                                currentTrackId = playback.currentTrack?.trackId,
                                isActuallyPlaying = playback.isPlaying,
                                onSelectCategory = { viewModel.selectFavoritesCategory(it) },
                                onPlayAllTracks = { tracks, shuffle ->
                                    val list = if (shuffle) tracks.shuffled() else tracks
                                    viewModel.playerController.playTracks(list, 0, "favorites")
                                },
                                onCreatePlaylistClick = { viewModel.setShowCreatePlaylistDialog(true) },
                                onItemClick = ::handleDisplayItemClick,
                                onToggleLikeTrack = { viewModel.toggleFavoriteTrack(it) },
                                onMoreTrack = { viewModel.setContextTrack(it) },
                            )

                            MainTab.EXPLORE -> ExploreTabScreen(
                                ui = ui,
                                strings = strings,
                                loader = viewModel.coverArtLoader,
                                onSelectCategory = { viewModel.selectExploreCategory(it) },
                                onOpenAlbum = { viewModel.openAlbum(it) },
                                onPlayMood = { viewModel.playMood(it) },
                                onOpenGenre = { viewModel.openGenre(it) },
                                onPlayRadio = { viewModel.playRadio(it) },
                            )

                            MainTab.DOWNLOADS -> DownloadsTabScreen(
                                ui = ui,
                                strings = strings,
                                loader = viewModel.coverArtLoader,
                                currentTrackId = playback.currentTrack?.trackId,
                                isActuallyPlaying = playback.isPlaying,
                                onSelectCategory = { viewModel.selectDownloadsCategory(it) },
                                onPlayTracks = { tracks, idx -> viewModel.playerController.playTracks(tracks, idx, "offline") },
                                onOpenAlbum = { viewModel.openAlbum(it) },
                                onOpenPlaylist = { viewModel.openPlaylist(it) },
                                onToggleLikeTrack = { viewModel.toggleFavoriteTrack(it) },
                                onMoreTrack = { viewModel.setContextTrack(it) },
                                onRemoveOfflineAlbum = { viewModel.removeOfflineAlbum(it) },
                                onRemoveOfflinePlaylist = { viewModel.removeOfflinePlaylist(it) },
                            )
                        }
                    }
                }
            }

            // Always-visible Android-adapted `deezer-tui` Player Bar
            val currentTrack = playback.currentTrack
            TuiPlayerBar(
                playback = playback,
                strings = strings,
                loader = viewModel.coverArtLoader,
                isLiked = currentTrack != null && currentTrack.trackId in ui.favoriteTrackIds,
                statusNotification = activeNotification,
                onOpenNowPlaying = { viewModel.setShowNowPlaying(true) },
                onToggleLike = { currentTrack?.let { viewModel.toggleFavoriteTrack(it) } },
                onSeek = { viewModel.playerController.seekTo(it) },
                onTogglePlayPause = { viewModel.playerController.togglePlayPause() },
                onNext = { viewModel.playerController.skipNext() },
                onPrev = { viewModel.playerController.skipPrevious() },
                onToggleShuffle = { viewModel.playerController.toggleShuffle() },
                onCycleRepeat = { viewModel.playerController.cycleRepeatMode() },
                onStartMix = {
                    currentTrack?.let { viewModel.playTrackMix(it) }
                        ?: viewModel.showMessage(if (ui.language == com.deezertui.android.core.AppLanguage.ES) "Reproduce una canción primero" else "Play a track first")
                },
                onStartFlow = { viewModel.playFlow() },
            )
        }

        // Slide-over TUI Sidebar Drawer (phones)
        if (ui.sidebarDrawerOpen && !showDockedSidebar) {
            TuiSidebarDrawer(
                ui = ui,
                playback = playback,
                strings = strings,
                loader = viewModel.coverArtLoader,
                onClose = { viewModel.setSidebarDrawerOpen(false) },
                onSelectSearch = { viewModel.selectTab(MainTab.SEARCH) },
                onSelectFavorites = { cat ->
                    viewModel.selectTab(MainTab.FAVORITES)
                    viewModel.selectFavoritesCategory(cat)
                },
                onSelectExplore = { cat ->
                    viewModel.selectTab(MainTab.EXPLORE)
                    viewModel.selectExploreCategory(cat)
                },
                onSelectDownloads = { cat ->
                    viewModel.selectTab(MainTab.DOWNLOADS)
                    viewModel.selectDownloadsCategory(cat)
                },
                onOpenNowPlaying = { viewModel.setShowNowPlaying(true) },
            )
        }

        // Full-Screen Now Playing
        if (ui.showNowPlaying && playback.currentTrack != null) {
            val cur = playback.currentTrack
            val isOffline = cur.trackId in offlineTrackIds
            NowPlayingFullScreen(
                playback = playback,
                loader = viewModel.coverArtLoader,
                isLiked = cur.trackId in ui.favoriteTrackIds,
                isOffline = isOffline,
                isDownloading = cur.trackId in ui.downloadingIds,
                onDismiss = { viewModel.setShowNowPlaying(false) },
                onSeek = { viewModel.playerController.seekTo(it) },
                onTogglePlayPause = { viewModel.playerController.togglePlayPause() },
                onPrevious = { viewModel.playerController.skipPrevious() },
                onNext = { viewModel.playerController.skipNext() },
                onToggleShuffle = { viewModel.playerController.toggleShuffle() },
                onCycleRepeat = { viewModel.playerController.cycleRepeatMode() },
                onToggleLike = { viewModel.toggleFavoriteTrack(cur) },
                onStartMix = { viewModel.playTrackMix(cur) },
                onDownloadOrRemove = {
                    if (isOffline) viewModel.removeOfflineTrack(cur.trackId) else viewModel.downloadTrack(cur)
                },
                onAddToPlaylist = { viewModel.openPlaylistPicker(cur) },
                onOpenAlbum = { viewModel.openAlbum(it) },
                onOpenArtist = { viewModel.openArtist(it) },
                onOpenEqualizer = { viewModel.setShowEqualizer(true) },
                onOpenQueue = { viewModel.setShowQueue(true) },
            )
        }

        if (ui.showQueue) {
            QueueBottomSheet(
                playback = playback,
                strings = strings,
                loader = viewModel.coverArtLoader,
                onDismiss = { viewModel.setShowQueue(false) },
                onJumpTo = { viewModel.playerController.jumpToQueueIndex(it) },
                onRemove = { viewModel.playerController.removeFromQueue(it) },
                onClear = { viewModel.playerController.clearQueue() },
            )
        }

        if (ui.showEqualizer) {
            EqualizerBottomSheet(
                eq = ui.eqSettings,
                strings = strings,
                onUpdate = { viewModel.updateEq(it) },
                onDismiss = { viewModel.setShowEqualizer(false) },
            )
        }

        val ctxTrack = ui.contextTrack
        if (ctxTrack != null) {
            val isOffline = ctxTrack.trackId in offlineTrackIds
            val activeEditablePlaylist = (topDetail as? DetailRoute.Playlist)
                ?.detail
                ?.takeIf { it.canEdit && it.tracks.any { t -> t.trackId == ctxTrack.trackId } }
            TrackContextBottomSheet(
                track = ctxTrack,
                strings = strings,
                loader = viewModel.coverArtLoader,
                isLiked = ctxTrack.trackId in ui.favoriteTrackIds,
                isOffline = isOffline,
                onDismiss = { viewModel.setContextTrack(null) },
                onPlayNext = { viewModel.playerController.playNext(ctxTrack) },
                onAddToQueue = { viewModel.playerController.addToQueue(ctxTrack) },
                onToggleLike = { viewModel.toggleFavoriteTrack(ctxTrack) },
                onAddToPlaylist = { viewModel.openPlaylistPicker(ctxTrack) },
                onRemoveFromPlaylist = activeEditablePlaylist?.let { pl ->
                    { viewModel.removeTrackFromPlaylist(pl.playlistId, ctxTrack) }
                },
                onGoToAlbum = { ctxTrack.albumId?.let { viewModel.openAlbum(it) } },
                onGoToArtist = { ctxTrack.artistId?.let { viewModel.openArtist(it) } },
                onStartMix = { viewModel.playTrackMix(ctxTrack) },
                onDownloadOrRemove = {
                    if (isOffline) viewModel.removeOfflineTrack(ctxTrack.trackId) else viewModel.downloadTrack(ctxTrack)
                },
                onDislike = { viewModel.dislikeTrack(ctxTrack) },
            )
        }

        val pickTrack = ui.playlistPickerTrack
        if (pickTrack != null) {
            PlaylistPickerDialog(
                playlists = ui.writablePlaylists,
                strings = strings,
                onSelect = { pl -> viewModel.addTrackToPlaylist(pl, pickTrack) },
                onCreateNew = { viewModel.setShowCreatePlaylistDialog(true) },
                onDismiss = { viewModel.closePlaylistPicker() },
            )
        }

        if (ui.showCreatePlaylistDialog) {
            CreatePlaylistDialog(
                strings = strings,
                onCreate = { viewModel.createPlaylist(it) },
                onDismiss = { viewModel.setShowCreatePlaylistDialog(false) },
            )
        }

        val pendingUpdate = ui.availableUpdate
        if (ui.showUpdateDialog && pendingUpdate != null) {
            UpdateAvailableModal(
                update = pendingUpdate,
                strings = strings,
                downloadProgress = ui.updateDownloadProgress,
                downloadedApkPath = ui.downloadedUpdateApkPath,
                errorMessage = ui.updateError,
                onDownload = { viewModel.downloadAvailableUpdate() },
                onSkipVersion = { viewModel.skipAvailableUpdate() },
                onDismiss = { viewModel.dismissUpdateDialog() },
            )
        }
    }
}
