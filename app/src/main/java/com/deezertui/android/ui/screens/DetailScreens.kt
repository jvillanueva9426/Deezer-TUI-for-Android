package com.deezertui.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deezertui.android.core.*
import com.deezertui.android.ui.DetailRoute
import com.deezertui.android.ui.components.*
import com.deezertui.android.ui.i18n.AppStrings
import com.deezertui.android.ui.theme.LocalDeezerPalette

@Composable
fun AlbumDetailScreen(
    route: DetailRoute.Album,
    strings: AppStrings,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    favoriteTrackIds: Set<String>,
    favoriteAlbumIds: Set<String>,
    offlineTrackIds: Set<String>,
    downloadingIds: Set<String>,
    onPlayTracks: (List<TrackData>, Int, String) -> Unit,
    onShuffleTracks: (List<TrackData>, String) -> Unit,
    onToggleFavoriteAlbum: (String) -> Unit,
    onDownloadAlbum: (AlbumDetail) -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleLikeTrack: (TrackData) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val detail = route.detail

    if (route.loading) {
        TuiLoadingCentered()
        return
    }
    if (detail == null) {
        EmptyCentered(route.error ?: strings.emptyList)
        return
    }

    val isAlbumLiked = detail.albumId in favoriteAlbumIds
    val isDownloading = detail.albumId in downloadingIds

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuiArtworkBox(
                url = detail.coverUrl.ifBlank { null },
                loader = loader,
                contentDescription = detail.title,
                modifier = Modifier.size(96.dp),
                fallbackIcon = Icons.Default.Album,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = detail.title,
                    color = palette.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = detail.artist,
                    color = palette.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(enabled = !detail.artistId.isNullOrBlank()) {
                        detail.artistId?.let(onOpenArtist)
                    },
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = listOf(detail.releaseDate, "${detail.tracks.size} ${strings.tracksCount}", detail.label)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    color = palette.textDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TuiActionChip(
                        label = strings.playAll,
                        icon = Icons.Default.PlayArrow,
                        active = true,
                        onClick = { onPlayTracks(detail.tracks, 0, detail.albumId) },
                    )
                    TuiActionChip(
                        label = "",
                        icon = Icons.Default.Shuffle,
                        onClick = { onShuffleTracks(detail.tracks, detail.albumId) },
                    )
                    TuiActionChip(
                        label = "",
                        icon = if (isAlbumLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        active = isAlbumLiked,
                        onClick = { onToggleFavoriteAlbum(detail.albumId) },
                    )
                    TuiActionChip(
                        label = "",
                        icon = Icons.Default.Download,
                        active = isDownloading,
                        onClick = { if (!isDownloading) onDownloadAlbum(detail) },
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(detail.tracks) { idx, track ->
                TuiTrackRow(
                    index = idx,
                    track = track,
                    loader = loader,
                    isPlayingThis = track.trackId == currentTrackId,
                    isActuallyPlaying = isActuallyPlaying,
                    isLiked = track.trackId in favoriteTrackIds,
                    isOffline = track.trackId in offlineTrackIds,
                    isDownloading = track.trackId in downloadingIds,
                    showCover = false,
                    onClick = { onPlayTracks(detail.tracks, idx, detail.albumId) },
                    onToggleLike = { onToggleLikeTrack(track) },
                    onMoreClick = { onMoreTrack(track) },
                )
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    route: DetailRoute.Artist,
    layoutMode: LayoutMode,
    strings: AppStrings,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    favoriteTrackIds: Set<String>,
    favoriteArtistIds: Set<String>,
    offlineTrackIds: Set<String>,
    downloadingIds: Set<String>,
    onPlayTracks: (List<TrackData>, Int) -> Unit,
    onToggleFavoriteArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleLikeTrack: (TrackData) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val detail = route.detail
    var activeTab by remember { mutableStateOf(ArtistSubTab.TOP_TRACKS) }

    if (route.loading) {
        TuiLoadingCentered()
        return
    }
    if (detail == null) {
        EmptyCentered(route.error ?: strings.emptyList)
        return
    }

    val isLiked = detail.artistId in favoriteArtistIds

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuiArtworkBox(
                url = detail.pictureUrl.ifBlank { null },
                loader = loader,
                contentDescription = detail.name,
                modifier = Modifier.size(84.dp),
                cornerRadius = 42.dp,
                fallbackIcon = Icons.Default.Person,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = detail.name,
                    color = palette.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = formatFans(detail.nbFan),
                    color = palette.textDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TuiActionChip(
                        label = strings.playAll,
                        icon = Icons.Default.PlayArrow,
                        active = true,
                        onClick = { onPlayTracks(detail.topTracks, 0) },
                    )
                    TuiActionChip(
                        label = if (isLiked) strings.actionUnlike else strings.actionLike,
                        icon = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        active = isLiked,
                        onClick = { onToggleFavoriteArtist(detail.artistId) },
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        TuiCategoryBar(
            items = listOf(
                ArtistSubTab.TOP_TRACKS to strings.topTracks,
                ArtistSubTab.ALBUMS to strings.albums,
                ArtistSubTab.LIVES to strings.lives,
                ArtistSubTab.OTHER to strings.other,
                ArtistSubTab.SIMILAR to strings.similar,
            ),
            selected = activeTab,
            layoutMode = layoutMode,
            onSelect = { activeTab = it },
        )
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        when (activeTab) {
            ArtistSubTab.TOP_TRACKS -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(detail.topTracks) { idx, track ->
                        TuiTrackRow(
                            index = idx,
                            track = track,
                            loader = loader,
                            isPlayingThis = track.trackId == currentTrackId,
                            isActuallyPlaying = isActuallyPlaying,
                            isLiked = track.trackId in favoriteTrackIds,
                            isOffline = track.trackId in offlineTrackIds,
                            isDownloading = track.trackId in downloadingIds,
                            onClick = { onPlayTracks(detail.topTracks, idx) },
                            onToggleLike = { onToggleLikeTrack(track) },
                            onMoreClick = { onMoreTrack(track) },
                        )
                    }
                }
            }

            ArtistSubTab.ALBUMS, ArtistSubTab.LIVES, ArtistSubTab.OTHER -> {
                val list = detail.albumsForTab(activeTab)
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(list) { _, album ->
                        TuiEntityRow(
                            title = album.title,
                            subtitle = album.recordType.uppercase(),
                            trailing = album.releaseDate,
                            imageUrl = album.coverUrl.ifBlank { null },
                            loader = loader,
                            fallbackIcon = Icons.Default.Album,
                            onClick = { onOpenAlbum(album.albumId) },
                        )
                    }
                }
            }

            ArtistSubTab.SIMILAR -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(detail.similarArtists) { _, sim ->
                        TuiEntityRow(
                            title = sim.name,
                            subtitle = formatFans(sim.nbFan),
                            imageUrl = sim.pictureUrl.ifBlank { null },
                            loader = loader,
                            fallbackIcon = Icons.Default.Person,
                            circularImage = true,
                            onClick = { onOpenArtist(sim.artistId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistDetailScreen(
    route: DetailRoute.Playlist,
    strings: AppStrings,
    language: AppLanguage,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    favoriteTrackIds: Set<String>,
    offlineTrackIds: Set<String>,
    downloadingIds: Set<String>,
    onPlayTracks: (List<TrackData>, Int, String) -> Unit,
    onShuffleTracks: (List<TrackData>, String) -> Unit,
    onDownloadPlaylist: (PlaylistDetail) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onToggleLikeTrack: (TrackData) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val detail = route.detail
    var sortMode by remember { mutableStateOf(PlaylistSortMode.DEFAULT) }
    var filterQuery by remember(route.playlistId) { mutableStateOf("") }
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }

    if (route.loading) {
        TuiLoadingCentered()
        return
    }
    if (detail == null) {
        EmptyCentered(route.error ?: strings.emptyList)
        return
    }

    val displayedTracks = remember(detail.tracks, sortMode, filterQuery) {
        val sorted = when (sortMode) {
            PlaylistSortMode.DEFAULT -> detail.tracks
            PlaylistSortMode.RECENTLY_ADDED -> detail.tracks.sortedByDescending { it.dateAdd }
            PlaylistSortMode.TITLE -> detail.tracks.sortedBy { it.title.lowercase() }
            PlaylistSortMode.ARTIST -> detail.tracks.sortedBy { it.artist.lowercase() }
            PlaylistSortMode.ALBUM -> detail.tracks.sortedBy { it.album.lowercase() }
            PlaylistSortMode.DURATION -> detail.tracks.sortedBy { it.durationSecs }
        }
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) sorted
        else sorted.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
    }
    val isDownloading = detail.playlistId in downloadingIds

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuiArtworkBox(
                url = detail.coverUrl.ifBlank { null },
                loader = loader,
                contentDescription = detail.title,
                modifier = Modifier.size(76.dp),
                fallbackIcon = Icons.AutoMirrored.Filled.QueueMusic,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = detail.title,
                    color = palette.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOf(detail.creator, "${detail.tracks.size} ${strings.tracksCount}")
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    color = palette.textDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TuiActionChip(
                        label = strings.playAll,
                        icon = Icons.Default.PlayArrow,
                        active = true,
                        onClick = { onPlayTracks(displayedTracks, 0, detail.playlistId) },
                    )
                    TuiActionChip(
                        label = "",
                        icon = Icons.Default.Shuffle,
                        onClick = { onShuffleTracks(displayedTracks, detail.playlistId) },
                    )
                    TuiActionChip(
                        label = "",
                        icon = Icons.Default.Download,
                        active = isDownloading,
                        onClick = { if (!isDownloading) onDownloadPlaylist(detail) },
                    )
                    TuiActionChip(
                        label = "",
                        icon = Icons.Default.Edit,
                        onClick = { renameText = detail.title; showRename = !showRename },
                    )
                    TuiActionChip(
                        label = "",
                        icon = Icons.Default.DeleteOutline,
                        onClick = { onDeletePlaylist(detail.playlistId) },
                    )
                }
            }
        }

        // Filter + Sort bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.FilterList, contentDescription = null, tint = palette.textDim, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                singleLine = true,
                textStyle = TextStyle(color = palette.text, fontSize = 13.sp),
                cursorBrush = SolidColor(palette.primary),
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                decorationBox = { inner ->
                    if (filterQuery.isEmpty()) {
                        Text(
                            text = if (language == AppLanguage.ES) "Filtrar canciones..." else "Filter tracks...",
                            color = palette.textDim,
                            fontSize = 12.sp,
                        )
                    }
                    inner()
                },
            )
            TuiActionChip(
                label = if (language == AppLanguage.ES) sortMode.labelEs else sortMode.labelEn,
                icon = Icons.AutoMirrored.Filled.Sort,
                onClick = {
                    val all = PlaylistSortMode.entries
                    sortMode = all[(all.indexOf(sortMode) + 1) % all.size]
                },
            )
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        if (showRename) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface)
                    .border(1.dp, palette.primary)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.text, fontSize = 14.sp),
                    cursorBrush = SolidColor(palette.primary),
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                )
                TuiButton(label = strings.save, primary = true, onClick = {
                    showRename = false
                    onRenamePlaylist(detail.playlistId, renameText)
                })
                IconButton(onClick = { showRename = false }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = palette.textDim)
                }
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(displayedTracks) { idx, track ->
                TuiTrackRow(
                    index = idx,
                    track = track,
                    loader = loader,
                    isPlayingThis = track.trackId == currentTrackId,
                    isActuallyPlaying = isActuallyPlaying,
                    isLiked = track.trackId in favoriteTrackIds,
                    isOffline = track.trackId in offlineTrackIds,
                    isDownloading = track.trackId in downloadingIds,
                    onClick = { onPlayTracks(displayedTracks, idx, detail.playlistId) },
                    onToggleLike = { onToggleLikeTrack(track) },
                    onMoreClick = { onMoreTrack(track) },
                )
            }
        }
    }
}

private enum class GenreSubTab { TRACKS, NEW_RELEASES, ALBUMS, ARTISTS, PLAYLISTS, RADIOS }

@Composable
fun GenreDetailScreen(
    route: DetailRoute.Genre,
    layoutMode: LayoutMode,
    strings: AppStrings,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    favoriteTrackIds: Set<String>,
    offlineTrackIds: Set<String>,
    downloadingIds: Set<String>,
    onPlayTracks: (List<TrackData>, Int) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onPlayRadio: (RadioData) -> Unit,
    onToggleLikeTrack: (TrackData) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val detail = route.detail
    var tab by remember { mutableStateOf(GenreSubTab.TRACKS) }

    if (route.loading) {
        TuiLoadingCentered()
        return
    }
    if (detail == null) {
        EmptyCentered(route.error ?: strings.emptyList)
        return
    }

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        TuiCategoryBar(
            items = listOf(
                GenreSubTab.TRACKS to strings.searchTracks,
                GenreSubTab.NEW_RELEASES to strings.exploreDiscovery,
                GenreSubTab.ALBUMS to strings.searchAlbums,
                GenreSubTab.ARTISTS to strings.searchArtists,
                GenreSubTab.PLAYLISTS to strings.searchPlaylists,
                GenreSubTab.RADIOS to strings.exploreRadios,
            ),
            selected = tab,
            layoutMode = layoutMode,
            onSelect = { tab = it },
        )
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        when (tab) {
            GenreSubTab.TRACKS -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(detail.tracks) { idx, track ->
                        TuiTrackRow(
                            index = idx,
                            track = track,
                            loader = loader,
                            isPlayingThis = track.trackId == currentTrackId,
                            isActuallyPlaying = isActuallyPlaying,
                            isLiked = track.trackId in favoriteTrackIds,
                            isOffline = track.trackId in offlineTrackIds,
                            isDownloading = track.trackId in downloadingIds,
                            onClick = { onPlayTracks(detail.tracks, idx) },
                            onToggleLike = { onToggleLikeTrack(track) },
                            onMoreClick = { onMoreTrack(track) },
                        )
                    }
                }
            }

            GenreSubTab.NEW_RELEASES -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(detail.newReleases) { _, album ->
                        TuiEntityRow(
                            title = album.title,
                            subtitle = album.artist,
                            trailing = album.releaseDate,
                            imageUrl = album.coverUrl.ifBlank { null },
                            loader = loader,
                            fallbackIcon = Icons.Default.Album,
                            onClick = { onOpenAlbum(album.albumId) },
                        )
                    }
                }
            }

            GenreSubTab.ALBUMS -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(detail.albums) { _, album ->
                        TuiEntityRow(
                            title = album.title,
                            subtitle = album.artist,
                            trailing = if (album.nbTracks > 0) "${album.nbTracks}" else "",
                            imageUrl = album.coverUrl.ifBlank { null },
                            loader = loader,
                            fallbackIcon = Icons.Default.Album,
                            onClick = { onOpenAlbum(album.albumId) },
                        )
                    }
                }
            }

            GenreSubTab.ARTISTS -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(detail.artists) { _, art ->
                        TuiEntityRow(
                            title = art.name,
                            subtitle = "",
                            imageUrl = art.pictureUrl.ifBlank { null },
                            loader = loader,
                            fallbackIcon = Icons.Default.Person,
                            circularImage = true,
                            onClick = { onOpenArtist(art.artistId) },
                        )
                    }
                }
            }

            GenreSubTab.PLAYLISTS -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(detail.playlists) { _, pl ->
                        TuiEntityRow(
                            title = pl.title,
                            subtitle = pl.author,
                            trailing = "${pl.nbSongs}",
                            imageUrl = pl.pictureUrl.ifBlank { null },
                            loader = loader,
                            fallbackIcon = Icons.AutoMirrored.Filled.QueueMusic,
                            onClick = { onOpenPlaylist(pl.playlistId) },
                        )
                    }
                }
            }

            GenreSubTab.RADIOS -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(detail.radios) { _, radio ->
                        TuiEntityRow(
                            title = radio.title,
                            subtitle = radio.description,
                            imageUrl = radio.pictureUrl.ifBlank { null },
                            loader = loader,
                            fallbackIcon = Icons.Default.Radio,
                            trailingIcon = Icons.Default.PlayArrow,
                            onClick = { onPlayRadio(radio) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PodcastDetailScreen(
    route: DetailRoute.Podcast,
    strings: AppStrings,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    onPlayTracks: (List<TrackData>, Int) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val tracks = remember(route.episodes) { route.episodes.map { it.toTrack() } }

    if (route.loading) {
        TuiLoadingCentered()
        return
    }
    if (tracks.isEmpty()) {
        EmptyCentered(route.error ?: strings.emptyList)
        return
    }

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        TuiTableHeader(
            col1 = route.name.ifBlank { "Podcast" },
            col2 = "",
            col3 = "${tracks.size}",
            countLabel = "${route.name} (${tracks.size})",
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(tracks) { idx, ep ->
                TuiTrackRow(
                    index = idx,
                    track = ep,
                    loader = loader,
                    isPlayingThis = ep.trackId == currentTrackId,
                    isActuallyPlaying = isActuallyPlaying,
                    isLiked = false,
                    isOffline = false,
                    onClick = { onPlayTracks(tracks, idx) },
                    onToggleLike = {},
                    onMoreClick = { onMoreTrack(ep) },
                )
            }
        }
    }
}
