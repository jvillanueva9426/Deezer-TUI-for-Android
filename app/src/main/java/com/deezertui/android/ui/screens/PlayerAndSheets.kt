package com.deezertui.android.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.deezertui.android.BuildConfig
import com.deezertui.android.core.*
import java.io.File
import com.deezertui.android.player.PlaybackUiState
import com.deezertui.android.player.TenBandEqAudioProcessor
import com.deezertui.android.ui.AppUiState
import com.deezertui.android.ui.AuthState
import com.deezertui.android.ui.components.*
import com.deezertui.android.ui.i18n.AppStrings
import com.deezertui.android.ui.theme.LocalDeezerPalette
import kotlin.math.roundToInt

private fun copyToClipboard(
    context: Context,
    label: String,
    text: String,
    sensitive: Boolean = false,
) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, text)
    if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)
}

/**
 * Crisp TUI-bordered centered modal container with Android touch close button.
 */
@Composable
fun TuiCenteredModal(
    title: String,
    trailingTitle: String? = null,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalDeezerPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onDismiss)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        TuiBorderBox(
            title = title,
            trailingTitle = trailingTitle,
            focused = true,
            backgroundColor = palette.surface,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .clickable(enabled = false) {},
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

// ── NOW PLAYING MODAL (Android-Adapted `deezer-tui` Player Overlay) ──────────

@Composable
fun NowPlayingFullScreen(
    playback: PlaybackUiState,
    loader: CoverArtLoader,
    isLiked: Boolean,
    isOffline: Boolean,
    isDownloading: Boolean,
    onDismiss: () -> Unit,
    onSeek: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onStartMix: () -> Unit,
    onDownloadOrRemove: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenQueue: () -> Unit,
) {
    val track = playback.currentTrack ?: return
    val palette = LocalDeezerPalette.current
    var barWidthPx by remember { mutableIntStateOf(1) }
    val durationMs = playback.durationMs.coerceAtLeast(1L)
    val ratio = (playback.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val qTag = when {
        playback.isOfflinePlayback -> "OFFLINE"
        playback.activeQuality != null -> playback.activeQuality.badge
        else -> "DEEZER"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close", tint = palette.text, modifier = Modifier.size(28.dp))
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = "[$qTag]",
                        color = if (playback.isOfflinePlayback) palette.success else palette.primary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                            .background(palette.surface)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                IconButton(onClick = onOpenQueue) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = palette.text)
                }
            }

            Spacer(Modifier.weight(0.4f))

            TuiArtworkBox(
                url = track.coverUrl(1000),
                loader = loader,
                contentDescription = track.title,
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .widthIn(max = 320.dp)
                    .aspectRatio(1f),
                cornerRadius = 6.dp,
            )

            Spacer(Modifier.weight(0.4f))

            // Track info
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = track.title,
                    color = palette.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = track.artist,
                    color = palette.primary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = !track.artistId.isNullOrBlank()) {
                        track.artistId?.let(onOpenArtist)
                    },
                )
                if (track.album.isNotBlank()) {
                    Text(
                        text = track.album,
                        color = palette.textDim,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = !track.albumId.isNullOrBlank()) {
                            track.albumId?.let(onOpenAlbum)
                        },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Signature `deezer-tui` rectangular seekable gauge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(palette.progressBg)
                    .border(1.dp, palette.border, RoundedCornerShape(3.dp))
                    .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
                    .pointerInput(durationMs, track.trackId) {
                        detectTapGestures { offset ->
                            val target = ((offset.x / barWidthPx).coerceIn(0f, 1f) * durationMs).toLong()
                            onSeek(target)
                        }
                    }
                    .pointerInput(durationMs, track.trackId) {
                        detectHorizontalDragGestures { change, _ ->
                            val target = ((change.position.x / barWidthPx).coerceIn(0f, 1f) * durationMs).toLong()
                            onSeek(target)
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
                    text = "${formatDuration(playback.positionMs / 1000L)} / ${formatDuration(durationMs / 1000L)}",
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Spacer(Modifier.height(18.dp))

            // Native Android transport buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onToggleShuffle, modifier = Modifier.size(44.dp)) {
                    Icon(
                        Icons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (playback.shuffleEnabled) palette.primary else palette.textDim,
                    )
                }
                IconButton(onClick = onPrevious, modifier = Modifier.size(50.dp)) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = palette.text, modifier = Modifier.size(34.dp))
                }
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.primary)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    if (playback.isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = palette.highlightText)
                    } else {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = palette.highlightText,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(50.dp)) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = palette.text, modifier = Modifier.size(34.dp))
                }
                IconButton(onClick = onCycleRepeat, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = if (playback.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repeat",
                        tint = if (playback.repeatMode != RepeatMode.OFF) palette.primary else palette.textDim,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(thickness = 1.dp, color = palette.border)
            Spacer(Modifier.height(10.dp))

            // Quick Actions row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                IconButton(onClick = onToggleLike) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Like",
                        tint = if (isLiked) palette.heart else palette.textDim,
                    )
                }
                IconButton(onClick = onStartMix) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "Mix", tint = palette.textDim)
                }
                IconButton(onClick = onDownloadOrRemove, enabled = !isDownloading) {
                    if (isDownloading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.primary)
                    } else {
                        Icon(
                            imageVector = if (isOffline) Icons.Default.DownloadDone else Icons.Default.Download,
                            contentDescription = "Offline",
                            tint = if (isOffline) palette.success else palette.textDim,
                        )
                    }
                }
                IconButton(onClick = onAddToPlaylist) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add to playlist", tint = palette.textDim)
                }
                IconButton(onClick = onOpenEqualizer) {
                    Icon(Icons.Default.Equalizer, contentDescription = "Equalizer", tint = palette.textDim)
                }
            }
        }
    }
}

// ── QUEUE MODAL ──────────────────────────────────────────────────────────────

@Composable
fun QueueBottomSheet(
    playback: PlaybackUiState,
    strings: AppStrings,
    loader: CoverArtLoader,
    onDismiss: () -> Unit,
    onJumpTo: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    TuiCenteredModal(
        title = "${strings.queueTitle} (${playback.queue.size})",
        onDismiss = onDismiss,
    ) {
        if (playback.queue.isEmpty()) {
            Text(
                text = strings.queueEmpty,
                color = palette.textDim,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 28.dp).align(Alignment.CenterHorizontally),
            )
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(playback.queue) { idx, track ->
                    val active = idx == playback.queueIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (active) palette.primary else Color.Transparent)
                            .clickable { onJumpTo(idx) }
                            .padding(horizontal = 6.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
                                color = if (active) palette.highlightText else palette.text,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                color = if (active) palette.highlightText.copy(alpha = 0.85f) else palette.primary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onRemove(idx) }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Remove",
                                tint = if (active) palette.highlightText else palette.textDim,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.border)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (playback.queue.isNotEmpty()) {
                TuiButton(label = strings.clearQueue, icon = Icons.Default.DeleteSweep, onClick = onClear, modifier = Modifier.weight(1f))
            }
            TuiButton(label = strings.cancel, onClick = onDismiss, modifier = Modifier.weight(1f))
        }
    }
}

// ── TOUCH-DRAGGABLE 10-BAND SEGMENTED TUI GRAPHIC EQUALIZER ──────────────────

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun EqualizerBottomSheet(
    eq: EqSettings,
    strings: AppStrings,
    onUpdate: (EqSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val labels = listOf("Pre") + TenBandEqAudioProcessor.FREQUENCY_LABELS
    val values = listOf(eq.preamp) + List(10) { i -> eq.gains.getOrElse(i) { 0f } }

    fun setColumnValue(col: Int, db: Float) {
        val snapped = db.roundToInt().coerceIn(-12, 12).toFloat()
        if (col == 0) {
            onUpdate(eq.withPreamp(snapped))
        } else {
            onUpdate(eq.withBandGain(col - 1, snapped))
        }
    }

    TuiCenteredModal(
        title = strings.eqTitle,
        trailingTitle = if (eq.enabled) "ON" else "OFF",
        onDismiss = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = strings.eqEnable,
                color = palette.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = eq.enabled,
                onCheckedChange = { onUpdate(eq.copy(enabled = it)) },
            )
        }

        Spacer(Modifier.height(8.dp))

        // Preset chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EqPreset.SELECTABLE.forEach { preset ->
                val isSelected = eq.preset == preset
                val shape = RoundedCornerShape(4.dp)
                Text(
                    text = preset.label,
                    color = if (isSelected) palette.highlightText else palette.textDim,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .clip(shape)
                        .background(if (isSelected) palette.primary else palette.background)
                        .border(1.dp, if (isSelected) palette.primary else palette.border, shape)
                        .clickable { onUpdate(eq.withPreset(preset)) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Touch-draggable vertical segmented block bars (exact deezer-tui look, native touch feel!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(palette.background)
                .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left dB scale
            Column(
                modifier = Modifier.height(176.dp).padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text("+12", color = palette.textDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text("  0", color = palette.textDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text("-12", color = palette.textDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }

            for (col in 0 until 11) {
                val gain = values[col]
                var barHeightPx by remember { mutableIntStateOf(1) }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(34.dp),
                ) {
                    // Interactive vertical segmented bar (drag or tap directly on the bar!)
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(160.dp)
                            .background(palette.surface)
                            .border(1.dp, palette.border)
                            .onSizeChanged { barHeightPx = it.height.coerceAtLeast(1) }
                            .pointerInput(col, eq) {
                                detectTapGestures { offset ->
                                    val frac = 1f - (offset.y / barHeightPx).coerceIn(0f, 1f)
                                    setColumnValue(col, frac * 24f - 12f)
                                }
                            }
                            .pointerInput(col, eq) {
                                detectVerticalDragGestures { change, _ ->
                                    change.consume()
                                    val frac = 1f - (change.position.y / barHeightPx).coerceIn(0f, 1f)
                                    setColumnValue(col, frac * 24f - 12f)
                                }
                            },
                    ) {
                        // 0 dB center hairline
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(palette.border),
                        )

                        // Segmented TUI blocks radiating from 0 dB centerline
                        val norm = (gain / 12f).coerceIn(-1f, 1f)
                        val barColor = if (eq.enabled) {
                            if (col == 0) palette.secondary else palette.primary
                        } else {
                            palette.textDim.copy(alpha = 0.45f)
                        }

                        if (norm > 0f) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .fillMaxHeight(0.5f),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(norm)
                                        .padding(horizontal = 2.dp, vertical = 1.dp)
                                        .background(barColor),
                                )
                            }
                        } else if (norm < 0f) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .fillMaxHeight(0.5f),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(-norm)
                                        .padding(horizontal = 2.dp, vertical = 1.dp)
                                        .background(barColor),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = labels[col],
                        color = if (col == 0) palette.secondary else palette.text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val gi = gain.roundToInt()
                    Text(
                        text = if (gi > 0) "+$gi" else "$gi",
                        color = palette.textDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    )
                }

                // Divider between Preamp and 31Hz..16kHz bands
                if (col == 0) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .width(1.dp)
                            .height(176.dp)
                            .background(palette.border),
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TuiButton(
                label = "Reset",
                icon = Icons.Default.Refresh,
                onClick = { onUpdate(EqSettings(enabled = eq.enabled)) },
                modifier = Modifier.weight(1f),
            )
            TuiButton(
                label = strings.save,
                icon = Icons.Default.Check,
                primary = true,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ── TRACK CONTEXT MENU MODAL ─────────────────────────────────────────────────

@Composable
fun TrackContextBottomSheet(
    track: TrackData,
    strings: AppStrings,
    loader: CoverArtLoader,
    isLiked: Boolean,
    isOffline: Boolean,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onGoToAlbum: () -> Unit,
    onGoToArtist: () -> Unit,
    onStartMix: () -> Unit,
    onDownloadOrRemove: () -> Unit,
    onDislike: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    TuiCenteredModal(
        title = track.title,
        onDismiss = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuiArtworkBox(url = track.coverUrl(264), loader = loader, contentDescription = track.title, modifier = Modifier.size(44.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(track.title, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = palette.primary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)

        TuiMenuRow(strings.actionPlayNext, Icons.Default.QueuePlayNext) { onDismiss(); onPlayNext() }
        TuiMenuRow(strings.actionAddQueue, Icons.AutoMirrored.Filled.QueueMusic) { onDismiss(); onAddToQueue() }
        TuiMenuRow(
            if (isLiked) strings.actionUnlike else strings.actionLike,
            if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
        ) { onDismiss(); onToggleLike() }
        TuiMenuRow(strings.actionAddToPlaylist, Icons.AutoMirrored.Filled.PlaylistAdd) { onAddToPlaylist() }
        if (onRemoveFromPlaylist != null) {
            TuiMenuRow(strings.actionRemoveFromPlaylist, Icons.Default.PlaylistRemove) { onDismiss(); onRemoveFromPlaylist() }
        }
        if (!track.albumId.isNullOrBlank()) {
            TuiMenuRow(strings.actionGoToAlbum, Icons.Default.Album) { onDismiss(); onGoToAlbum() }
        }
        if (!track.artistId.isNullOrBlank()) {
            TuiMenuRow(strings.actionGoToArtist, Icons.Default.Person) { onDismiss(); onGoToArtist() }
        }
        TuiMenuRow(strings.actionTrackMix, Icons.Default.AutoAwesome) { onDismiss(); onStartMix() }
        TuiMenuRow(
            if (isOffline) strings.actionRemoveOffline else strings.actionDownloadOffline,
            if (isOffline) Icons.Default.DeleteOutline else Icons.Default.Download,
        ) { onDismiss(); onDownloadOrRemove() }
        TuiMenuRow(strings.actionDislike, Icons.Default.ThumbDownOffAlt) { onDismiss(); onDislike() }
    }
}

@Composable
private fun TuiMenuRow(
    label: String,
    icon: ImageVector? = null,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (highlighted) palette.primary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) palette.highlightText else palette.textDim,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = label,
            color = if (highlighted) palette.highlightText else palette.text,
            fontSize = 14.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ── PLAYLIST PICKER & CREATE DIALOGS ─────────────────────────────────────────

@Composable
fun PlaylistPickerDialog(
    playlists: List<PlaylistData>,
    strings: AppStrings,
    onSelect: (PlaylistData) -> Unit,
    onCreateNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    TuiCenteredModal(title = strings.actionAddToPlaylist, onDismiss = onDismiss) {
        TuiMenuRow(strings.createPlaylist, Icons.Default.Add, highlighted = true) { onDismiss(); onCreateNew() }
        HorizontalDivider(thickness = 1.dp, color = palette.border)
        Column(modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            if (playlists.isEmpty()) {
                Text(strings.emptyList, color = palette.textDim, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            } else {
                playlists.forEach { pl ->
                    TuiMenuRow("${pl.title} (${pl.nbSongs})", Icons.AutoMirrored.Filled.QueueMusic) { onSelect(pl) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        TuiButton(label = strings.cancel, onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun CreatePlaylistDialog(
    strings: AppStrings,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    var name by remember { mutableStateOf("") }
    TuiCenteredModal(title = strings.createPlaylist, onDismiss = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(palette.background)
                .border(1.dp, palette.primary, RoundedCornerShape(4.dp))
                .padding(12.dp),
        ) {
            BasicTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                textStyle = TextStyle(color = palette.text, fontSize = 14.sp),
                cursorBrush = SolidColor(palette.primary),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (name.isEmpty()) {
                        Text(strings.playlistNameHint, color = palette.textDim, fontSize = 13.sp)
                    }
                    inner()
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TuiButton(label = strings.cancel, onClick = onDismiss, modifier = Modifier.weight(1f))
            TuiButton(label = strings.create, primary = true, enabled = name.isNotBlank(), onClick = { onCreate(name) }, modifier = Modifier.weight(1f))
        }
    }
}

// ── SETTINGS SCREEN (Android-Native Touch + `deezer-tui` Bordered Sections) ──

@Composable
fun SettingsScreen(
    ui: AppUiState,
    strings: AppStrings,
    currentArl: String?,
    onExportDesktopConfig: () -> String,
    onUpdateArl: (String) -> Unit,
    onSwitchFamilyProfile: () -> Unit,
    onSelectLayout: (LayoutMode) -> Unit,
    onSelectQuality: (AudioQuality) -> Unit,
    onSelectTheme: (ThemeId) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenAvailableUpdate: () -> Unit,
    onClearOffline: () -> Unit,
    onLogout: () -> Unit,
    onToast: (String) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val auth = ui.auth as? AuthState.Authenticated
    var revealToken by remember { mutableStateOf(false) }
    var editingToken by remember { mutableStateOf(false) }
    var newArl by remember { mutableStateOf(currentArl.orEmpty()) }
    var batteryUnrestricted by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }
    val isXiaomi = remember { BatteryOptimizationHelper.isXiaomiDevice() }

    DisposableEffect(revealToken, editingToken) {
        val window = (context as? Activity)?.window
        val shouldProtect = revealToken || editingToken
        if (shouldProtect) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (shouldProtect) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryUnrestricted = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Account & Intact ARL Token
        TuiBorderBox(
            title = strings.settingsAccount,
            trailingTitle = "${currentArl?.length ?: 0} hex",
            focused = true,
            backgroundColor = palette.surface,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = auth?.session?.userName?.ifBlank { "Deezer User" } ?: "—",
                    color = palette.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (auth != null) {
                    Text(
                        text = listOf("ID: ${auth.session.userId}", auth.session.offerName, auth.session.licenseCountry)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        color = palette.textDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = palette.border)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = palette.success, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.settingsTokenIntact,
                        color = palette.success,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { revealToken = !revealToken }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            if (revealToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Reveal",
                            tint = palette.textDim,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                val maskedArl = when {
                    currentArl.isNullOrEmpty() -> "—"
                    revealToken -> currentArl
                    else -> "${currentArl.take(12)}••••••••••••${currentArl.takeLast(8)}"
                }
                Text(
                    text = maskedArl,
                    color = palette.textDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = if (revealToken) 6 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TuiButton(
                        label = strings.settingsCopyToken,
                        icon = Icons.Default.ContentCopy,
                        onClick = {
                            if (!currentArl.isNullOrEmpty()) {
                                copyToClipboard(context, "ARL", currentArl, sensitive = true)
                                onToast("Token ARL copiado intacto")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TuiButton(
                        label = "config.json",
                        icon = Icons.Default.Code,
                        onClick = {
                            copyToClipboard(context, "deezer-tui config", onExportDesktopConfig(), sensitive = true)
                            onToast("config.json copiado")
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TuiButton(
                        label = strings.settingsUpdateToken,
                        icon = Icons.Default.Key,
                        onClick = {
                            newArl = currentArl.orEmpty()
                            editingToken = !editingToken
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (auth != null && auth.familyProfiles.size >= 2) {
                        TuiButton(
                            label = strings.settingsSwitchProfile,
                            icon = Icons.Default.Groups,
                            onClick = onSwitchFamilyProfile,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (editingToken) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.background)
                            .border(1.dp, palette.primary)
                            .padding(10.dp),
                    ) {
                        BasicTextField(
                            value = newArl,
                            onValueChange = { newArl = it },
                            singleLine = true,
                            textStyle = TextStyle(color = palette.text, fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                            cursorBrush = SolidColor(palette.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TuiButton(
                            label = strings.pasteFromClipboard,
                            icon = Icons.Default.ContentPaste,
                            onClick = { readClipboardText(context)?.let { newArl = it } },
                        )
                        TuiButton(
                            label = strings.save,
                            icon = Icons.Default.Check,
                            primary = true,
                            onClick = {
                                editingToken = false
                                onUpdateArl(newArl)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // Layout Mode (Modern Sidebar vs Classic Top Tabs)
        TuiBorderBox(title = "Layout", backgroundColor = palette.surface) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LayoutMode.entries.forEach { mode ->
                    TuiButton(
                        label = mode.label,
                        primary = ui.layoutMode == mode,
                        onClick = { onSelectLayout(mode) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Audio Quality
        TuiBorderBox(title = strings.settingsQuality, backgroundColor = palette.surface) {
            Column {
                AudioQuality.entries.forEach { q ->
                    TuiMenuRow(
                        label = q.label,
                        icon = if (ui.audioQuality == q) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        highlighted = ui.audioQuality == q,
                    ) { onSelectQuality(q) }
                }
            }
        }

        // Background Playback & Battery Optimization (Android Doze + Xiaomi MIUI/HyperOS)
        TuiBorderBox(
            title = strings.settingsBackgroundPlayback,
            trailingTitle = if (batteryUnrestricted) "OK" else "!",
            focused = !batteryUnrestricted,
            backgroundColor = palette.surface,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (batteryUnrestricted) Icons.Default.BatteryChargingFull else Icons.Default.BatteryAlert,
                        contentDescription = null,
                        tint = if (batteryUnrestricted) palette.success else palette.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (batteryUnrestricted) {
                            strings.settingsBatteryUnrestricted
                        } else {
                            strings.settingsBatteryOptimized
                        },
                        color = if (batteryUnrestricted) palette.success else palette.error,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                TuiButton(
                    label = strings.settingsDisableBatteryOpt,
                    icon = Icons.Default.BatterySaver,
                    primary = !batteryUnrestricted,
                    onClick = { BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context) },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isXiaomi) {
                    Text(
                        text = strings.settingsXiaomiTip,
                        color = palette.textDim,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TuiButton(
                            label = strings.settingsXiaomiBatteryBtn,
                            icon = Icons.Default.Tune,
                            onClick = { BatteryOptimizationHelper.openXiaomiBatterySettings(context) },
                            modifier = Modifier.weight(1f),
                        )
                        TuiButton(
                            label = strings.settingsXiaomiAutoStartBtn,
                            icon = Icons.Default.PlayCircleOutline,
                            onClick = { BatteryOptimizationHelper.openXiaomiAutoStartSettings(context) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // All 11 Official Deezer Themes
        TuiBorderBox(title = strings.settingsTheme, backgroundColor = palette.surface) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ThemeId.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { t ->
                            val selected = t == ui.themeId
                            val shape = RoundedCornerShape(4.dp)
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(shape)
                                    .background(t.background)
                                    .border(if (selected) 2.dp else 1.dp, if (selected) t.primary else t.border, shape)
                                    .clickable { onSelectTheme(t) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(12.dp).background(t.primary))
                                Spacer(Modifier.width(3.dp))
                                Box(Modifier.size(12.dp).background(t.secondary))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = t.label,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // Language
        TuiBorderBox(title = strings.settingsLanguage, backgroundColor = palette.surface) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { lang ->
                    TuiButton(
                        label = lang.label,
                        primary = ui.language == lang,
                        onClick = { onSelectLanguage(lang) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Offline Storage & Logout
        TuiBorderBox(title = strings.settingsOfflineStorage, backgroundColor = palette.surface) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val sizeMb = ui.offlineSizeBytes / (1024.0 * 1024.0)
                Text(
                    text = "${String.format("%.1f MB", sizeMb)} · ${ui.offlineIndex.tracks.size} ${strings.tracksCount}",
                    color = palette.textDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TuiButton(
                        label = strings.settingsClearOffline,
                        icon = Icons.Default.DeleteSweep,
                        onClick = onClearOffline,
                        modifier = Modifier.weight(1f),
                    )
                    TuiButton(
                        label = strings.settingsLogout,
                        icon = Icons.AutoMirrored.Filled.Logout,
                        danger = true,
                        onClick = onLogout,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Updates (GitHub Releases)
        TuiBorderBox(
            title = strings.settingsUpdates,
            trailingTitle = "v${BuildConfig.VERSION_NAME}",
            focused = ui.availableUpdate != null,
            backgroundColor = palette.surface,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${strings.settingsCurrentVersion}: v${BuildConfig.VERSION_NAME}",
                    color = palette.textDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
                val avail = ui.availableUpdate
                if (avail != null) {
                    Text(
                        text = "${strings.updateAvailableTitle}: v${avail.versionName}",
                        color = palette.success,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TuiButton(
                        label = if (ui.checkingUpdate) strings.updateChecking else strings.settingsCheckUpdates,
                        icon = Icons.Default.SystemUpdate,
                        enabled = !ui.checkingUpdate,
                        onClick = onCheckUpdates,
                        modifier = Modifier.weight(1f),
                    )
                    if (avail != null) {
                        TuiButton(
                            label = strings.updateNow,
                            icon = Icons.Default.Download,
                            primary = true,
                            onClick = onOpenAvailableUpdate,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // Credits / About
        TuiBorderBox(
            title = if (ui.language == AppLanguage.ES) "Créditos" else "Credits",
            backgroundColor = palette.surface,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/jvillanueva9426"))
                                )
                            }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Code, contentDescription = null, tint = palette.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (ui.language == AppLanguage.ES) "Ferdyan · Creador del port Android" else "Ferdyan · Android Port Creator",
                            color = palette.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "github.com/jvillanueva9426",
                            color = palette.primary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = palette.textDim, modifier = Modifier.size(18.dp))
                }

                HorizontalDivider(thickness = 1.dp, color = palette.border.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Tatayoyoh/deezer-tui"))
                                )
                            }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, tint = palette.secondary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (ui.language == AppLanguage.ES) "Tatayoyoh · Creador original (deezer-tui)" else "Tatayoyoh · Original Creator (deezer-tui)",
                            color = palette.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "github.com/Tatayoyoh/deezer-tui",
                            color = palette.secondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = palette.textDim, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

// ── IN-APP UPDATE MODAL (GitHub Releases) ────────────────────────────────────

@Composable
fun UpdateAvailableModal(
    update: AppUpdateInfo,
    strings: AppStrings,
    downloadProgress: Float?,
    downloadedApkPath: String?,
    errorMessage: String?,
    onDownload: () -> Unit,
    onSkipVersion: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var canInstall by remember { mutableStateOf(AppUpdater.canInstallPackages(context)) }
    var autoInstallLaunched by remember(downloadedApkPath) { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstall = AppUpdater.canInstallPackages(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun launchInstall(path: String) {
        val file = File(path)
        if (!file.exists()) return
        if (AppUpdater.canInstallPackages(context)) {
            runCatching {
                context.startActivity(AppUpdater.createInstallApkIntent(context, file))
            }
        } else {
            runCatching {
                context.startActivity(AppUpdater.createUnknownSourcesIntent(context))
            }
        }
    }

    LaunchedEffect(downloadedApkPath, canInstall) {
        if (downloadedApkPath != null && canInstall && !autoInstallLaunched) {
            autoInstallLaunched = true
            launchInstall(downloadedApkPath)
        }
    }

    val isDownloading = downloadProgress != null
    val sizeLabel = if (update.apkSizeBytes > 0L) {
        String.format("%.1f MB", update.apkSizeBytes / (1024.0 * 1024.0))
    } else {
        ""
    }

    TuiCenteredModal(
        title = strings.updateAvailableTitle,
        trailingTitle = "v${update.versionName}",
        onDismiss = { if (!isDownloading) onDismiss() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = listOf("v${BuildConfig.VERSION_NAME} → v${update.versionName}", sizeLabel)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                color = palette.primary,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )

            Text(
                text = update.apkName,
                color = palette.textDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (update.releaseNotes.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.background)
                        .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    Text(
                        text = update.releaseNotes,
                        color = palette.text,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
            }

            if (isDownloading) {
                val pct = (downloadProgress * 100f).roundToInt().coerceIn(0, 100)
                Text(
                    text = "${strings.updateDownloading} $pct%",
                    color = palette.text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.progressBg)
                        .border(1.dp, palette.border, RoundedCornerShape(3.dp)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(downloadProgress.coerceIn(0f, 1f))
                            .background(palette.primary),
                    )
                }
            }

            if (downloadedApkPath != null && !canInstall) {
                Text(
                    text = strings.updatePermissionNeeded,
                    color = palette.secondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    color = palette.error,
                    fontSize = 12.sp,
                )
            }

            HorizontalDivider(thickness = 1.dp, color = palette.border)

            when {
                isDownloading -> Unit
                downloadedApkPath != null -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!canInstall) {
                            TuiButton(
                                label = strings.updateOpenSettings,
                                icon = Icons.Default.Security,
                                primary = true,
                                onClick = {
                                    runCatching {
                                        context.startActivity(AppUpdater.createUnknownSourcesIntent(context))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            TuiButton(
                                label = strings.updateInstallNow,
                                icon = Icons.Default.InstallMobile,
                                primary = true,
                                onClick = { launchInstall(downloadedApkPath) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        TuiButton(
                            label = strings.updateLater,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                else -> {
                    TuiButton(
                        label = strings.updateNow,
                        icon = Icons.Default.Download,
                        primary = true,
                        onClick = onDownload,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TuiButton(
                            label = strings.updateLater,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                        TuiButton(
                            label = strings.updateSkipVersion,
                            onClick = onSkipVersion,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
