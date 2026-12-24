package com.paulolevill.listen.mobile.ui.player

import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import coil3.compose.SubcomposeAsyncImage
import com.paulolevill.listen.mobile.playback.PlaybackController
import com.paulolevill.listen.mobile.playback.PlaybackQueue
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.PlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackError
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackErrorKind
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackState
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack

private val PlayerBackground = Color(0xFF141416)
private val PlayerSurface = Color(0xFF222226)
private val PlayerMuted = Color(0xFFA1A1AA)

@Composable
fun FullPlayerScreen(
    controller: PlaybackController?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    isYouTubeMode: Boolean = false,
    youTubeTrack: YouTubeEmbedTrack? = null,
    youTubeState: YouTubeEmbedPlaybackState? = null,
    youTubeView: WebView? = null,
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
    onSeek: (Long) -> Unit = {}
) {
    var showingQueue by remember { mutableStateOf(false) }
    val usesGlobalQueue = currentQueueItem != null || globalQueue.isNotEmpty()
    val queueRevision = controller?.queueRevision?.intValue ?: 0
    val controllerQueue = remember(controller, queueRevision) { controller?.queueItems().orEmpty() }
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
    val isPlaying = if (usesGlobalQueue) globalIsPlaying else controller?.isPlaying?.value == true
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
    val album = if (usesGlobalQueue) {
        currentQueueItem?.album.orEmpty()
    } else {
        controller?.currentAlbum?.value.orEmpty()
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
    val currentKey: Any? = if (usesGlobalQueue) currentQueueItem?.itemId else activeIndex

    BackHandler(enabled = true) {
        if (!isYouTubeMode && showingQueue) showingQueue = false else onClose()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PlayerBackground)
            .padding(horizontal = 24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                if (!isYouTubeMode && showingQueue) showingQueue = false else onClose()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
            }
            Text(
                text = if (!isYouTubeMode && showingQueue) "Fila de reprodução" else "Tocando agora",
                modifier = Modifier.weight(1f),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (isYouTubeMode) {
                IconButton(onClick = onYouTubeEndSession) {
                    Icon(Icons.Default.Close, contentDescription = "Encerrar sessão do YouTube", tint = Color.White)
                }
            } else {
                IconButton(onClick = { showingQueue = !showingQueue }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Abrir fila", tint = Color.White)
                }
            }
        }

        if (isYouTubeMode) {
            YouTubeEmbedPlayerContent(
                track = youTubeState?.track ?: youTubeTrack,
                state = youTubeState ?: YouTubeEmbedPlaybackState(track = youTubeTrack),
                youTubeView = youTubeView,
                onPlay = onYouTubePlay,
                onPause = onYouTubePause,
                onSeekTo = onYouTubeSeekTo,
                onPrevious = onSkipPrevious,
                onNext = onSkipNext,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else if (showingQueue) {
            if (usesGlobalQueue) {
                if (globalQueue.isEmpty()) {
                    EmptyPlayerState("A fila está vazia")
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
                EmptyPlayerState("A fila está vazia")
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
        } else if (!hasCurrentItem) {
            EmptyPlayerState("Nenhuma faixa selecionada")
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(PlayerSurface),
                    contentAlignment = Alignment.Center
                ) {
                    if (!artwork.isNullOrBlank()) {
                        SubcomposeAsyncImage(
                            model = artwork,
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

                Spacer(Modifier.height(28.dp))
                Text(
                    text = title.ifBlank { "Faixa sem título" },
                    color = Color.White,
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
                if (artist.isNotBlank()) {
                    Text(
                        text = artist,
                        color = PlayerMuted,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 5.dp)
                    )
                }
                if (album.isNotBlank()) {
                    Text(
                        text = album,
                        color = PlayerMuted.copy(alpha = 0.8f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 3.dp)
                    )
                }

                var sliderPosition by remember(currentKey) {
                    mutableFloatStateOf(currentPosition.toFloat())
                }
                var isSeeking by remember(currentKey) { mutableStateOf(false) }
                LaunchedEffect(currentKey, currentPosition, isSeeking) {
                    if (!isSeeking) sliderPosition = currentPosition.toFloat()
                }
                Slider(
                    value = sliderPosition.coerceIn(0f, duration.coerceAtLeast(1L).toFloat()),
                    onValueChange = {
                        isSeeking = true
                        sliderPosition = it
                    },
                    onValueChangeFinished = {
                        if (duration > 0L && currentPosition >= 0L) {
                            if (usesGlobalQueue) {
                                onSeek(sliderPosition.toLong())
                            } else {
                                controller?.seekTo(sliderPosition.toLong())
                            }
                        }
                        isSeeking = false
                    },
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    enabled = duration > 0L && currentPosition >= 0L,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatPlaybackTime(currentPosition), color = PlayerMuted, fontSize = 12.sp)
                    Text(formatPlaybackDuration(duration), color = PlayerMuted, fontSize = 12.sp)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        if (usesGlobalQueue) onSkipPrevious() else controller?.skipToPrevious()
                    }) {
                        Icon(Icons.Default.SkipPrevious, "Faixa anterior", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(
                        onClick = {
                            if (usesGlobalQueue) onTogglePlayPause() else controller?.togglePlayPause()
                        },
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .size(64.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF6E1315))
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = {
                        if (usesGlobalQueue) onSkipNext() else controller?.skipToNext()
                    }) {
                        Icon(Icons.Default.SkipNext, "Próxima faixa", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                }
                if (usesGlobalQueue) {
                    when (playbackStatus) {
                        PlaybackStatus.LOADING,
                        PlaybackStatus.BUFFERING ->
                            Text("Carregando…", color = PlayerMuted, fontSize = 12.sp)
                        PlaybackStatus.ERROR,
                        PlaybackStatus.UNAVAILABLE ->
                            Text(
                                errorMessage?.ifBlank { "Não foi possível reproduzir esta faixa" }
                                    ?: "Não foi possível reproduzir esta faixa",
                                color = PlayerMuted,
                                fontSize = 12.sp
                            )
                        PlaybackStatus.ENDED ->
                            Text("Faixa concluída", color = PlayerMuted, fontSize = 12.sp)
                        else -> Unit
                    }
                } else {
                    when {
                        playbackState == Player.STATE_BUFFERING -> Text("Carregando…", color = PlayerMuted, fontSize = 12.sp)
                        controller?.playbackErrorCode?.value != null -> Text("Não foi possível reproduzir esta faixa", color = PlayerMuted, fontSize = 12.sp)
                        playbackState == Player.STATE_ENDED -> Text("Faixa concluída", color = PlayerMuted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTubeEmbedPlayerContent(
    track: YouTubeEmbedTrack?,
    state: YouTubeEmbedPlaybackState,
    youTubeView: WebView?,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = track?.title.orEmpty().ifBlank { "Faixa sem título" }
    val artist = track?.artist.orEmpty()
    val album = track?.album.orEmpty()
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

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minWidth = 200.dp, minHeight = 200.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val targetHeight = (maxWidth * 9f / 16f).coerceAtLeast(200.dp)
            if (youTubeView != null) {
                key(youTubeView) {
                    AndroidView(
                        factory = {
                            (youTubeView.parent as? ViewGroup)?.removeView(youTubeView)
                            youTubeView
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(targetHeight)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(targetHeight)
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        if (artist.isNotBlank()) {
            Text(
                text = artist,
                color = PlayerMuted,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 5.dp)
            )
        }
        if (album.isNotBlank()) {
            Text(
                text = album,
                color = PlayerMuted.copy(alpha = 0.8f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 3.dp)
            )
        }

        var sliderPosition by remember(track?.mediaId) {
            mutableFloatStateOf(positionMs.toFloat())
        }
        var isSeeking by remember(track?.mediaId) { mutableStateOf(false) }
        LaunchedEffect(track?.mediaId, positionMs, isSeeking) {
            if (!isSeeking) sliderPosition = positionMs.toFloat()
        }
        Slider(
            value = if (durationMs > 0L) {
                sliderPosition.coerceIn(0f, durationMs.toFloat())
            } else {
                0f
            },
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
            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
            enabled = canSeek,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatPlaybackTime(positionMs), color = PlayerMuted, fontSize = 12.sp)
            Text(formatPlaybackDuration(durationMs), color = PlayerMuted, fontSize = 12.sp)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.Default.SkipPrevious, "Faixa anterior", tint = Color.White, modifier = Modifier.size(34.dp))
            }
            IconButton(
                onClick = { if (isPlaying) onPause() else onPlay() },
                enabled = isPlayPauseEnabled,
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .size(64.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (isPlayPauseEnabled) Color(0xFF6E1315) else PlayerSurface
                    )
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                    tint = if (isPlayPauseEnabled) Color.White else PlayerMuted,
                    modifier = Modifier.size(36.dp)
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Default.SkipNext, "Próxima faixa", tint = Color.White, modifier = Modifier.size(34.dp))
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = formatYouTubeStatusText(state.status, state.error),
            color = PlayerMuted,
            fontSize = 12.sp
        )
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
    YouTubeEmbedPlaybackStatus.EMBED_DISABLED -> "Este vídeo não permite reprodução incorporada"
    YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED ->
        "Reprodução automática bloqueada. Toque no player para iniciar"
    YouTubeEmbedPlaybackStatus.ERROR -> when (error?.kind) {
        YouTubeEmbedPlaybackErrorKind.INVALID_VIDEO_ID -> "Vídeo inválido para reprodução"
        YouTubeEmbedPlaybackErrorKind.VIDEO_UNAVAILABLE -> "Vídeo indisponível"
        YouTubeEmbedPlaybackErrorKind.EMBED_DISABLED -> "Este vídeo não permite reprodução incorporada"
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
            .background(if (selected) Color(0xFF2B1A1B) else PlayerSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Text(
            title.orEmpty().ifBlank { "Faixa sem título" },
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        artist?.takeIf(String::isNotBlank)?.let {
            Text(it, color = PlayerMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EmptyPlayerState(message: String) {
    Column(
        modifier = Modifier
            .fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        ArtworkFallback()
        Spacer(Modifier.height(16.dp))
        Text(message, color = PlayerMuted, fontSize = 14.sp)
    }
}

@Composable
private fun ArtworkFallback() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.MusicNote, contentDescription = null, tint = PlayerMuted, modifier = Modifier.size(54.dp))
    }
}

internal fun formatPlaybackTime(positionMs: Long): String {
    if (positionMs <= 0L) return "0:00"
    val seconds = positionMs / 1_000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

internal fun formatPlaybackDuration(durationMs: Long): String =
    if (durationMs <= 0L) "--:--" else formatPlaybackTime(durationMs)
