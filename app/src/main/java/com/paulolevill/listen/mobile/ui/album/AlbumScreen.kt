package com.paulolevill.listen.mobile.ui.album

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import coil3.compose.SubcomposeAsyncImage
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.data.likes.LikedTracksState
import com.paulolevill.listen.mobile.data.remote.AlbumUiState
import com.paulolevill.listen.mobile.data.remote.CatalogAlbumRepository
import com.paulolevill.listen.mobile.data.remote.loadAlbumUiState
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import com.paulolevill.listen.mobile.ui.theme.ListenBackground
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurface
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurfaceVariant
import com.paulolevill.listen.mobile.ui.theme.ListenSurface
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceContainer
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceHigh
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceLow

@Composable
fun AlbumScreen(
    album: RecommendedAlbumResponse,
    onBack: () -> Unit,
    onTrackClick: (com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack) -> Unit = {},
    onPlayAlbum: (List<com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack>) -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val repository = remember { CatalogAlbumRepository() }
    var state by remember(album) {
        mutableStateOf<AlbumUiState>(AlbumUiState.Idle)
    }
    var retryNonce by remember(album) {
        mutableIntStateOf(0)
    }
    var loadedTracks by remember(album) {
        mutableStateOf<List<YouTubeCatalogTrack>>(album.tracks)
    }

    LaunchedEffect(album, retryNonce) {
        val source = albumTracklistSource(album)
        if (source == null) {
            if (album.tracksLoaded && album.tracks.isNotEmpty()) {
                state = AlbumUiState.Loaded(
                    AlbumTracklistResponse(
                        status = "complete",
                        expectedTracks = album.tracks.size,
                        tracks = album.tracks
                    )
                )
                loadedTracks = album.tracks
            } else if (!album.artist.isNullOrBlank() && !album.title.isNullOrBlank()) {
                state = AlbumUiState.Loading
                when (val result = repository.resolveAlbumTracks(album.artist, album.title)) {
                    is ApiResult.Success -> {
                        val tracklist = result.data
                        if (tracklist.tracks.isEmpty()) {
                            state = AlbumUiState.Empty
                        } else {
                            state = AlbumUiState.Loaded(tracklist)
                            loadedTracks = tracklist.tracks
                        }
                    }
                    else -> state = AlbumUiState.Error("Não foi possível carregar a tracklist.")
                }
            } else {
                state = AlbumUiState.Empty
            }
        } else {
            state = AlbumUiState.Loading
            val result = repository.loadAlbumUiState(
                provider = source.first,
                albumId = source.second,
                artist = album.artist,
                album = album.title
            )
            state = result
            loadedTracks = (result as? AlbumUiState.Loaded)?.tracklist?.tracks ?: emptyList()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ListenBackground)
    ) {
        AlbumTopBar(onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            AlbumHeader(album = album)
            Spacer(modifier = Modifier.height(24.dp))

            when (val current = state) {
                AlbumUiState.Idle,
                AlbumUiState.Loading -> AlbumLoadingContent()

                is AlbumUiState.Error -> AlbumErrorContent(
                    message = current.message,
                    onRetry = { retryNonce++ }
                )

                AlbumUiState.Empty -> AlbumEmptyContent()

                is AlbumUiState.Loaded -> {
                    if (current.tracklist.status == "partial") {
                        AlbumPartialNotice()
                    }
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ListenSurfaceHigh)
                            .clickable {
                                onPlayAlbum(loadedTracks)
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Tocar álbum",
                            color = ListenOnSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    AlbumTrackList(
                        tracks = current.tracklist.tracks,
                        onTrackClick = onTrackClick,
                        albumArtworkUrl = album.artworkUrl,
                        likedTracksState = likedTracksState,
                        onToggleLike = onToggleLike
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AlbumTopBar(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ListenSurface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 12.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Voltar",
                    tint = ListenOnSurface,
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = "Álbum",
                color = ListenOnSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun AlbumHeader(album: RecommendedAlbumResponse) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
         ) {
            val artworkModel = album.artworkUrl.trim().takeIf { it.isNotEmpty() }
            if (artworkModel != null) {
                SubcomposeAsyncImage(
                    model = artworkModel,
                    contentDescription = "Capa do álbum ${album.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = initials(album.title),
                    color = ListenOnSurfaceVariant,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.title.ifBlank { "Álbum sem título" },
                color = ListenOnSurface,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = album.artist.ifBlank { "Artista desconhecido" },
                color = ListenOnSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (album.trackCount > 0) {
                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "${album.trackCount} faixas",
                    color = ListenOnSurfaceVariant,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun AlbumLoadingContent() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                color = ListenOnSurface,
                strokeWidth = 2.dp
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Carregando faixas...",
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun AlbumErrorContent(
    message: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        AlbumMessageCard(
            title = "Não foi possível carregar as faixas",
            body = message,
            actionLabel = "Tentar novamente",
            onAction = onRetry
        )
    }
}

@Composable
private fun AlbumEmptyContent() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Nenhuma faixa disponível",
                color = ListenOnSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Não encontramos faixas para este álbum.",
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun AlbumPartialNotice() {
    Text(
        text = "Algumas faixas podem estar indisponíveis.",
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 10.dp),
        color = ListenOnSurfaceVariant,
        fontSize = 11.sp
    )
}

@Composable
private fun AlbumTrackList(
    tracks: List<YouTubeCatalogTrack>,
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    albumArtworkUrl: String = "",
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        tracks.forEachIndexed { index, track ->
            AlbumTrackRow(
                position = index + 1,
                track = track,
                onClick = { onTrackClick(track) },
                albumArtworkUrl = albumArtworkUrl,
                isLiked = likedTracksState.isLiked(track),
                onToggleLike = onToggleLike?.let { callback -> { callback(track) } }
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AlbumTrackRow(
    position: Int,
    track: YouTubeCatalogTrack,
    onClick: () -> Unit = {},
    albumArtworkUrl: String = "",
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            val artworkModel = (track.artworkUrl.takeIf { it.isNotBlank() }
                ?: albumArtworkUrl.takeIf { it.isNotBlank() })
            if (artworkModel != null) {
                SubcomposeAsyncImage(
                    model = artworkModel,
                    contentDescription = "Capa da faixa ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = (track.trackNumber ?: position).toString(),
                    color = ListenOnSurfaceVariant,
                    fontSize = 12.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Faixa sem título" },
                color = ListenOnSurface,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(3.dp))

            Text(
                text = track.artist.ifBlank { "Artista desconhecido" },
                color = ListenOnSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = formatTrackDuration(track.durationSeconds),
            color = ListenOnSurfaceVariant,
            fontSize = 11.sp
        )

        if (onToggleLike != null) {
            LikeHeartButton(
                isLiked = isLiked,
                onClick = onToggleLike,
                iconSize = 17.dp,
                touchSize = 30.dp,
                inactiveTint = ListenOnSurfaceVariant
            )
        }
    }
}

@Composable
private fun AlbumMessageCard(
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ListenSurfaceLow)
            .padding(horizontal = 20.dp, vertical = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                color = ListenOnSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(7.dp))

            Text(
                text = body,
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(ListenSurfaceHigh)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = actionLabel,
                    color = ListenOnSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

internal fun formatTrackDuration(seconds: Int): String {
    if (seconds <= 0) return "--:--"
    val minutes = seconds / 60
    val remainderSeconds = seconds % 60
    val paddedSeconds = if (remainderSeconds < 10) "0$remainderSeconds" else "$remainderSeconds"
    return "$minutes:$paddedSeconds"
}

internal fun albumTracklistSource(album: RecommendedAlbumResponse): Pair<String, String>? {
    val provider = album.sourceProvider?.trim()
    val albumId = album.sourceAlbumId?.trim()
    return if (provider.isNullOrEmpty() || albumId.isNullOrEmpty()) {
        null
    } else {
        provider to albumId
    }
}

private fun initials(label: String): String {
    return label.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "•" }
}
