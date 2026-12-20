package com.deezertui.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deezertui.android.core.*
import com.deezertui.android.ui.*
import com.deezertui.android.ui.components.*
import com.deezertui.android.ui.i18n.AppStrings
import com.deezertui.android.ui.theme.LocalDeezerPalette

// ── SEARCH TAB ───────────────────────────────────────────────────────────────

@Composable
fun SearchTabScreen(
    ui: AppUiState,
    strings: AppStrings,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    onQueryChange: (String) -> Unit,
    onExecuteSearch: () -> Unit,
    onSelectCategory: (SearchCategory) -> Unit,
    onItemClick: (DisplayItem, List<DisplayItem>) -> Unit,
    onToggleLikeTrack: (TrackData) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val offlineIds = remember(ui.offlineIndex) {
        ui.offlineIndex.tracks.map { it.track.trackId }.toSet()
    }

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        // Crisp TUI-bordered Android search bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(palette.surface)
                .border(1.dp, palette.primary.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = palette.primary, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = ui.searchQuery,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = palette.text, fontSize = 14.sp),
                cursorBrush = SolidColor(palette.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onExecuteSearch() }),
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 11.dp),
                decorationBox = { inner ->
                    if (ui.searchQuery.isEmpty()) {
                        Text(
                            text = strings.searchPlaceholder,
                            color = palette.textDim,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                },
            )
            if (ui.searchQuery.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = palette.textDim, modifier = Modifier.size(18.dp))
                }
            }
            IconButton(onClick = onExecuteSearch, modifier = Modifier.size(38.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Search", tint = palette.primary, modifier = Modifier.size(20.dp))
            }
        }

        if (ui.searchResults.isNotEmpty() || ui.searchQuery.isNotBlank()) {
            TuiCategoryBar(
                items = listOf(
                    SearchCategory.ALL to strings.searchAll,
                    SearchCategory.TRACK to strings.searchTracks,
                    SearchCategory.ARTIST to strings.searchArtists,
                    SearchCategory.ALBUM to strings.searchAlbums,
                    SearchCategory.PLAYLIST to strings.searchPlaylists,
                    SearchCategory.SHOW to strings.searchPodcasts,
                    SearchCategory.EPISODE to strings.searchEpisodes,
                    SearchCategory.USER to strings.searchProfiles,
                ),
                selected = ui.searchCategory,
                layoutMode = ui.layoutMode,
                onSelect = onSelectCategory,
            )
        }

        when {
            ui.searchLoading -> TuiLoadingCentered()
            ui.searchResults.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    DeezerBrandHeader(
                        subtitle = if (ui.searchQuery.isBlank()) strings.searchPlaceholder else strings.emptyList,
                    )
                }
            }
            else -> {
                TuiTableHeader(
                    col1 = strings.tabSearch,
                    col2 = "",
                    col3 = "${ui.searchResults.size}",
                    countLabel = "${ui.searchResults.size} results",
                )
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(ui.searchResults) { idx, item ->
                        TuiDisplayItemRow(
                            index = idx,
                            item = item,
                            loader = loader,
                            currentTrackId = currentTrackId,
                            isActuallyPlaying = isActuallyPlaying,
                            favoriteTrackIds = ui.favoriteTrackIds,
                            offlineTrackIds = offlineIds,
                            downloadingIds = ui.downloadingIds,
                            onClick = { onItemClick(item, ui.searchResults) },
                            onToggleLikeTrack = onToggleLikeTrack,
                            onMoreTrack = onMoreTrack,
                        )
                    }
                }
            }
        }
    }
}

// ── FAVORITES TAB ────────────────────────────────────────────────────────────

@Composable
fun FavoritesTabScreen(
    ui: AppUiState,
    strings: AppStrings,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    onSelectCategory: (FavoritesCategory) -> Unit,
    onPlayAllTracks: (List<TrackData>, Boolean) -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onItemClick: (DisplayItem, List<DisplayItem>) -> Unit,
    onToggleLikeTrack: (TrackData) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val offlineIds = remember(ui.offlineIndex) {
        ui.offlineIndex.tracks.map { it.track.trackId }.toSet()
    }
    var filterQuery by remember(ui.favoritesCategory) { mutableStateOf("") }

    val filtered = remember(ui.favoriteItems, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) ui.favoriteItems
        else ui.favoriteItems.filter {
            it.title.lowercase().contains(q) ||
                it.subtitle.lowercase().contains(q) ||
                it.extra.lowercase().contains(q)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        // In Modern mode, sub-categories live in the sidebar — avoid duplicating them here
        if (ui.layoutMode == LayoutMode.CLASSIC) {
            TuiCategoryBar(
                items = listOf(
                    FavoritesCategory.TRACKS to strings.favTracks,
                    FavoritesCategory.RECENT to strings.favRecent,
                    FavoritesCategory.PLAYLISTS to strings.favPlaylists,
                    FavoritesCategory.ALBUMS to strings.favAlbums,
                    FavoritesCategory.ARTISTS to strings.favArtists,
                    FavoritesCategory.FOLLOWING to strings.favFollowing,
                ),
                selected = ui.favoritesCategory,
                layoutMode = ui.layoutMode,
                onSelect = onSelectCategory,
            )
        }

        // Filter + Quick action bar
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
                            text = if (ui.language == AppLanguage.ES) "Filtrar lista..." else "Filter list...",
                            color = palette.textDim,
                            fontSize = 12.sp,
                        )
                    }
                    inner()
                },
            )
            if (filterQuery.isNotEmpty()) {
                IconButton(onClick = { filterQuery = "" }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = palette.textDim, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.width(6.dp))
            if (ui.favoritesCategory == FavoritesCategory.PLAYLISTS) {
                TuiActionChip(
                    label = strings.create,
                    icon = Icons.Default.Add,
                    active = true,
                    onClick = onCreatePlaylistClick,
                )
            } else if (ui.favoritesCategory == FavoritesCategory.TRACKS || ui.favoritesCategory == FavoritesCategory.RECENT) {
                val playable = filtered.mapNotNull { it.track }
                if (playable.isNotEmpty()) {
                    TuiActionChip(
                        label = strings.shuffle,
                        icon = Icons.Default.Shuffle,
                        active = true,
                        onClick = { onPlayAllTracks(playable, true) },
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        if (ui.favoritesLoading) {
            TuiLoadingCentered()
        } else if (filtered.isEmpty()) {
            EmptyCentered(strings.emptyList)
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(filtered) { idx, item ->
                    TuiDisplayItemRow(
                        index = idx,
                        item = item,
                        loader = loader,
                        currentTrackId = currentTrackId,
                        isActuallyPlaying = isActuallyPlaying,
                        favoriteTrackIds = ui.favoriteTrackIds,
                        offlineTrackIds = offlineIds,
                        downloadingIds = ui.downloadingIds,
                        onClick = { onItemClick(item, filtered) },
                        onToggleLikeTrack = onToggleLikeTrack,
                        onMoreTrack = onMoreTrack,
                    )
                }
            }
        }
    }
}

// ── EXPLORE TAB ──────────────────────────────────────────────────────────────

@Composable
fun ExploreTabScreen(
    ui: AppUiState,
    strings: AppStrings,
    loader: CoverArtLoader,
    onSelectCategory: (ExploreCategory) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onPlayMood: (MoodItem) -> Unit,
    onOpenGenre: (GenreData) -> Unit,
    onPlayRadio: (RadioData) -> Unit,
) {
    val palette = LocalDeezerPalette.current

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        if (ui.layoutMode == LayoutMode.CLASSIC) {
            TuiCategoryBar(
                items = listOf(
                    ExploreCategory.DISCOVERY to strings.exploreDiscovery,
                    ExploreCategory.MOODS to strings.exploreMoods,
                    ExploreCategory.CATEGORIES to strings.exploreCategories,
                    ExploreCategory.RADIOS to strings.exploreRadios,
                ),
                selected = ui.exploreCategory,
                layoutMode = ui.layoutMode,
                onSelect = onSelectCategory,
            )
            HorizontalDivider(thickness = 1.dp, color = palette.border)
        }

        if (ui.exploreLoading) {
            TuiLoadingCentered()
            return
        }

        when (ui.exploreCategory) {
            ExploreCategory.DISCOVERY -> {
                if (ui.discoveryAlbums.isEmpty()) {
                    EmptyCentered(strings.emptyList)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(ui.discoveryAlbums) { _, album ->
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
            }

            ExploreCategory.MOODS -> {
                if (ui.moods.isEmpty()) {
                    EmptyCentered(strings.emptyList)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(ui.moods) { _, mood ->
                            TuiEntityRow(
                                title = mood.title,
                                subtitle = "Flow Mix",
                                trailing = "",
                                imageUrl = null,
                                loader = loader,
                                fallbackIcon = Icons.Default.AutoAwesome,
                                trailingIcon = Icons.Default.PlayArrow,
                                onClick = { onPlayMood(mood) },
                            )
                        }
                    }
                }
            }

            ExploreCategory.CATEGORIES -> {
                if (ui.genres.isEmpty()) {
                    EmptyCentered(strings.emptyList)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(ui.genres) { _, genre ->
                            TuiEntityRow(
                                title = genre.name,
                                subtitle = "Charts · Albums · Radios",
                                trailing = "",
                                imageUrl = genre.picture.ifBlank { null },
                                loader = loader,
                                fallbackIcon = Icons.Default.Category,
                                onClick = { onOpenGenre(genre) },
                            )
                        }
                    }
                }
            }

            ExploreCategory.RADIOS -> {
                if (ui.radios.isEmpty()) {
                    EmptyCentered(strings.emptyList)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(ui.radios) { _, radio ->
                            TuiEntityRow(
                                title = radio.title,
                                subtitle = radio.description.ifBlank { "Deezer Radio" },
                                trailing = "",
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
}

// ── DOWNLOADS / OFFLINE TAB ──────────────────────────────────────────────────

@Composable
fun DownloadsTabScreen(
    ui: AppUiState,
    strings: AppStrings,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    onSelectCategory: (DownloadsCategory) -> Unit,
    onPlayTracks: (List<TrackData>, Int) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onToggleLikeTrack: (TrackData) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
    onRemoveOfflineAlbum: (String) -> Unit,
    onRemoveOfflinePlaylist: (String) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val sizeMb = ui.offlineSizeBytes / (1024.0 * 1024.0)

    Column(modifier = Modifier.fillMaxSize().background(palette.background)) {
        if (ui.layoutMode == LayoutMode.CLASSIC) {
            TuiCategoryBar(
                items = listOf(
                    DownloadsCategory.TRACKS to strings.favTracks,
                    DownloadsCategory.ALBUMS to strings.favAlbums,
                    DownloadsCategory.PLAYLISTS to strings.favPlaylists,
                ),
                selected = ui.downloadsCategory,
                layoutMode = ui.layoutMode,
                onSelect = onSelectCategory,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.OfflinePin, contentDescription = null, tint = palette.success, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${ui.offlineIndex.tracks.size} ${strings.tracksCount} · ${String.format("%.1f MB", sizeMb)}",
                color = palette.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (ui.offlineIndex.tracks.isNotEmpty()) {
                TuiActionChip(
                    label = strings.playAll,
                    icon = Icons.Default.PlayArrow,
                    active = true,
                    onClick = { onPlayTracks(ui.offlineIndex.tracks.map { it.track }, 0) },
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        when (ui.downloadsCategory) {
            DownloadsCategory.TRACKS -> {
                val tracks = ui.offlineIndex.tracks.map { it.track }
                if (tracks.isEmpty()) {
                    EmptyCentered(strings.emptyList)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(tracks) { idx, track ->
                            TuiTrackRow(
                                index = idx,
                                track = track,
                                loader = loader,
                                isPlayingThis = track.trackId == currentTrackId,
                                isActuallyPlaying = isActuallyPlaying,
                                isLiked = track.trackId in ui.favoriteTrackIds,
                                isOffline = true,
                                onClick = { onPlayTracks(tracks, idx) },
                                onToggleLike = { onToggleLikeTrack(track) },
                                onMoreClick = { onMoreTrack(track) },
                            )
                        }
                    }
                }
            }

            DownloadsCategory.ALBUMS -> {
                val albums = ui.offlineIndex.albums
                if (albums.isEmpty()) {
                    EmptyCentered(strings.emptyList)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(albums) { _, album ->
                            TuiEntityRow(
                                title = album.title,
                                subtitle = "${album.artist} · ${album.tracks.size} ${strings.tracksCount}",
                                trailing = "",
                                imageUrl = album.coverUrl.ifBlank { null },
                                loader = loader,
                                fallbackIcon = Icons.Default.Album,
                                trailingIcon = Icons.Default.DeleteOutline,
                                onTrailingClick = { onRemoveOfflineAlbum(album.albumId) },
                                onClick = { onOpenAlbum(album.albumId) },
                            )
                        }
                    }
                }
            }

            DownloadsCategory.PLAYLISTS -> {
                val playlists = ui.offlineIndex.playlists
                if (playlists.isEmpty()) {
                    EmptyCentered(strings.emptyList)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(playlists) { _, pl ->
                            TuiEntityRow(
                                title = pl.title,
                                subtitle = "${pl.creator} · ${pl.tracks.size} ${strings.tracksCount}",
                                trailing = "",
                                imageUrl = pl.coverUrl.ifBlank { null },
                                loader = loader,
                                fallbackIcon = Icons.AutoMirrored.Filled.QueueMusic,
                                trailingIcon = Icons.Default.DeleteOutline,
                                onTrailingClick = { onRemoveOfflinePlaylist(pl.playlistId) },
                                onClick = { onOpenPlaylist(pl.playlistId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TuiEntityRow(
    title: String,
    subtitle: String,
    trailing: String = "",
    imageUrl: String? = null,
    loader: CoverArtLoader,
    fallbackIcon: ImageVector = Icons.Default.MusicNote,
    circularImage: Boolean = false,
    trailingIcon: ImageVector = Icons.Default.ChevronRight,
    onTrailingClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TuiArtworkBox(
            url = imageUrl,
            loader = loader,
            contentDescription = title,
            modifier = Modifier.size(46.dp),
            cornerRadius = if (circularImage) 23.dp else 3.dp,
            fallbackIcon = fallbackIcon,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = palette.primary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing.isNotBlank()) {
            Text(
                text = trailing,
                color = palette.textDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
        if (onTrailingClick != null) {
            IconButton(onClick = onTrailingClick, modifier = Modifier.size(36.dp)) {
                Icon(trailingIcon, contentDescription = null, tint = palette.textDim, modifier = Modifier.size(20.dp))
            }
        } else {
            Icon(trailingIcon, contentDescription = null, tint = palette.textDim, modifier = Modifier.size(20.dp))
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.35f))
}

@Composable
fun TuiLoadingCentered() {
    val palette = LocalDeezerPalette.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = palette.primary, strokeWidth = 2.5.dp)
    }
}

@Composable
fun EmptyCentered(message: String) {
    val palette = LocalDeezerPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            color = palette.textDim,
            fontSize = 13.sp,
        )
    }
}
