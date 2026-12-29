package com.paulolevill.listen.mobile.ui.player

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.SpeakerGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import coil3.compose.SubcomposeAsyncImage
import com.paulolevill.listen.mobile.data.likes.LikedTracksState
import com.paulolevill.listen.mobile.data.likes.toCatalogTrack
import com.paulolevill.listen.mobile.data.lyrics.LyricsUiState
import com.paulolevill.listen.mobile.data.lyrics.findActiveLyricIndex
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.playback.PlaybackController
import com.paulolevill.listen.mobile.playback.PlaybackQueue
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.PlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackError
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackErrorKind
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackState
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import com.paulolevill.listen.mobile.ui.theme.AlbumArtworkTheme
import com.paulolevill.listen.mobile.ui.theme.DEFAULT_ALBUM_ARTWORK_THEME
import com.paulolevill.listen.mobile.ui.theme.createArtworkPanelBrush
import kotlinx.coroutines.delay
import kotlin.math.round

private val PlayerBackground = Color(0xFF0B0B0C)
private val PlayerSurface = Color(0xFF222226)
private val PlayerMuted = Color(0xFFA1A1AA)
private val PlayerTrackInactive = Color(0x38FFFFFF)

private val YouTubeMinViewport = 200.dp
private val YouTubePreferredWidth = 480.dp
private val CoverMaxSize = 440.dp
private val CoverMinSize = 240.dp

internal enum class PlayerMediaPresentation(val label: String) {
    COVER("Capa"),
    CLIP("Clipe")
}

internal fun initialMediaPresentation(): PlayerMediaPresentation =
    PlayerMediaPresentation.COVER

internal data class YouTubeMediaStageSizing(
    val coverSize: Dp,
    val videoWidth: Dp,
    val videoHeight: Dp
)

internal fun calculateYouTubeMediaStageSizing(
    availableWidth: Dp,
    availableHeight: Dp
): YouTubeMediaStageSizing {
    val videoWidth = minOf(availableWidth, YouTubePreferredWidth)
    val videoHeight = maxOf(videoWidth * 9f / 16f, YouTubeMinViewport)
    val coverSize = minOf(
        availableWidth,
        CoverMaxSize,
        (availableHeight * 0.62f).coerceAtLeast(CoverMinSize)
    )

    return YouTubeMediaStageSizing(
        coverSize = coverSize,
        videoWidth = videoWidth,
        videoHeight = videoHeight
    )
}

@Composable
fun FullPlayerScreen(
    controller: PlaybackController?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    isYouTubeMode: Boolean = false,
    youTubeTrack: YouTubeEmbedTrack? = null,
    youTubeState: YouTubeEmbedPlaybackState? = null,
    youTubeView: WebView? = null,
    onYouTubeClipModeChanged: (Boolean) -> Unit = {},
    onYouTubeClipBoundsChanged: (Rect?) -> Unit = {},
    onYouTubePlay: () -> Unit = {},
    onYouTubePause: () -> Unit = {},
    onYouTubeSeekTo: (Long) -> Unit = {},
    onYouTubeEndSession: () -> Unit = {},
    globalQueue: List<PlaybackQueueItem> = emptyList(),
    globalCurrentIndex: Int = PlaybackQueue.INDEX_NONE,
    currentQueueItem: PlaybackQueueItem? = null,
    playbackStatus: PlaybackStatus = PlaybackStatus.IDLE,
    globalIsPlaying: Boolean = false,
    globalPositionMs: Long? = null,
    globalDurationMs: Long? = null,
    errorMessage: String? = null,
    onPlayAt: (Int) -> Unit = {},
    onSkipPrevious: () -> Unit = {},
    onSkipNext: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    onSeek: (Long) -> Unit = {},
    lyricsState: LyricsUiState = LyricsUiState.Idle,
    onRetryLyrics: () -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null,
    artworkTheme: AlbumArtworkTheme = DEFAULT_ALBUM_ARTWORK_THEME
) {
    var showingQueue by remember { mutableStateOf(false) }

    val usesGlobalQueue = currentQueueItem != null || globalQueue.isNotEmpty()
    val queueRevision = controller?.queueRevision?.intValue ?: 0
    val controllerQueue = remember(controller, queueRevision) {
        controller?.queueItems().orEmpty()
    }

    val activeIndex = if (usesGlobalQueue) {
        globalCurrentIndex
    } else {
        controller?.currentQueueIndex?.intValue ?: PlaybackQueue.INDEX_NONE
    }

    val currentPosition = if (usesGlobalQueue) {
        globalPositionMs ?: 0L
    } else {
        controller?.currentPosition?.value ?: 0L
    }

    val duration = if (usesGlobalQueue) {
        globalDurationMs ?: 0L
    } else {
        controller?.duration?.value ?: 0L
    }

    val isPlaying = if (usesGlobalQueue) {
        globalIsPlaying
    } else {
        controller?.isPlaying?.value == true
    }

    val playbackState = controller?.playbackState?.value ?: Player.STATE_IDLE

    val title = if (usesGlobalQueue) {
        currentQueueItem?.title.orEmpty()
    } else {
        controller?.currentTitle?.value.orEmpty()
    }

    val artist = if (usesGlobalQueue) {
        currentQueueItem?.artist.orEmpty()
    } else {
        controller?.currentArtist?.value.orEmpty()
    }

    val artwork = if (usesGlobalQueue) {
        currentQueueItem?.artworkUri
    } else {
        controller?.currentArtworkUri?.value
    }

    val hasCurrentItem = if (usesGlobalQueue) {
        currentQueueItem != null && activeIndex in globalQueue.indices
    } else {
        controller != null && activeIndex in controllerQueue.indices
    }

    val currentKey: Any? = if (usesGlobalQueue) {
        currentQueueItem?.itemId
    } else {
        activeIndex
    }

    val youTubeActiveTrack = youTubeState?.track ?: youTubeTrack
    val youTubeArtwork = resolveCoverArtworkUrl(currentQueueItem?.artworkUri)
        ?: youTubeActiveTrack?.artworkUrl

    val contextPrimary = when {
        !isYouTubeMode && showingQueue -> "Fila de reprodução"
        isYouTubeMode -> "Tocando do YouTube"
        usesGlobalQueue -> "Tocando da playlist"
        else -> "Tocando agora"
    }

    val contextSecondary = when {
        !isYouTubeMode && showingQueue -> {
            val count = if (usesGlobalQueue) globalQueue.size else controllerQueue.size
            when {
                count <= 0 -> null
                count == 1 -> "1 faixa"
                else -> "$count faixas"
            }
        }

        isYouTubeMode -> youTubeActiveTrack?.album
            ?.takeIf { it.isNotBlank() && it != title.ifBlank { "Faixa sem título" } }

        usesGlobalQueue -> {
            if (globalQueue.size > 1 && activeIndex in globalQueue.indices) {
                currentQueueItem?.album?.takeIf { it.isNotBlank() }
                    ?: "Faixa ${activeIndex + 1} de ${globalQueue.size}"
            } else {
                currentQueueItem?.album?.takeIf { it.isNotBlank() }
            }
        }

        else -> controller?.currentAlbum?.value?.takeIf { it.isNotBlank() }
    }

    BackHandler(enabled = true) {
        if (!isYouTubeMode && showingQueue) {
            showingQueue = false
        } else {
            onClose()
        }
    }

    val animatedBaseColor by animateColorAsState(
        targetValue = artworkTheme.baseColor,
        animationSpec = tween(durationMillis = 360),
        label = "fullPlayerBaseColor"
    )
    val animatedMiddleColor by animateColorAsState(
        targetValue = artworkTheme.middleColor,
        animationSpec = tween(durationMillis = 360),
        label = "fullPlayerMiddleColor"
    )
    val animatedLyricsAccentColor by animateColorAsState(
        targetValue = artworkTheme.lyricsAccentColor,
        animationSpec = tween(durationMillis = 360),
        label = "fullPlayerLyricsAccentColor"
    )
    val panelBrush = createArtworkPanelBrush(
        baseColor = animatedBaseColor,
        middleColor = animatedMiddleColor
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(panelBrush)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 20.dp)
    ) {
        FullPlayerTopBar(
            contextPrimary = contextPrimary,
            contextSecondary = contextSecondary,
            onMinimize = {
                if (!isYouTubeMode && showingQueue) {
                    showingQueue = false
                } else {
                    onClose()
                }
            },
            onMoreClick = {
                if (!isYouTubeMode) showingQueue = !showingQueue
            }
        )

        when {
            isYouTubeMode -> {
                YouTubeEmbedPlayerContent(
                    track = youTubeActiveTrack,
                    artwork = youTubeArtwork,
                    state = youTubeState ?: YouTubeEmbedPlaybackState(track = youTubeTrack),
                    youTubeView = youTubeView,
                    onPresentationChanged = onYouTubeClipModeChanged,
                    onClipBoundsChanged = onYouTubeClipBoundsChanged,
                    onPlay = onYouTubePlay,
                    onPause = onYouTubePause,
                    onSeekTo = onYouTubeSeekTo,
                    onPrevious = onSkipPrevious,
                    onNext = onSkipNext,
                    onEndYouTubeSession = onYouTubeEndSession,
                    lyricsState = lyricsState,
                    lyricsPositionMs = currentPosition,
                    onRetryLyrics = onRetryLyrics,
                    lyricsCardColor = animatedLyricsAccentColor,
                    isLiked = youTubeActiveTrack?.let {
                        likedTracksState.isLiked(it.provider, it.externalId)
                    } == true,
                    onToggleLike = if (onToggleLike != null && youTubeActiveTrack != null) {
                        { onToggleLike(youTubeActiveTrack.toCatalogTrack()) }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }

            showingQueue -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (usesGlobalQueue) {
                        if (globalQueue.isEmpty()) {
                            EmptyPlayerState(
                                message = "A fila está vazia",
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                globalQueue.forEachIndexed { index, item ->
                                    key(item.itemId) {
                                        QueueTrackRow(
                                            title = item.title,
                                            artist = item.artist,
                                            selected = index == activeIndex,
                                            onClick = { onPlayAt(index) }
                                        )
                                    }
                                }
                            }
                        }
                    } else if (controllerQueue.isEmpty()) {
                        EmptyPlayerState(
                            message = "A fila está vazia",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            controllerQueue.forEachIndexed { index, item ->
                                key(item.mediaId + index) {
                                    QueueTrackRow(
                                        title = item.mediaMetadata.title?.toString(),
                                        artist = item.mediaMetadata.artist?.toString(),
                                        selected = index == activeIndex,
                                        onClick = { controller?.playAt(index) }
                                    )
                                }
                            }
                        }
                    }

                    SecondaryActionsRow(
                        isYouTubeMode = false,
                        onQueueClick = { showingQueue = !showingQueue },
                        onEndYouTubeSession = {}
                    )
                }
            }

            !hasCurrentItem -> {
                EmptyPlayerState("Nenhuma faixa selecionada")
            }

            else -> {
                CoverPlayerContent(
                    currentKey = currentKey,
                    title = title,
                    artist = artist,
                    artwork = artwork,
                    currentPosition = currentPosition,
                    duration = duration,
                    isPlaying = isPlaying,
                    usesGlobalQueue = usesGlobalQueue,
                    playbackStatus = playbackStatus,
                    playbackState = playbackState,
                    errorMessage = errorMessage,
                    legacyErrorCode = controller?.playbackErrorCode?.value,
                    lyricsState = lyricsState,
                    onRetryLyrics = onRetryLyrics,
                    lyricsCardColor = animatedLyricsAccentColor,
                    onSeek = { positionMs ->
                        if (usesGlobalQueue) {
                            onSeek(positionMs)
                        } else {
                            controller?.seekTo(positionMs)
                        }
                    },
                    onPrevious = {
                        if (usesGlobalQueue) onSkipPrevious() else controller?.skipToPrevious()
                    },
                    onNext = {
                        if (usesGlobalQueue) onSkipNext() else controller?.skipToNext()
                    },
                    onTogglePlayPause = {
                        if (usesGlobalQueue) onTogglePlayPause() else controller?.togglePlayPause()
                    },
                    onToggleQueue = { showingQueue = !showingQueue },
                    isLiked = (currentQueueItem as? PlaybackQueueItem.YouTube)?.track?.let {
                        likedTracksState.isLiked(it.provider, it.externalId)
                    } == true,
                    onToggleLike = if (
                        onToggleLike != null &&
                        currentQueueItem is PlaybackQueueItem.YouTube
                    ) {
                        { onToggleLike(currentQueueItem.track.toCatalogTrack()) }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun FullPlayerTopBar(
    contextPrimary: String,
    contextSecondary: String?,
    onMinimize: () -> Unit,
    onMoreClick: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMinimize) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = "Minimizar",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = contextPrimary,
                color = PlayerMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            if (!contextSecondary.isNullOrBlank()) {
                Text(
                    text = contextSecondary,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }

        IconButton(onClick = onMoreClick) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Mais opções",
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun CoverPlayerContent(
    currentKey: Any?,
    title: String,
    artist: String,
    artwork: String?,
    currentPosition: Long,
    duration: Long,
    isPlaying: Boolean,
    usesGlobalQueue: Boolean,
    playbackStatus: PlaybackStatus,
    playbackState: Int,
    errorMessage: String?,
    legacyErrorCode: Int?,
    lyricsState: LyricsUiState,
    onRetryLyrics: () -> Unit,
    lyricsCardColor: Color = DEFAULT_ALBUM_ARTWORK_THEME.lyricsAccentColor,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleQueue: () -> Unit,
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var sliderPosition by remember(currentKey) {
        mutableFloatStateOf(currentPosition.toFloat())
    }
    var isSeeking by remember(currentKey) { mutableStateOf(false) }
    var shuffleEnabled by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(currentKey, currentPosition, isSeeking) {
        if (!isSeeking) sliderPosition = currentPosition.toFloat()
    }

    val seekEnabled = duration > 0L && currentPosition >= 0L
    val displayTitle = title.ifBlank { "Faixa sem título" }

    BoxWithConstraints(modifier = modifier) {
        val coverSize = minOf(
            maxWidth,
            420.dp,
            (maxHeight - 330.dp).coerceAtLeast(220.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 4.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            CoverMediaStage(
                artwork = artwork,
                title = displayTitle,
                size = coverSize
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp)
            ) {
                TrackMetadata(
                    title = displayTitle,
                    artist = artist,
                    isLiked = isLiked,
                    onToggleLike = onToggleLike,
                    onDismissTrack = onNext
                )

                PlaybackProgress(
                    sliderPosition = sliderPosition,
                    durationMs = duration,
                    positionMs = currentPosition,
                    enabled = seekEnabled,
                    onValueChange = {
                        isSeeking = true
                        sliderPosition = it
                    },
                    onValueChangeFinished = {
                        if (duration > 0L && currentPosition >= 0L) {
                            onSeek(sliderPosition.toLong())
                        }
                        isSeeking = false
                    },
                    modifier = Modifier.padding(top = 12.dp)
                )

                TransportControls(
                    isPlaying = isPlaying,
                    playPauseEnabled = true,
                    shuffleEnabled = shuffleEnabled,
                    onToggleShuffle = { shuffleEnabled = !shuffleEnabled },
                    onPrevious = onPrevious,
                    onTogglePlayPause = onTogglePlayPause,
                    onNext = onNext,
                    modifier = Modifier.padding(top = 8.dp)
                )

                PlaybackStatusMessage(
                    usesGlobalQueue = usesGlobalQueue,
                    playbackStatus = playbackStatus,
                    playbackState = playbackState,
                    errorMessage = errorMessage,
                    legacyErrorCode = legacyErrorCode,
                    modifier = Modifier.padding(top = 4.dp)
                )

                SecondaryActionsRow(
                    isYouTubeMode = false,
                    onQueueClick = onToggleQueue,
                    onEndYouTubeSession = {}
                )

                LyricsSection(
                    state = lyricsState,
                    positionMs = currentPosition,
                    onRetry = onRetryLyrics,
                    onSeekTo = onSeek,
                    backgroundColor = lyricsCardColor,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

internal fun resolveCoverArtworkUrl(artwork: String?): String? =
    artwork?.trim()?.takeIf { it.isNotEmpty() }

@Composable
private fun CoverMediaStage(
    artwork: String?,
    title: String,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val artworkModel = resolveCoverArtworkUrl(artwork)

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(PlayerSurface),
        contentAlignment = Alignment.Center
    ) {
        if (artworkModel != null) {
            SubcomposeAsyncImage(
                model = artworkModel,
                contentDescription = "Capa de $title",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = { ArtworkFallback() },
                error = { ArtworkFallback() }
            )
        } else {
            ArtworkFallback()
        }
    }
}

@Composable
private fun TrackMetadata(
    title: String,
    artist: String,
    modifier: Modifier = Modifier,
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
    onDismissTrack: () -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.Start
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.basicMarquee(initialDelayMillis = 1500)
                )
            }

            if (artist.isNotBlank()) {
                Text(
                    text = artist,
                    color = PlayerMuted,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                )
            }
        }

        // X à esquerda
        IconButton(onClick = onDismissTrack) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Remover faixa da sessão",
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }

        // Coração à direita
        if (onToggleLike != null) {
            LikeHeartButton(
                isLiked = isLiked,
                onClick = onToggleLike,
                iconSize = 26.dp,
                touchSize = 44.dp,
                inactiveTint = Color.White.copy(alpha = 0.72f),
                activeTint = Color.White
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackProgress(
    sliderPosition: Float,
    durationMs: Long,
    positionMs: Long,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val maxValue = durationMs.coerceAtLeast(1L).toFloat()

    Slider(
        value = if (durationMs > 0L) {
            sliderPosition.coerceIn(0f, durationMs.toFloat())
        } else {
            0f
        },
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = 0f..maxValue,
        enabled = enabled,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.White,
            inactiveTrackColor = PlayerTrackInactive,
            disabledThumbColor = PlayerMuted,
            disabledActiveTrackColor = PlayerMuted,
            disabledInactiveTrackColor = PlayerTrackInactive
        ),
        thumb = {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .background(
                        color = if (enabled) Color.White else PlayerMuted,
                        shape = CircleShape
                    )
            )
        },
        track = { sliderState ->
            CompactSliderTrack(sliderState)
        },
        modifier = modifier.fillMaxWidth()
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = formatPlaybackTime(positionMs),
            color = PlayerMuted,
            fontSize = 12.sp
        )
        Text(
            text = formatPlaybackDuration(durationMs),
            color = PlayerMuted,
            fontSize = 12.sp
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactSliderTrack(sliderState: SliderState) {
    val fraction = sliderState.coercedValueAsFraction

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)

        drawRoundRect(
            color = PlayerTrackInactive,
            size = size,
            cornerRadius = radius
        )

        if (fraction > 0f) {
            drawRoundRect(
                color = Color.White,
                size = Size(size.width * fraction, size.height),
                cornerRadius = radius
            )
        }
    }
}

@Composable
private fun TransportControls(
    isPlaying: Boolean,
    playPauseEnabled: Boolean,
    shuffleEnabled: Boolean = false,
    onToggleShuffle: () -> Unit = {},
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggleShuffle) {
            Icon(
                imageVector = Icons.Default.Shuffle,
                contentDescription = "Aleatório",
                tint = if (shuffleEnabled) Color.White else PlayerMuted,
                modifier = Modifier.size(24.dp)
            )
        }

        IconButton(onClick = onPrevious) {
            Icon(
                imageVector = Icons.Default.SkipPrevious,
                contentDescription = "Faixa anterior",
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }

        IconButton(
            onClick = onTogglePlayPause,
            enabled = playPauseEnabled,
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(50))
                .background(if (playPauseEnabled) Color.White else PlayerSurface)
        ) {
            Icon(
                imageVector = if (isPlaying) {
                    Icons.Default.Pause
                } else {
                    Icons.Default.PlayArrow
                },
                contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                tint = if (playPauseEnabled) PlayerBackground else PlayerMuted,
                modifier = Modifier.size(34.dp)
            )
        }

        IconButton(onClick = onNext) {
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = "Próxima faixa",
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }

        IconButton(onClick = {}) {
            Icon(
                imageVector = Icons.Default.Timer,
                contentDescription = "Temporizador",
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun SecondaryActionsRow(
    isYouTubeMode: Boolean,
    onQueueClick: () -> Unit,
    onEndYouTubeSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = {}) {
            Icon(
                imageVector = Icons.Outlined.SpeakerGroup,
                contentDescription = "Dispositivos",
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {}) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = "Compartilhar",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (isYouTubeMode) {
                IconButton(onClick = onEndYouTubeSession) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Encerrar sessão do YouTube",
                        tint = Color.White
                    )
                }
            } else {
                IconButton(onClick = onQueueClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = "Abrir fila",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsSection(
    state: LyricsUiState,
    positionMs: Long,
    onRetry: () -> Unit,
    onSeekTo: ((Long) -> Unit)?,
    backgroundColor: Color = DEFAULT_ALBUM_ARTWORK_THEME.lyricsAccentColor,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(backgroundColor)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Letra",
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )

        when (state) {
            LyricsUiState.Idle,
            LyricsUiState.Unavailable -> {
                Text(
                    text = "Letra indisponível para esta faixa",
                    color = PlayerMuted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }

            LyricsUiState.Loading -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(14.dp)
                            .semantics {
                                contentDescription = "Carregando letras"
                            },
                        color = PlayerMuted,
                        strokeWidth = 2.dp
                    )

                    Spacer(Modifier.width(8.dp))

                    Text(
                        text = "Carregando letras…",
                        color = PlayerMuted,
                        fontSize = 13.sp
                    )
                }
            }

            is LyricsUiState.Error -> {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = state.message,
                        color = PlayerMuted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )

                    TextButton(
                        onClick = onRetry,
                        contentPadding = PaddingValues(
                            horizontal = 0.dp,
                            vertical = 2.dp
                        )
                    ) {
                        Text(
                            text = "Tentar novamente",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            is LyricsUiState.Loaded -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                ) {
                    LyricsLoadedContent(
                        state = state,
                        positionMs = positionMs,
                        onSeekTo = onSeekTo
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsLoadedContent(
    state: LyricsUiState.Loaded,
    positionMs: Long,
    onSeekTo: ((Long) -> Unit)?
) {
    if (!state.synced) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            state.lines.forEach { line ->
                Text(
                    text = line.text,
                    color = PlayerMuted,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { selected = false }
                        .padding(vertical = 2.dp)
                )
            }
        }
        return
    }

    val activeIndex = findActiveLyricIndex(state.lines, positionMs)
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (state.lines.isNotEmpty()) {
            listState.animateScrollToItem(
                activeIndex.coerceIn(0, state.lines.lastIndex)
            )
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        itemsIndexed(state.lines) { index, line ->
            key(index) {
                SyncedLyricLine(
                    text = line.text,
                    isActive = index == activeIndex,
                    seekPositionMs = lyricSeekPositionMs(line.timeSeconds),
                    onSeekTo = onSeekTo
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SyncedLyricLine(
    text: String,
    isActive: Boolean,
    seekPositionMs: Long?,
    onSeekTo: ((Long) -> Unit)?
) {
    val onClick: (() -> Unit)? = if (seekPositionMs != null && onSeekTo != null) {
        val positionMs = seekPositionMs
        val seekTo = onSeekTo
        { seekTo(positionMs) }
    } else {
        null
    }

    Text(
        text = text,
        color = if (isActive) Color.White else PlayerMuted,
        fontSize = if (isActive) 15.sp else 14.sp,
        lineHeight = if (isActive) 21.sp else 20.sp,
        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { selected = isActive }
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(vertical = 4.dp)
    )
}

internal fun lyricSeekPositionMs(timeSeconds: Double?): Long? {
    if (timeSeconds == null || !timeSeconds.isFinite() || timeSeconds < 0.0) {
        return null
    }

    return round(timeSeconds * 1000.0).toLong()
}

@Composable
private fun PlaybackStatusMessage(
    usesGlobalQueue: Boolean,
    playbackStatus: PlaybackStatus,
    playbackState: Int,
    errorMessage: String?,
    legacyErrorCode: Int?,
    modifier: Modifier = Modifier
) {
    val message = if (usesGlobalQueue) {
        when (playbackStatus) {
            PlaybackStatus.LOADING,
            PlaybackStatus.BUFFERING -> "Carregando…"

            PlaybackStatus.ERROR,
            PlaybackStatus.UNAVAILABLE -> {
                errorMessage?.ifBlank {
                    "Não foi possível reproduzir esta faixa"
                } ?: "Não foi possível reproduzir esta faixa"
            }

            PlaybackStatus.ENDED -> "Faixa concluída"
            else -> null
        }
    } else {
        when {
            playbackState == Player.STATE_BUFFERING -> "Carregando…"
            legacyErrorCode != null -> "Não foi possível reproduzir esta faixa"
            playbackState == Player.STATE_ENDED -> "Faixa concluída"
            else -> null
        }
    }

    if (message != null) {
        Text(
            text = message,
            color = PlayerMuted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun MediaPresentationSelector(
    selected: PlayerMediaPresentation,
    onSelect: (PlayerMediaPresentation) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(PlayerSurface)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlayerMediaPresentation.entries.forEach { option ->
            val isSelected = option == selected

            Text(
                text = option.label,
                color = if (isSelected) PlayerBackground else PlayerMuted,
                fontSize = 13.sp,
                fontWeight = if (isSelected) {
                    FontWeight.SemiBold
                } else {
                    FontWeight.Normal
                },
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (isSelected) Color.White else Color.Transparent
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(option) }
                    )
                    .padding(horizontal = 18.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun YouTubeMediaStage(
    presentation: PlayerMediaPresentation,
    artwork: String?,
    title: String,
    youTubeView: WebView?,
    sizing: YouTubeMediaStageSizing,
    onClipBoundsChanged: (Rect?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isClip = presentation == PlayerMediaPresentation.CLIP
    var videoBounds by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(isClip, videoBounds) {
        onClipBoundsChanged(
            if (isClip) {
                videoBounds?.takeIf {
                    it.width > 0f && it.height > 0f
                }
            } else {
                null
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(
                if (isClip) sizing.videoHeight else sizing.coverSize
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!isClip) {
            CoverMediaStage(
                artwork = artwork,
                title = title,
                size = sizing.coverSize
            )
        }

        // Mantém o WebView com dimensões reais fora da área visível quando em Capa,
        // evitando que o Chromium pause o iframe por viewport colapsado.
        PlayerVideoViewport(
            youTubeView = youTubeView,
            width = sizing.videoWidth,
            height = sizing.videoHeight,
            isVisible = isClip,
            onBoundsChanged = { videoBounds = it },
            modifier = Modifier.graphicsLayer {
                alpha = if (isClip) 1f else 0f
                translationX = if (isClip) 0f else 10_000f
            }
        )
    }
}

@Composable
private fun PlayerVideoViewport(
    youTubeView: WebView?,
    width: Dp,
    height: Dp,
    isVisible: Boolean,
    onBoundsChanged: (Rect) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(width, height)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
            .onGloballyPositioned { coordinates ->
                onBoundsChanged(coordinates.boundsInRoot())
            },
        contentAlignment = Alignment.Center
    ) {
        if (youTubeView != null) {
            key(youTubeView) {
                AndroidView(
                    factory = {
                        (youTubeView.parent as? ViewGroup)?.removeView(youTubeView)
                        youTubeView
                    },
                    update = { webView ->
                        webView.onResume()
                        webView.resumeTimers()
                        webView.visibility = View.VISIBLE

                        if (!isVisible) {
                            webView.requestLayout()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Box(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun YouTubeEmbedPlayerContent(
    track: YouTubeEmbedTrack?,
    artwork: String?,
    state: YouTubeEmbedPlaybackState,
    youTubeView: WebView?,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onEndYouTubeSession: () -> Unit,
    lyricsState: LyricsUiState,
    lyricsPositionMs: Long,
    onRetryLyrics: () -> Unit,
    lyricsCardColor: Color = DEFAULT_ALBUM_ARTWORK_THEME.lyricsAccentColor,
    onPresentationChanged: (Boolean) -> Unit = {},
    onClipBoundsChanged: (Rect?) -> Unit = {},
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val title = track?.title.orEmpty().ifBlank { "Faixa sem título" }
    val artist = track?.artist.orEmpty()
    val durationMs = state.durationMs?.takeIf { it > 0L } ?: 0L

    val positionMs = if (durationMs > 0L) {
        state.positionMs.coerceIn(0L, durationMs)
    } else {
        state.positionMs.coerceAtLeast(0L)
    }

    val canSeek = durationMs > 0L && state.status in setOf(
        YouTubeEmbedPlaybackStatus.READY,
        YouTubeEmbedPlaybackStatus.PLAYING,
        YouTubeEmbedPlaybackStatus.PAUSED,
        YouTubeEmbedPlaybackStatus.BUFFERING,
        YouTubeEmbedPlaybackStatus.ENDED
    )

    val isPlaying = state.status == YouTubeEmbedPlaybackStatus.PLAYING

    val isPlayPauseEnabled = state.status in setOf(
        YouTubeEmbedPlaybackStatus.READY,
        YouTubeEmbedPlaybackStatus.PLAYING,
        YouTubeEmbedPlaybackStatus.PAUSED,
        YouTubeEmbedPlaybackStatus.BUFFERING,
        YouTubeEmbedPlaybackStatus.ENDED,
        YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED
    )

    var presentation by rememberSaveable {
        mutableStateOf(initialMediaPresentation())
    }
    var resumeAfterPresentationSwitch by remember {
        mutableStateOf(false)
    }
    var shuffleEnabled by rememberSaveable {
        mutableStateOf(false)
    }

    LaunchedEffect(presentation) {
        onPresentationChanged(presentation == PlayerMediaPresentation.CLIP)

        if (resumeAfterPresentationSwitch && isPlaying) {
            delay(180L)
            youTubeView?.onResume()
            youTubeView?.resumeTimers()
            onPlay()
        }

        resumeAfterPresentationSwitch = false
    }

    var sliderPosition by remember(track?.mediaId) {
        mutableFloatStateOf(positionMs.toFloat())
    }
    var isSeeking by remember(track?.mediaId) {
        mutableStateOf(false)
    }

    LaunchedEffect(track?.mediaId, positionMs, isSeeking) {
        if (!isSeeking) sliderPosition = positionMs.toFloat()
    }

    BoxWithConstraints(modifier = modifier) {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = maxWidth,
            availableHeight = maxHeight
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 4.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            MediaPresentationSelector(
                selected = presentation,
                onSelect = { nextPresentation ->
                    if (nextPresentation != presentation) {
                        resumeAfterPresentationSwitch = isPlaying
                        presentation = nextPresentation
                    }
                },
                modifier = Modifier.padding(bottom = 12.dp)
            )

            YouTubeMediaStage(
                presentation = presentation,
                artwork = artwork,
                title = title,
                youTubeView = youTubeView,
                sizing = sizing,
                onClipBoundsChanged = onClipBoundsChanged,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(18.dp))

            TrackMetadata(
                title = title,
                artist = artist,
                isLiked = isLiked,
                onToggleLike = onToggleLike,
                onDismissTrack = onNext
            )

            PlaybackProgress(
                sliderPosition = sliderPosition,
                durationMs = durationMs,
                positionMs = positionMs,
                enabled = canSeek,
                onValueChange = {
                    isSeeking = true
                    sliderPosition = it
                },
                onValueChangeFinished = {
                    if (canSeek) {
                        onSeekTo(sliderPosition.toLong())
                    }
                    isSeeking = false
                },
                modifier = Modifier.padding(top = 12.dp)
            )

            TransportControls(
                isPlaying = isPlaying,
                playPauseEnabled = isPlayPauseEnabled,
                shuffleEnabled = shuffleEnabled,
                onToggleShuffle = { shuffleEnabled = !shuffleEnabled },
                onPrevious = onPrevious,
                onTogglePlayPause = {
                    if (isPlaying) onPause() else onPlay()
                },
                onNext = onNext,
                modifier = Modifier.padding(top = 8.dp)
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = formatYouTubeStatusText(state.status, state.error),
                color = PlayerMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            SecondaryActionsRow(
                isYouTubeMode = true,
                onQueueClick = {},
                onEndYouTubeSession = onEndYouTubeSession
            )

            LyricsSection(
                state = lyricsState,
                positionMs = lyricsPositionMs,
                onRetry = onRetryLyrics,
                onSeekTo = onSeekTo,
                backgroundColor = lyricsCardColor,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

internal fun formatYouTubeStatusText(
    status: YouTubeEmbedPlaybackStatus,
    error: YouTubeEmbedPlaybackError?
): String = when (status) {
    YouTubeEmbedPlaybackStatus.UNINITIALIZED,
    YouTubeEmbedPlaybackStatus.INITIALIZING -> "Inicializando player…"

    YouTubeEmbedPlaybackStatus.LOADING -> "Carregando vídeo…"
    YouTubeEmbedPlaybackStatus.READY -> "Pronto para reprodução"
    YouTubeEmbedPlaybackStatus.PLAYING -> "Reproduzindo"
    YouTubeEmbedPlaybackStatus.PAUSED -> "Pausado"
    YouTubeEmbedPlaybackStatus.BUFFERING -> "Carregando…"
    YouTubeEmbedPlaybackStatus.ENDED -> "Faixa concluída"
    YouTubeEmbedPlaybackStatus.UNAVAILABLE -> "Vídeo indisponível"

    YouTubeEmbedPlaybackStatus.EMBED_DISABLED ->
        "Este vídeo não permite reprodução incorporada"

    YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED ->
        "Reprodução automática bloqueada. Toque no player para iniciar"

    YouTubeEmbedPlaybackStatus.ERROR -> when (error?.kind) {
        YouTubeEmbedPlaybackErrorKind.INVALID_VIDEO_ID ->
            "Vídeo inválido para reprodução"

        YouTubeEmbedPlaybackErrorKind.VIDEO_UNAVAILABLE ->
            "Vídeo indisponível"

        YouTubeEmbedPlaybackErrorKind.EMBED_DISABLED ->
            "Este vídeo não permite reprodução incorporada"

        YouTubeEmbedPlaybackErrorKind.CLIENT_IDENTIFICATION_MISSING ->
            "Falha de identificação do player incorporado"

        YouTubeEmbedPlaybackErrorKind.PROGRAMMATIC_PLAYBACK_BLOCKED ->
            "Reprodução automática bloqueada. Toque no player para iniciar"

        YouTubeEmbedPlaybackErrorKind.INITIALIZATION_TIMEOUT ->
            "Tempo esgotado ao inicializar o player"

        YouTubeEmbedPlaybackErrorKind.NETWORK_UNAVAILABLE ->
            "Sem conexão para carregar o player do YouTube"

        YouTubeEmbedPlaybackErrorKind.INITIALIZATION_FAILED,
        YouTubeEmbedPlaybackErrorKind.PAGE_LOAD_FAILED,
        YouTubeEmbedPlaybackErrorKind.PLAYER_ERROR,
        null -> "Não foi possível reproduzir este vídeo"
    }
}

@Composable
private fun QueueTrackRow(
    title: String?,
    artist: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) Color(0xFF2B1A1B) else PlayerSurface
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Text(
            text = title.orEmpty().ifBlank { "Faixa sem título" },
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        artist?.takeIf(String::isNotBlank)?.let {
            Text(
                text = it,
                color = PlayerMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EmptyPlayerState(
    message: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        ArtworkFallback()
        Spacer(Modifier.height(16.dp))
        Text(
            text = message,
            color = PlayerMuted,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun ArtworkFallback() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = PlayerMuted,
            modifier = Modifier.size(54.dp)
        )
    }
}

internal fun formatPlaybackTime(positionMs: Long): String {
    if (positionMs <= 0L) return "0:00"

    val seconds = positionMs / 1_000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

internal fun formatPlaybackDuration(durationMs: Long): String =
    if (durationMs <= 0L) {
        "--:--"
    } else {
        formatPlaybackTime(durationMs)
    }