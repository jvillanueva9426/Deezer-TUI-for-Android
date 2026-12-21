package com.deezertui.android.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.deezertui.android.core.AudioQuality
import com.deezertui.android.core.CoverArtLoader
import com.deezertui.android.core.DeezerApiClient
import com.deezertui.android.core.DeezerCrypto
import com.deezertui.android.core.EqSettings
import com.deezertui.android.core.OfflineRepository
import com.deezertui.android.core.RepeatMode
import com.deezertui.android.core.TokenStore
import com.deezertui.android.core.TrackData
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlaybackUiState(
    val currentTrack: TrackData? = null,
    val queue: List<TrackData> = emptyList(),
    val queueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val activeQuality: AudioQuality? = null,
    val isOfflinePlayback: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val errorMessage: String? = null,
)

@UnstableApi
class PlayerController(
    private val appContext: Context,
    private val api: DeezerApiClient,
    private val offlineRepo: OfflineRepository,
    private val coverArtLoader: CoverArtLoader,
    private val tokenStore: TokenStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val eqProcessor = TenBandEqAudioProcessor(tokenStore.getEqSettings())

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var playJob: Job? = null
    private var preloadJob: Job? = null
    private var tickerJob: Job? = null
    private var loggedCurrentTrack = false
    private var currentContextType = "search_page"
    private var currentContextId = "0"
    private var preloadedNext: PreloadedItem? = null
    private var retryCountForCurrentTrack = 0
    private var lastKnownPositionMs = 0L

    private data class PreloadedItem(
        val queueIndex: Int,
        val trackId: String,
        val resolved: ResolvedPlayback,
    )

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                retryCountForCurrentTrack = 0
                startTicker()
            } else {
                stopTicker()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> _state.update { it.copy(isLoading = true) }
                Player.STATE_READY -> {
                    val dur = exoPlayer?.duration?.takeIf { it > 0 }
                        ?: (_state.value.currentTrack?.durationSecs?.times(1000L) ?: 0L)
                    _state.update { it.copy(isLoading = false, durationMs = dur) }
                }
                Player.STATE_ENDED -> onTrackEnded()
                Player.STATE_IDLE -> _state.update { it.copy(isLoading = false, isPlaying = false) }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
            val preloaded = preloadedNext ?: return
            if (mediaItem?.mediaId != preloaded.resolved.displayTrack.trackId) return

            // Gapless transition succeeded without ever hitting STATE_ENDED, keeping the
            // MediaSessionService continuously in foreground on Android 12-16 / MIUI.
            preloadedNext = null
            loggedCurrentTrack = false
            retryCountForCurrentTrack = 0
            lastKnownPositionMs = 0L

            val player = exoPlayer
            if (player != null) {
                while (player.currentMediaItemIndex > 0) {
                    player.removeMediaItem(0)
                }
            }

            _state.update {
                it.copy(
                    currentTrack = preloaded.resolved.displayTrack,
                    queueIndex = preloaded.queueIndex,
                    activeQuality = preloaded.resolved.quality,
                    isOfflinePlayback = preloaded.resolved.isOffline,
                    positionMs = 0L,
                    durationMs = preloaded.resolved.displayTrack.durationSecs * 1000L,
                    isLoading = false,
                    errorMessage = null,
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val cur = _state.value
            if (retryCountForCurrentTrack < MAX_TRACK_RETRIES && cur.queueIndex in cur.queue.indices) {
                retryCountForCurrentTrack++
                val attempt = retryCountForCurrentTrack
                val resumePos = lastKnownPositionMs
                val targetIdx = cur.queueIndex
                _state.update { it.copy(isLoading = true, errorMessage = null) }
                playJob?.cancel()
                playJob = scope.launch {
                    delay(if (attempt == 1) 800L else 2000L)
                    loadAndPlayIndex(
                        index = targetIdx,
                        resumePositionMs = resumePos,
                        isRetry = true,
                    )
                }
                return
            }

            _state.update {
                it.copy(
                    isLoading = false,
                    isPlaying = false,
                    errorMessage = error.localizedMessage ?: "Playback error",
                )
            }
        }
    }

    @Synchronized
    fun ensureExoPlayer(context: Context = appContext): ExoPlayer {
        exoPlayer?.let { return it }
        val player = DeezerPlaybackService.buildExoPlayer(context.applicationContext, eqProcessor)
        player.repeatMode = if (_state.value.repeatMode == RepeatMode.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        player.addListener(playerListener)
        exoPlayer = player
        return player
    }

    /**
     * Bind cleanly to DeezerPlaybackService via Media3 MediaController so MediaSessionService
     * registers the platform MediaSession (lockscreen + notification bar controls) and manages
     * foreground promotion safely. Automatically recovers if the service disconnects.
     */
    fun ensureMediaSessionConnected() {
        if (mediaController?.isConnected == true) return
        if (controllerFuture != null) return
        runCatching {
            val token = SessionToken(
                appContext,
                ComponentName(appContext, DeezerPlaybackService::class.java),
            )
            val future = MediaController.Builder(appContext, token)
                .setListener(
                    object : MediaController.Listener {
                        override fun onDisconnected(controller: MediaController) {
                            mediaController = null
                            controllerFuture = null
                        }
                    }
                )
                .buildAsync()
            controllerFuture = future
            future.addListener(
                {
                    val result = runCatching { future.get() }
                    if (result.isSuccess) {
                        mediaController = result.getOrNull()
                    } else {
                        mediaController = null
                        controllerFuture = null
                    }
                },
                ContextCompat.getMainExecutor(appContext),
            )
        }.onFailure {
            controllerFuture = null
            mediaController = null
        }
    }

    fun applyEq(settings: EqSettings) {
        tokenStore.setEqSettings(settings)
        eqProcessor.applySettings(settings)
    }

    fun playTracks(
        tracks: List<TrackData>,
        startIndex: Int = 0,
        contextType: String = "search_page",
        contextId: String = "0",
    ) {
        if (tracks.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        currentContextType = contextType
        currentContextId = contextId
        val queue = if (_state.value.shuffleEnabled && tracks.size > 1) {
            val chosen = tracks[safeIdx]
            val rest = tracks.filterIndexed { i, _ -> i != safeIdx }.shuffled()
            listOf(chosen) + rest
        } else {
            tracks
        }
        val actualIndex = if (_state.value.shuffleEnabled) 0 else safeIdx
        clearPreloadedNext()
        _state.update {
            it.copy(
                queue = queue,
                queueIndex = actualIndex,
                errorMessage = null,
            )
        }
        loadAndPlayIndex(actualIndex)
    }

    fun playNext(track: TrackData) {
        val cur = _state.value
        if (cur.queue.isEmpty() || cur.queueIndex < 0) {
            playTracks(listOf(track), 0)
            return
        }
        clearPreloadedNext()
        val next = cur.queue.toMutableList()
        next.add((cur.queueIndex + 1).coerceAtMost(next.size), track)
        _state.update { it.copy(queue = next) }
    }

    fun addToQueue(track: TrackData) {
        val cur = _state.value
        if (cur.queue.isEmpty()) {
            playTracks(listOf(track), 0)
            return
        }
        _state.update { it.copy(queue = it.queue + track) }
    }

    fun removeFromQueue(index: Int) {
        val cur = _state.value
        if (index !in cur.queue.indices) return
        clearPreloadedNext()
        val next = cur.queue.toMutableList()
        next.removeAt(index)
        if (next.isEmpty()) {
            stop()
            return
        }
        val newIdx = when {
            index < cur.queueIndex -> cur.queueIndex - 1
            index == cur.queueIndex -> cur.queueIndex.coerceAtMost(next.lastIndex)
            else -> cur.queueIndex
        }
        _state.update { it.copy(queue = next, queueIndex = newIdx) }
        if (index == cur.queueIndex) {
            loadAndPlayIndex(newIdx)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        if (index in _state.value.queue.indices) {
            clearPreloadedNext()
            loadAndPlayIndex(index)
        }
    }

    fun clearQueue() {
        stop()
    }

    fun togglePlayPause() {
        val player = ensureExoPlayer()
        ensureMediaSessionConnected()
        if (player.isPlaying) {
            player.pause()
        } else if (player.mediaItemCount > 0) {
            player.play()
        } else if (_state.value.queueIndex in _state.value.queue.indices) {
            loadAndPlayIndex(_state.value.queueIndex)
        }
    }

    fun seekTo(positionMs: Long) {
        val player = exoPlayer ?: return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(1L))
        player.seekTo(clamped)
        lastKnownPositionMs = clamped
        _state.update { it.copy(positionMs = clamped) }
    }

    fun hasNext(): Boolean {
        val cur = _state.value
        if (cur.queue.isEmpty()) return false
        return cur.queueIndex < cur.queue.lastIndex || cur.repeatMode == RepeatMode.ALL
    }

    fun hasPrevious(): Boolean {
        val cur = _state.value
        return cur.queue.isNotEmpty()
    }

    fun skipNext() {
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        val nextIdx = computeNextIndex(cur) ?: return
        clearPreloadedNext()
        loadAndPlayIndex(nextIdx)
    }

    fun skipPrevious() {
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        val player = exoPlayer
        if (player != null && player.currentPosition > 3500L) {
            player.seekTo(0L)
            lastKnownPositionMs = 0L
            _state.update { it.copy(positionMs = 0L) }
            return
        }
        val prevIdx = when {
            cur.queueIndex - 1 >= 0 -> cur.queueIndex - 1
            cur.repeatMode == RepeatMode.ALL -> cur.queue.lastIndex
            else -> 0
        }
        clearPreloadedNext()
        loadAndPlayIndex(prevIdx)
    }

    fun cycleRepeatMode() {
        val nextMode = _state.value.repeatMode.next()
        _state.update { it.copy(repeatMode = nextMode) }
        exoPlayer?.repeatMode = if (nextMode == RepeatMode.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        clearPreloadedNext()
    }

    fun toggleShuffle() {
        val cur = _state.value
        val nextShuffle = !cur.shuffleEnabled
        clearPreloadedNext()
        if (nextShuffle && cur.queue.size > 1 && cur.queueIndex in cur.queue.indices) {
            val current = cur.queue[cur.queueIndex]
            val rest = cur.queue.filterIndexed { i, _ -> i != cur.queueIndex }.shuffled()
            _state.update {
                it.copy(
                    shuffleEnabled = true,
                    queue = listOf(current) + rest,
                    queueIndex = 0,
                )
            }
        } else {
            _state.update { it.copy(shuffleEnabled = nextShuffle) }
        }
    }

    fun stop() {
        playJob?.cancel()
        clearPreloadedNext()
        stopTicker()
        retryCountForCurrentTrack = 0
        lastKnownPositionMs = 0L
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _state.update {
            PlaybackUiState(
                repeatMode = it.repeatMode,
                shuffleEnabled = it.shuffleEnabled,
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun computeNextIndex(cur: PlaybackUiState): Int? {
        if (cur.queue.isEmpty()) return null
        return when {
            cur.queueIndex + 1 < cur.queue.size -> cur.queueIndex + 1
            cur.repeatMode == RepeatMode.ALL -> 0
            else -> null
        }
    }

    private fun clearPreloadedNext() {
        preloadJob?.cancel()
        preloadJob = null
        preloadedNext = null
        val player = exoPlayer ?: return
        val curIdx = player.currentMediaItemIndex
        if (curIdx >= 0) {
            while (player.mediaItemCount > curIdx + 1) {
                player.removeMediaItem(player.mediaItemCount - 1)
            }
        }
    }

    private fun maybePreloadNextTrack() {
        val cur = _state.value
        if (cur.repeatMode == RepeatMode.ONE) return
        val nextIdx = computeNextIndex(cur) ?: return
        val nextTrack = cur.queue.getOrNull(nextIdx) ?: return

        if (preloadedNext?.queueIndex == nextIdx && preloadedNext?.trackId == nextTrack.trackId) {
            return
        }
        if (preloadJob?.isActive == true) return

        preloadJob = scope.launch {
            runCatching {
                val resolved = withShortWakeLock("DeezerPreload") {
                    resolvePlayableUri(nextTrack)
                }
                val latest = _state.value
                val expectedIdx = computeNextIndex(latest)
                if (expectedIdx != nextIdx || latest.queue.getOrNull(nextIdx)?.trackId != nextTrack.trackId) {
                    return@launch
                }
                val player = exoPlayer ?: return@launch
                val curMediaIdx = player.currentMediaItemIndex
                if (curMediaIdx < 0) return@launch

                while (player.mediaItemCount > curMediaIdx + 1) {
                    player.removeMediaItem(player.mediaItemCount - 1)
                }
                player.addMediaItem(buildMediaItem(resolved))
                preloadedNext = PreloadedItem(
                    queueIndex = nextIdx,
                    trackId = nextTrack.trackId,
                    resolved = resolved,
                )
            }
        }
    }

    private fun onTrackEnded() {
        val cur = _state.value
        when (cur.repeatMode) {
            RepeatMode.ONE -> {
                exoPlayer?.seekTo(0L)
                exoPlayer?.play()
            }
            RepeatMode.ALL -> skipNext()
            RepeatMode.OFF -> {
                if (cur.queueIndex + 1 < cur.queue.size) {
                    skipNext()
                } else {
                    _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
                }
            }
        }
    }

    private fun loadAndPlayIndex(
        index: Int,
        resumePositionMs: Long = 0L,
        isRetry: Boolean = false,
    ) {
        val queue = _state.value.queue
        if (index !in queue.indices) return
        val requested = queue[index]

        playJob?.cancel()
        clearPreloadedNext()
        if (!isRetry) {
            loggedCurrentTrack = false
            retryCountForCurrentTrack = 0
            lastKnownPositionMs = 0L
        }

        _state.update {
            it.copy(
                currentTrack = requested,
                queueIndex = index,
                isLoading = true,
                positionMs = resumePositionMs,
                durationMs = requested.durationSecs * 1000L,
                errorMessage = null,
            )
        }

        playJob = scope.launch {
            try {
                val resolved = withShortWakeLock("DeezerResolve") {
                    resolvePlayableUri(requested)
                }
                val player = ensureExoPlayer()
                ensureMediaSessionConnected()

                val mediaItem = buildMediaItem(resolved)

                _state.update {
                    it.copy(
                        currentTrack = resolved.displayTrack,
                        activeQuality = resolved.quality,
                        isOfflinePlayback = resolved.isOffline,
                        durationMs = resolved.displayTrack.durationSecs * 1000L,
                    )
                }

                player.setMediaItem(mediaItem, resumePositionMs.coerceAtLeast(0L))
                player.prepare()
                player.play()
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        errorMessage = e.message ?: "Could not play track",
                    )
                }
            }
        }
    }

    private fun buildMediaItem(resolved: ResolvedPlayback): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(resolved.displayTrack.title)
            .setDisplayTitle(resolved.displayTrack.title)
            .setArtist(resolved.displayTrack.artist)
            .setSubtitle(resolved.displayTrack.artist)
            .setAlbumTitle(resolved.displayTrack.album)
            .setIsPlayable(true)
            .apply {
                resolved.displayTrack.coverUrl(500)?.let {
                    setArtworkUri(Uri.parse(it))
                }
                resolved.artworkBytes?.let { bytes ->
                    setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                }
            }
            .build()

        return MediaItem.Builder()
            .setUri(resolved.uri)
            .setMediaId(resolved.displayTrack.trackId)
            .setMediaMetadata(metadata)
            .build()
    }

    private suspend fun <T> withShortWakeLock(tag: String, block: suspend () -> T): T {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DeezerTUI:$tag")?.apply {
                setReferenceCounted(false)
                acquire(30_000L)
            }
        }.getOrNull()
        return try {
            block()
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
        }
    }

    private data class ResolvedPlayback(
        val uri: Uri,
        val displayTrack: TrackData,
        val quality: AudioQuality?,
        val isOffline: Boolean,
        val artworkBytes: ByteArray?,
    )

    private suspend fun resolvePlayableUri(requested: TrackData): ResolvedPlayback =
        withContext(Dispatchers.IO) {
            coroutineScope {
                val artworkDeferred = async {
                    coverArtLoader.loadNotificationArtworkBytes(requested.coverUrl(500))
                }

                // 1. Offline file first (works with zero network!)
                if (offlineRepo.hasOfflineAudio(requested.trackId)) {
                    val file = offlineRepo.trackFile(requested.trackId)
                    val quality = offlineRepo.loadIndex().tracks
                        .firstOrNull { it.track.trackId == requested.trackId }?.quality
                    return@coroutineScope ResolvedPlayback(
                        uri = Uri.fromFile(file),
                        displayTrack = requested,
                        quality = quality,
                        isOffline = true,
                        artworkBytes = artworkDeferred.await(),
                    )
                }

                // 2. Direct unencrypted stream (external podcast episodes)
                if (!requested.directStreamUrl.isNullOrEmpty()) {
                    return@coroutineScope ResolvedPlayback(
                        uri = Uri.parse(requested.directStreamUrl),
                        displayTrack = requested,
                        quality = AudioQuality.MP3_128,
                        isOffline = false,
                        artworkBytes = artworkDeferred.await(),
                    )
                }

                // 3. Deezer CDN encrypted stream (with FALLBACK substitution if primary fails)
                val preferredQuality = tokenStore.getQuality()
                val fullTrack = api.ensureTrackToken(requested)

                val (playableTrack, streamUrl, actualQuality) = try {
                    val (url, q) = api.getStreamUrl(fullTrack, preferredQuality)
                    Triple(fullTrack, url, q)
                } catch (primaryErr: Exception) {
                    val fbId = fullTrack.fallbackId ?: throw primaryErr
                    val fbTrack = api.getTrack(fbId)
                    val (url, q) = api.getStreamUrl(fbTrack, preferredQuality)
                    Triple(fbTrack, url, q)
                }

                // Pre-fetch master key so ExoPlayer starts instantly without blocking
                DeezerCrypto.getOrFetchMasterKey()

                val streamUri = DeezerDecryptingDataSource.buildStreamUri(
                    trackId = playableTrack.trackId,
                    cdnUrl = streamUrl,
                )
                val displayTrack = playableTrack.withIdentityOf(requested)
                val artBytes = artworkDeferred.await()
                    ?: coverArtLoader.loadNotificationArtworkBytes(displayTrack.coverUrl(500))

                ResolvedPlayback(
                    uri = streamUri,
                    displayTrack = displayTrack,
                    quality = actualQuality,
                    isOffline = false,
                    artworkBytes = artBytes,
                )
            }
        }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (true) {
                runCatching {
                    val player = exoPlayer ?: return@launch
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.takeIf { it > 0 } ?: _state.value.durationMs
                    lastKnownPositionMs = pos
                    _state.update { it.copy(positionMs = pos, durationMs = dur) }

                    // Pre-resolve and enqueue the next track ~20s before the current track ends
                    // so ExoPlayer transitions gaplessly without ever dropping the Foreground Service.
                    if (dur > 0L && (dur - pos) <= PRELOAD_WINDOW_MS) {
                        maybePreloadNextTrack()
                    }

                    // Report listening history to Deezer after 30s (same as deezer-tui)
                    if (!loggedCurrentTrack && pos >= 30_000L && !_state.value.isOfflinePlayback) {
                        val track = _state.value.currentTrack
                        val quality = _state.value.activeQuality
                        if (track != null && quality != null && track.directStreamUrl.isNullOrEmpty()) {
                            loggedCurrentTrack = true
                            launch {
                                runCatching {
                                    api.logListen(
                                        trackId = track.trackId,
                                        format = quality.apiFormat,
                                        ctxtId = currentContextId,
                                        ctxtType = currentContextType,
                                    )
                                }
                            }
                        }
                    }
                }
                delay(500L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    companion object {
        private const val PRELOAD_WINDOW_MS = 20_000L
        private const val MAX_TRACK_RETRIES = 2
    }
}
