
package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.R
import coil3.compose.SubcomposeAsyncImage
import com.paulolevill.listen.mobile.playback.PlaybackController
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import com.paulolevill.listen.mobile.ui.theme.AlbumArtworkTheme
import com.paulolevill.listen.mobile.ui.theme.DEFAULT_ALBUM_ARTWORK_THEME

@Composable
fun MiniPlayer(
    controller: PlaybackController,
    onPlayPause: () -> Unit,
    onClick: () -> Unit,
    onSkipPrevious: () -> Unit = {},
    onSkipNext: () -> Unit = {},
    artworkTheme: AlbumArtworkTheme = DEFAULT_ALBUM_ARTWORK_THEME,
    modifier: Modifier = Modifier
) {
    val position = controller.currentPosition.value
    val duration = controller.duration.value
    MiniPlayerContent(
        title = controller.currentTitle.value.ifBlank { "Faixa sem título" },
        artist = controller.currentArtist.value,
        artwork = controller.currentArtworkUri.value,
        isPlaying = controller.isPlaying.value,
        progress = if (duration > 0L) position.toFloat() / duration.toFloat() else 0f,
        onPlayPause = onPlayPause,
        onSkipPrevious = onSkipPrevious,
        onSkipNext = onSkipNext,
        onClick = onClick,
        artworkTheme = artworkTheme,
        modifier = modifier
    )
}

@Composable
fun QueueMiniPlayer(
    title: String?,
    artist: String?,
    artworkUri: String?,
    isPlaying: Boolean,
    positionMs: Long?,
    durationMs: Long?,
    onPlayPause: () -> Unit,
    onClick: () -> Unit,
    onSkipPrevious: () -> Unit = {},
    onSkipNext: () -> Unit = {},
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
    artworkTheme: AlbumArtworkTheme = DEFAULT_ALBUM_ARTWORK_THEME,
    modifier: Modifier = Modifier
) {
    val progress = if (durationMs != null && durationMs > 0L && positionMs != null) {
        positionMs.toFloat() / durationMs.toFloat()
    } else {
        0f
    }
    MiniPlayerContent(
        title = title.orEmpty().ifBlank { "Faixa sem título" },
        artist = artist.orEmpty(),
        artwork = artworkUri,
        isPlaying = isPlaying,
        progress = progress,
        onPlayPause = onPlayPause,
        onSkipPrevious = onSkipPrevious,
        onSkipNext = onSkipNext,
        onClick = onClick,
        isLiked = isLiked,
        onToggleLike = onToggleLike,
        artworkTheme = artworkTheme,
        modifier = modifier
    )
}

@Composable
private fun MiniPlayerContent(
    title: String,
    artist: String,
    artwork: String?,
    isPlaying: Boolean,
    progress: Float,
    onPlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onClick: () -> Unit,
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
    artworkTheme: AlbumArtworkTheme = DEFAULT_ALBUM_ARTWORK_THEME,
    modifier: Modifier = Modifier
) {
    val backgroundColor by animateColorAsState(
        targetValue = artworkTheme.lyricsAccentColor,
        animationSpec = tween(durationMillis = 360),
        label = "miniPlayerBg"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(backgroundColor)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 10.dp,
                    vertical = 7.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                if (!artwork.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = artwork,
                        contentDescription = "Capa de $title",
                        modifier = Modifier.size(38.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = artist,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (onToggleLike != null) {
                LikeHeartButton(
                    isLiked = isLiked,
                    onClick = onToggleLike,
                    iconSize = 18.dp,
                    touchSize = 32.dp,
                    inactiveTint = Color.White.copy(alpha = 0.72f),
                    activeTint = Color.White
                )
            }

            MiniPlayerTransportControls(
                isPlaying = isPlaying,
                onPlayPause = onPlayPause,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(Color.White.copy(alpha = 0.22f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(2.dp)
                    .background(Color.White)
            )
        }
    }
}

@Composable
fun YouTubeMiniPlayer(
    track: YouTubeEmbedTrack,
    onClick: () -> Unit,
    isPlaying: Boolean = false,
    onPlayPause: () -> Unit = {},
    onSkipPrevious: () -> Unit = {},
    onSkipNext: () -> Unit = {},
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
    artworkTheme: AlbumArtworkTheme = DEFAULT_ALBUM_ARTWORK_THEME,
    modifier: Modifier = Modifier
) {
    val title = track.title.orEmpty().ifBlank { "Faixa sem título" }
    val artist = track.artist.orEmpty()
    val artwork = track.artworkUrl
    val backgroundColor by animateColorAsState(
        targetValue = artworkTheme.lyricsAccentColor,
        animationSpec = tween(durationMillis = 360),
        label = "youTubeMiniPlayerBg"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(backgroundColor)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 10.dp,
                    vertical = 7.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                if (!artwork.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = artwork,
                        contentDescription = "Capa de $title",
                        modifier = Modifier.size(38.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = artist.ifBlank { "YouTube" },
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (onToggleLike != null) {
                LikeHeartButton(
                    isLiked = isLiked,
                    onClick = onToggleLike,
                    iconSize = 18.dp,
                    touchSize = 32.dp,
                    inactiveTint = Color.White.copy(alpha = 0.72f),
                    activeTint = Color.White
                )
            }

            MiniPlayerTransportControls(
                isPlaying = isPlaying,
                onPlayPause = onPlayPause,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext
            )
        }
    }
}

@Composable
private fun MiniPlayerTransportControls(
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onSkipPrevious,
            modifier = Modifier.size(38.dp),
            interactionSource = remember {
                MutableInteractionSource()
            }
        ) {
            Icon(
                imageVector = Icons.Default.SkipPrevious,
                contentDescription = "Faixa anterior",
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }

        IconButton(
            onClick = onPlayPause,
            modifier = Modifier.size(38.dp),
            interactionSource = remember {
                MutableInteractionSource()
            }
        ) {
            Icon(
                painter = painterResource(
                    id = if (isPlaying) {
                        R.drawable.ic_pause
                    } else {
                        R.drawable.ic_play
                    }
                ),
                contentDescription = if (isPlaying) {
                    "Pausar"
                } else {
                    "Reproduzir"
                },
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(
            onClick = onSkipNext,
            modifier = Modifier.size(38.dp),
            interactionSource = remember {
                MutableInteractionSource()
            }
        ) {
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = "Próxima faixa",
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
