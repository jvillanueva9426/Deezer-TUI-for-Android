package com.deezertui.android.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deezertui.android.core.*
import com.deezertui.android.player.PlaybackUiState
import com.deezertui.android.ui.*
import com.deezertui.android.ui.i18n.AppStrings
import com.deezertui.android.ui.theme.LocalDeezerPalette
import kotlinx.coroutines.delay

/**
 * Clean Android-friendly Deezer TUI wordmark (adapts to any phone width without overflowing).
 */
@Composable
fun DeezerBrandHeader(
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val palette = LocalDeezerPalette.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Equalizer bars emblem inspired by Deezer + TUI aesthetic
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.height(34.dp),
        ) {
            val heights = listOf(14.dp, 24.dp, 34.dp, 20.dp, 28.dp)
            heights.forEachIndexed { idx, h ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(
                        modifier = Modifier
                            .width(8.dp)
                            .height(5.dp)
                            .background(palette.secondary),
                    )
                    Box(
                        modifier = Modifier
                            .width(8.dp)
                            .height(h - 7.dp)
                            .background(palette.primary),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "deezer",
                color = palette.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = "-tui",
                color = palette.primary,
                fontFamily = FontFamily.Monospace,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = palette.textDim,
                fontSize = 12.sp,
            )
        }
    }
}

/**
 * TUI-inspired crisp bordered panel (`1.dp` border, subtle `4.dp` Android corner radius).
 */
@Composable
fun TuiBorderBox(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailingTitle: String? = null,
    focused: Boolean = false,
    backgroundColor: Color = LocalDeezerPalette.current.surface,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val shape = RoundedCornerShape(4.dp)
    val borderColor = if (focused) palette.primary else palette.border

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (title != null || trailingTitle != null) 8.dp else 0.dp)
                .clip(shape)
                .background(backgroundColor)
                .border(1.dp, borderColor, shape)
                .padding(
                    top = if (title != null || trailingTitle != null) 12.dp else 8.dp,
                    start = 10.dp,
                    end = 10.dp,
                    bottom = 10.dp,
                ),
            content = content,
        )
        if (title != null) {
            Text(
                text = " $title ",
                color = if (focused) palette.primary else palette.textDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .background(backgroundColor),
            )
        }
        if (trailingTitle != null) {
            Text(
                text = " $trailingTitle ",
                color = palette.primary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp)
                    .background(backgroundColor),
            )
        }
    }
}

/**
 * Crisp bordered cover art frame matching `deezer-tui` aesthetic.
 */
@Composable
fun TuiArtworkBox(
    url: String?,
    loader: CoverArtLoader,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    fallbackIcon: ImageVector = Icons.Default.MusicNote,
) {
    val palette = LocalDeezerPalette.current
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(url?.let { loader.getCached(it) }) }

    LaunchedEffect(url) {
        if (url != null && bitmap == null) {
            bitmap = loader.load(url)
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.surfaceElevated)
            .border(1.dp, palette.border, shape),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                tint = palette.primary.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxSize(0.45f),
            )
        }
    }
}

/**
 * Touch-friendly TUI bordered button with 44dp minimum height.
 */
@Composable
fun TuiButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    secondary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val palette = LocalDeezerPalette.current
    val shape = RoundedCornerShape(4.dp)
    val bg = when {
        !enabled -> palette.surface
        danger -> palette.error
        primary -> palette.primary
        secondary -> palette.secondary
        else -> palette.surfaceElevated
    }
    val fg = when {
        !enabled -> palette.textDim
        danger -> Color.White
        primary -> palette.highlightText
        secondary -> palette.flowChipText
        else -> palette.text
    }
    val borderCol = when {
        !enabled -> palette.border
        danger -> palette.error
        primary -> palette.primary
        secondary -> palette.secondary
        else -> palette.border
    }

    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, borderCol, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Compact TUI pill chip with icon + text (zero PC keyboard letters).
 */
@Composable
fun TuiActionChip(
    label: String,
    icon: ImageVector,
    active: Boolean = false,
    accentFill: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalDeezerPalette.current
    val shape = RoundedCornerShape(4.dp)
    val bg = when {
        accentFill -> palette.secondary
        active -> palette.primary.copy(alpha = 0.2f)
        else -> palette.surfaceElevated
    }
    val fg = when {
        accentFill -> palette.flowChipText
        active -> palette.primary
        else -> palette.text
    }
    val borderCol = when {
        accentFill -> palette.secondary
        active -> palette.primary
        else -> palette.border
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, borderCol, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        if (label.isNotEmpty()) {
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontWeight = if (active || accentFill) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

/**
 * Android-adapted Top Header preserving `deezer-tui` Modern & Classic styles without PC keys:
 * - Detail screen: ← Back arrow + destination title + EQ & Settings icons
 * - Modern mode: ☰ menu icon (opens TUI sidebar drawer) + `◆ Section › Sub` + Queue/EQ/Settings icons
 * - Classic mode: `deezer-tui` brand + horizontal tabs `Search │ Favorites │ Explore │ Offline`
 */
@Composable
fun TuiTopHeader(
    ui: AppUiState,
    strings: AppStrings,
    backDestination: String?,
    showMenuButton: Boolean,
    onBack: () -> Unit,
    onToggleSidebar: () -> Unit,
    onSelectTab: (MainTab) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalDeezerPalette.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        if (backDestination != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.text)
                }
                Text(
                    text = backDestination,
                    color = palette.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onOpenEqualizer) {
                    Icon(
                        Icons.Default.Equalizer,
                        contentDescription = "EQ",
                        tint = if (ui.eqSettings.enabled) palette.primary else palette.textDim,
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = strings.settingsTitle, tint = palette.textDim)
                }
            }
        } else if (ui.layoutMode == LayoutMode.CLASSIC) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "◆ ",
                    color = palette.primary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "deezer-tui",
                    color = palette.text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onOpenQueue, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = palette.textDim, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onOpenEqualizer, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Default.Equalizer,
                        contentDescription = "EQ",
                        tint = if (ui.eqSettings.enabled) palette.primary else palette.textDim,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = strings.settingsTitle, tint = palette.textDim, modifier = Modifier.size(20.dp))
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tabs = listOf(
                    MainTab.SEARCH to strings.tabSearch,
                    MainTab.FAVORITES to strings.tabFavorites,
                    MainTab.EXPLORE to strings.tabExplore,
                    MainTab.DOWNLOADS to strings.tabDownloads,
                )
                tabs.forEachIndexed { i, (tab, label) ->
                    if (i > 0) {
                        Text(
                            text = "  │  ",
                            color = palette.border,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                        )
                    }
                    val active = tab == ui.activeTab
                    Text(
                        text = label,
                        color = if (active) palette.primary else palette.textDim,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        textDecoration = if (active) TextDecoration.Underline else TextDecoration.None,
                        modifier = Modifier
                            .clickable { onSelectTab(tab) }
                            .padding(vertical = 4.dp),
                    )
                }
            }
        } else {
            // Modern mode breadcrumb bar (touch-native Android)
            val sectionName = when (ui.activeTab) {
                MainTab.SEARCH -> strings.tabSearch
                MainTab.FAVORITES -> strings.tabFavorites
                MainTab.EXPLORE -> strings.tabExplore
                MainTab.DOWNLOADS -> strings.tabDownloads
            }
            val subName = when (ui.activeTab) {
                MainTab.SEARCH -> null
                MainTab.FAVORITES -> when (ui.favoritesCategory) {
                    FavoritesCategory.RECENT -> strings.favRecent
                    FavoritesCategory.TRACKS -> strings.favTracks
                    FavoritesCategory.ARTISTS -> strings.favArtists
                    FavoritesCategory.ALBUMS -> strings.favAlbums
                    FavoritesCategory.PLAYLISTS -> strings.favPlaylists
                    FavoritesCategory.FOLLOWING -> strings.favFollowing
                }
                MainTab.EXPLORE -> when (ui.exploreCategory) {
                    ExploreCategory.DISCOVERY -> strings.exploreDiscovery
                    ExploreCategory.MOODS -> strings.exploreMoods
                    ExploreCategory.CATEGORIES -> strings.exploreCategories
                    ExploreCategory.RADIOS -> strings.exploreRadios
                }
                MainTab.DOWNLOADS -> when (ui.downloadsCategory) {
                    DownloadsCategory.TRACKS -> strings.favTracks
                    DownloadsCategory.ALBUMS -> strings.favAlbums
                    DownloadsCategory.PLAYLISTS -> strings.favPlaylists
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showMenuButton) {
                    IconButton(onClick = onToggleSidebar) {
                        Icon(Icons.Default.Menu, contentDescription = "Menu", tint = palette.text)
                    }
                } else {
                    Spacer(Modifier.width(10.dp))
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = showMenuButton, onClick = onToggleSidebar),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "◆ ",
                        color = palette.primary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = sectionName,
                        color = palette.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (subName != null) {
                        Text(
                            text = " › $subName",
                            color = palette.primary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onOpenQueue, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = palette.textDim, modifier = Modifier.size(21.dp))
                }
                IconButton(onClick = onOpenEqualizer, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Default.Equalizer,
                        contentDescription = "EQ",
                        tint = if (ui.eqSettings.enabled) palette.primary else palette.textDim,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = strings.settingsTitle, tint = palette.textDim, modifier = Modifier.size(21.dp))
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)
    }
}

/**
 * Horizontal category bar: crisp TUI rectangular chips with comfortable touch padding.
 */
@Composable
fun <T> TuiCategoryBar(
    items: List<Pair<T, String>>,
    selected: T,
    layoutMode: LayoutMode,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalDeezerPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(if (layoutMode == LayoutMode.MODERN) 6.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (value, label) ->
            val isSelected = value == selected
            if (layoutMode == LayoutMode.MODERN) {
                val shape = RoundedCornerShape(4.dp)
                Text(
                    text = label,
                    color = if (isSelected) palette.highlightText else palette.textDim,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .clip(shape)
                        .background(if (isSelected) palette.primary else palette.surface)
                        .border(1.dp, if (isSelected) palette.primary else palette.border, shape)
                        .clickable { onSelect(value) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            } else {
                Text(
                    text = label,
                    color = if (isSelected) palette.primary else palette.textDim,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    textDecoration = if (isSelected) TextDecoration.Underline else TextDecoration.None,
                    modifier = Modifier
                        .clickable { onSelect(value) }
                        .padding(vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * Iconic pulsing braille animation from `deezer-tui/src/ui/common.rs`.
 */
private val PULSE_FRAMES = listOf("⣀", "⣦", "⣿", "⣾", "⣴", "⣠", "⣀", "⣴", "⣿", "⣷", "⣦", "⣄")

@Composable
fun rememberPulseFrame(isPlaying: Boolean): String {
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (true) {
            delay(100L)
            frame = (frame + 1) % PULSE_FRAMES.size
        }
    }
    return if (isPlaying) PULSE_FRAMES[frame] else "⏸"
}

/**
 * Compact TUI section count + column strip.
 */
@Composable
fun TuiTableHeader(
    col1: String,
    col2: String,
    col3: String = "",
    countLabel: String? = null,
) {
    val palette = LocalDeezerPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface.copy(alpha = 0.6f))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = countLabel ?: "$col1 · $col2",
            color = palette.textDim,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        if (col3.isNotEmpty()) {
            Text(
                text = col3,
                color = palette.textDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
        }
    }
    HorizontalDivider(thickness = 1.dp, color = palette.border.copy(alpha = 0.6f))
}

/**
 * Android-adapted `deezer-tui` Track Row:
 * - Preserves `deezer-tui`'s exact color language: active row highlighted in `primary`,
 *   artist colored in `primary`, pulsing braille bars `⣀⣦⣿`, crisp `1.dp` artwork thumbnail,
 *   monospace track # and duration, plus comfortable Android touch targets for heart & menu!
 */
@Composable
fun TuiTrackRow(
    index: Int,
    track: TrackData,
    loader: CoverArtLoader,
    isPlayingThis: Boolean,
    isActuallyPlaying: Boolean,
    isLiked: Boolean,
    isOffline: Boolean,
    isDownloading: Boolean = false,
    showCover: Boolean = true,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onMoreClick: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val pulseGlyph = if (isPlayingThis) rememberPulseFrame(isActuallyPlaying) else null

    val rowBg = if (isPlayingThis) palette.primary else Color.Transparent
    val titleColor = if (isPlayingThis) palette.highlightText else palette.text
    val artistColor = if (isPlayingThis) palette.highlightText.copy(alpha = 0.92f) else palette.primary
    val dimColor = if (isPlayingThis) palette.highlightText.copy(alpha = 0.8f) else palette.textDim

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left indicator: pulsing braille when active, or monospace track #
        Box(
            modifier = Modifier.width(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (pulseGlyph != null) {
                Text(
                    text = pulseGlyph,
                    color = titleColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            } else {
                Text(
                    text = (index + 1).toString(),
                    color = dimColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
            }
        }

        if (showCover) {
            TuiArtworkBox(
                url = track.coverUrl(264),
                loader = loader,
                contentDescription = track.title,
                modifier = Modifier.size(42.dp),
                cornerRadius = 3.dp,
            )
            Spacer(Modifier.width(10.dp))
        } else {
            Spacer(Modifier.width(4.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isOffline) {
                    Text(
                        text = "↓ ",
                        color = if (isPlayingThis) titleColor else palette.success,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                } else if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp).padding(end = 4.dp),
                        strokeWidth = 1.5.dp,
                        color = titleColor,
                    )
                }
                Text(
                    text = track.title,
                    color = titleColor,
                    fontSize = 14.sp,
                    fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(1.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.artist,
                    color = artistColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (track.album.isNotEmpty() && showCover) {
                    Text(
                        text = " · ${track.album}",
                        color = dimColor,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.width(6.dp))
        Text(
            text = formatDuration(track.durationSecs),
            color = dimColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
        )

        IconButton(onClick = onToggleLike, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = "Like",
                tint = if (isPlayingThis) titleColor else if (isLiked) palette.heart else palette.textDim,
                modifier = Modifier.size(19.dp),
            )
        }

        IconButton(onClick = onMoreClick, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Options",
                tint = dimColor,
                modifier = Modifier.size(19.dp),
            )
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.35f))
}

/**
 * Unified Android-TUI row for Search / Favorites / Genre lists.
 */
@Composable
fun TuiDisplayItemRow(
    index: Int,
    item: DisplayItem,
    loader: CoverArtLoader,
    currentTrackId: String?,
    isActuallyPlaying: Boolean,
    favoriteTrackIds: Set<String>,
    offlineTrackIds: Set<String>,
    downloadingIds: Set<String>,
    onClick: () -> Unit,
    onToggleLikeTrack: (TrackData) -> Unit,
    onMoreTrack: (TrackData) -> Unit,
) {
    val track = item.track
    if (track != null && (item.kind == ItemKind.TRACK || item.kind == ItemKind.EPISODE)) {
        TuiTrackRow(
            index = index,
            track = track,
            loader = loader,
            isPlayingThis = track.trackId == currentTrackId,
            isActuallyPlaying = isActuallyPlaying,
            isLiked = track.trackId in favoriteTrackIds,
            isOffline = track.trackId in offlineTrackIds,
            isDownloading = track.trackId in downloadingIds,
            onClick = onClick,
            onToggleLike = { onToggleLikeTrack(track) },
            onMoreClick = { onMoreTrack(track) },
        )
        return
    }

    val palette = LocalDeezerPalette.current
    val icon = when (item.kind) {
        ItemKind.ARTIST -> Icons.Default.Person
        ItemKind.ALBUM -> Icons.Default.Album
        ItemKind.PLAYLIST -> Icons.AutoMirrored.Filled.QueueMusic
        ItemKind.PODCAST -> Icons.Default.Podcasts
        ItemKind.PROFILE -> Icons.Default.AccountCircle
        else -> Icons.Default.MusicNote
    }
    val badge = when (item.kind) {
        ItemKind.ARTIST -> "ARTIST"
        ItemKind.ALBUM -> "ALBUM"
        ItemKind.PLAYLIST -> "PLAYLIST"
        ItemKind.PODCAST -> "PODCAST"
        ItemKind.PROFILE -> "PROFILE"
        else -> ""
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TuiArtworkBox(
            url = item.imageUrl,
            loader = loader,
            contentDescription = item.title,
            modifier = Modifier.size(44.dp),
            cornerRadius = if (item.kind == ItemKind.ARTIST || item.kind == ItemKind.PROFILE) 22.dp else 3.dp,
            fallbackIcon = icon,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                color = palette.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badge.isNotEmpty()) {
                    Text(
                        text = "[$badge]",
                        color = palette.primary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = listOf(item.subtitle, item.extra, item.durationOrCount)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    color = palette.textDim,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textDim, modifier = Modifier.size(20.dp))
    }
    HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.35f))
}

/**
 * Android-adapted `deezer-tui` Bottom Player Bar:
 * - Row 1: Cover thumbnail + Track title & Artist (in primary) + `[FLAC]` badge + Heart button
 * - Row 2: Signature `deezer-tui` full-width rectangular seekable gauge (`0:24 / 4:42`)
 * - Row 3: Real Android touch media controls (Shuffle, Prev, Play/Pause, Next, Repeat) + Mix & Flow chips!
 * - Zero PC keyboard shortcut letters!
 */
@Composable
fun TuiPlayerBar(
    playback: PlaybackUiState,
    strings: AppStrings,
    loader: CoverArtLoader,
    isLiked: Boolean,
    statusNotification: String?,
    onOpenNowPlaying: () -> Unit,
    onToggleLike: () -> Unit,
    onSeek: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onStartMix: () -> Unit,
    onStartFlow: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val track = playback.currentTrack

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface)
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 1.dp, color = palette.border)

            // Row 1: Track info + quality tag + like
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = track != null, onClick = onOpenNowPlaying)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (track != null) {
                    TuiArtworkBox(
                        url = track.coverUrl(264),
                        loader = loader,
                        contentDescription = track.title,
                        modifier = Modifier.size(36.dp),
                        cornerRadius = 3.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = palette.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = track.artist,
                                color = palette.primary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            val qTag = when {
                                playback.isOfflinePlayback -> " · [OFFLINE]"
                                playback.activeQuality != null -> " · [${playback.activeQuality.badge}]"
                                else -> ""
                            }
                            if (qTag.isNotEmpty()) {
                                Text(
                                    text = qTag,
                                    color = if (playback.isOfflinePlayback) palette.success else palette.textDim,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                )
                            }
                        }
                    }
                    IconButton(onClick = onToggleLike, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = "Like",
                            tint = if (isLiked) palette.heart else palette.textDim,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = palette.textDim,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (strings.tabSearch == "Buscar") "Sin pista en reproducción" else "No track playing",
                        color = palette.textDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Row 2: Signature `deezer-tui` rectangular seekable progress gauge
            var barWidthPx by remember { mutableIntStateOf(1) }
            val durationMs = playback.durationMs.coerceAtLeast(1L)
            val ratio = (playback.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            val timeLabel = "${formatDuration(playback.positionMs / 1000L)} / ${formatDuration(durationMs / 1000L)}"

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(palette.progressBg)
                    .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
                    .pointerInput(durationMs, track?.trackId) {
                        detectTapGestures { offset ->
                            if (track != null) {
                                val target = ((offset.x / barWidthPx).coerceIn(0f, 1f) * durationMs).toLong()
                                onSeek(target)
                            }
                        }
                    }
                    .pointerInput(durationMs, track?.trackId) {
                        detectHorizontalDragGestures { change, _ ->
                            if (track != null) {
                                val target = ((change.position.x / barWidthPx).coerceIn(0f, 1f) * durationMs).toLong()
                                onSeek(target)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .fillMaxWidth(ratio)
                        .background(palette.primary),
                )
                Text(
                    text = timeLabel,
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Row 3: Native Android touch transport bar + Mix & Flow chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onToggleShuffle, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (playback.shuffleEnabled) palette.primary else palette.textDim,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onPrev, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = palette.text, modifier = Modifier.size(24.dp))
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.primary)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    if (playback.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.highlightText,
                        )
                    } else {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = palette.highlightText,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = palette.text, modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = onCycleRepeat, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (playback.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repeat",
                        tint = if (playback.repeatMode != RepeatMode.OFF) palette.primary else palette.textDim,
                        modifier = Modifier.size(19.dp),
                    )
                }

                Spacer(Modifier.weight(1f))

                TuiActionChip(
                    label = "Mix",
                    icon = Icons.Default.AutoAwesome,
                    onClick = onStartMix,
                )
                Spacer(Modifier.width(6.dp))
                TuiActionChip(
                    label = "Flow",
                    icon = Icons.Default.Waves,
                    accentFill = true,
                    onClick = onStartFlow,
                )
            }
        }

        // Right-aligned transient status badge sitting on top border (deezer-tui signature!)
        if (!statusNotification.isNullOrBlank()) {
            Text(
                text = " $statusNotification ",
                color = palette.highlightText,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .background(palette.primary)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * Reusable TUI Sidebar navigation content (used BOTH as a drawer on phones AND
 * as a permanently docked panel on tablets / landscape screens!).
 */
@Composable
fun TuiSidebarPanel(
    ui: AppUiState,
    playback: PlaybackUiState,
    strings: AppStrings,
    loader: CoverArtLoader,
    isDrawer: Boolean,
    onClose: () -> Unit,
    onSelectSearch: () -> Unit,
    onSelectFavorites: (FavoritesCategory) -> Unit,
    onSelectExplore: (ExploreCategory) -> Unit,
    onSelectDownloads: (DownloadsCategory) -> Unit,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalDeezerPalette.current

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(248.dp)
            .background(palette.surface)
            .then(if (isDrawer) Modifier.border(1.dp, palette.primary).statusBarsPadding().navigationBarsPadding() else Modifier),
    ) {
        // Brand header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "◆ ",
                color = palette.primary,
                fontFamily = FontFamily.Monospace,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "deezer-tui",
                color = palette.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (isDrawer) {
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = palette.textDim, modifier = Modifier.size(18.dp))
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
        ) {
            SidebarNavRow(
                label = strings.tabSearch,
                icon = Icons.Default.Search,
                active = ui.activeTab == MainTab.SEARCH,
                onClick = { onSelectSearch(); if (isDrawer) onClose() },
            )

            SidebarSectionHeader(if (ui.language == AppLanguage.ES) "BIBLIOTECA" else "LIBRARY")
            listOf(
                Triple(FavoritesCategory.RECENT, strings.favRecent, Icons.Default.History),
                Triple(FavoritesCategory.TRACKS, strings.favTracks, Icons.Default.Favorite),
                Triple(FavoritesCategory.ARTISTS, strings.favArtists, Icons.Default.Person),
                Triple(FavoritesCategory.ALBUMS, strings.favAlbums, Icons.Default.Album),
                Triple(FavoritesCategory.PLAYLISTS, strings.favPlaylists, Icons.AutoMirrored.Filled.QueueMusic),
                Triple(FavoritesCategory.FOLLOWING, strings.favFollowing, Icons.Default.Groups),
            ).forEach { (cat, label, icon) ->
                SidebarNavRow(
                    label = label,
                    icon = icon,
                    active = ui.activeTab == MainTab.FAVORITES && ui.favoritesCategory == cat,
                    onClick = { onSelectFavorites(cat); if (isDrawer) onClose() },
                )
            }

            SidebarSectionHeader(if (ui.language == AppLanguage.ES) "EXPLORAR" else "EXPLORE")
            listOf(
                Triple(ExploreCategory.DISCOVERY, strings.exploreDiscovery, Icons.Default.NewReleases),
                Triple(ExploreCategory.MOODS, strings.exploreMoods, Icons.Default.AutoAwesome),
                Triple(ExploreCategory.CATEGORIES, strings.exploreCategories, Icons.Default.Category),
                Triple(ExploreCategory.RADIOS, strings.exploreRadios, Icons.Default.Radio),
            ).forEach { (cat, label, icon) ->
                SidebarNavRow(
                    label = label,
                    icon = icon,
                    active = ui.activeTab == MainTab.EXPLORE && ui.exploreCategory == cat,
                    onClick = { onSelectExplore(cat); if (isDrawer) onClose() },
                )
            }

            SidebarSectionHeader("OFFLINE")
            listOf(
                Triple(DownloadsCategory.TRACKS, strings.favTracks, Icons.Default.DownloadDone),
                Triple(DownloadsCategory.ALBUMS, strings.favAlbums, Icons.Default.Album),
                Triple(DownloadsCategory.PLAYLISTS, strings.favPlaylists, Icons.AutoMirrored.Filled.QueueMusic),
            ).forEach { (cat, label, icon) ->
                SidebarNavRow(
                    label = label,
                    icon = icon,
                    active = ui.activeTab == MainTab.DOWNLOADS && ui.downloadsCategory == cat,
                    onClick = { onSelectDownloads(cat); if (isDrawer) onClose() },
                )
            }
        }

        // Now Playing cover card at bottom of sidebar (exact `sidebar.rs` touch)
        val track = playback.currentTrack
        if (track != null) {
            HorizontalDivider(thickness = 1.dp, color = palette.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (isDrawer) onClose()
                        onOpenNowPlaying()
                    }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TuiArtworkBox(
                    url = track.coverUrl(264),
                    loader = loader,
                    contentDescription = track.title,
                    modifier = Modifier.size(52.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = palette.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        color = palette.primary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun TuiSidebarDrawer(
    ui: AppUiState,
    playback: PlaybackUiState,
    strings: AppStrings,
    loader: CoverArtLoader,
    onClose: () -> Unit,
    onSelectSearch: () -> Unit,
    onSelectFavorites: (FavoritesCategory) -> Unit,
    onSelectExplore: (ExploreCategory) -> Unit,
    onSelectDownloads: (DownloadsCategory) -> Unit,
    onOpenNowPlaying: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(onClick = onClose),
        )
        TuiSidebarPanel(
            ui = ui,
            playback = playback,
            strings = strings,
            loader = loader,
            isDrawer = true,
            onClose = onClose,
            onSelectSearch = onSelectSearch,
            onSelectFavorites = onSelectFavorites,
            onSelectExplore = onSelectExplore,
            onSelectDownloads = onSelectDownloads,
            onOpenNowPlaying = onOpenNowPlaying,
        )
    }
}

@Composable
private fun SidebarSectionHeader(title: String) {
    val palette = LocalDeezerPalette.current
    Text(
        text = title,
        color = palette.textDim,
        fontFamily = FontFamily.Monospace,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp, start = 14.dp),
    )
}

@Composable
private fun SidebarNavRow(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (active) palette.primary.copy(alpha = 0.15f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(18.dp)
                .background(if (active) palette.primary else Color.Transparent),
        )
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) palette.primary else palette.textDim,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = if (active) palette.primary else palette.text,
            fontSize = 14.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        )
    }
}
