package com.paulolevill.listen.mobile.ui.artist

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.paulolevill.listen.mobile.data.likes.LikedTracksState
import com.paulolevill.listen.mobile.data.remote.ArtistProfileUiState
import com.paulolevill.listen.mobile.data.remote.CatalogArtistRepository
import com.paulolevill.listen.mobile.data.remote.DiscographyUiState
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.remote.loadArtistDiscographyUiState
import com.paulolevill.listen.mobile.data.remote.loadArtistProfileUiState
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import com.paulolevill.listen.mobile.ui.theme.ListenBackground
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurface
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurfaceVariant
import com.paulolevill.listen.mobile.ui.theme.ListenSurface
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceContainer
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceHigh
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceLow
import java.net.URI
import kotlinx.coroutines.launch

@Composable
fun ArtistScreen(
    artist: ArtistCardDto,
    onBack: () -> Unit,
    onCatalogAlbumClick: (RecommendedAlbumResponse) -> Unit = {},
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    onRelatedArtistClick: (ArtistCardDto) -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val repository = remember { CatalogArtistRepository() }
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val collapseThresholdPx = with(density) { 210.dp.toPx() }

    var state by remember(artist.name) {
        mutableStateOf<ArtistProfileUiState>(ArtistProfileUiState.Idle)
    }

    LaunchedEffect(artist.name) {
        state = ArtistProfileUiState.LoadingProfile
        state = repository.loadArtistProfileUiState(artist.name)
    }

    fun retryProfile() {
        coroutineScope.launch {
            state = ArtistProfileUiState.LoadingProfile
            state = repository.loadArtistProfileUiState(artist.name)
        }
    }

    fun retryDiscography() {
        val current = state as? ArtistProfileUiState.ProfileLoaded ?: return
        coroutineScope.launch {
            state = current.copy(discography = DiscographyUiState.Loading)
            val discography = repository.loadArtistDiscographyUiState(artist.name)
            val latest = state as? ArtistProfileUiState.ProfileLoaded
            if (latest != null && latest.profile == current.profile) {
                state = latest.copy(discography = discography)
            }
        }
    }

    val currentLoaded = state as? ArtistProfileUiState.ProfileLoaded
    val showCollapsedTitle by remember(currentLoaded) {
        derivedStateOf {
            currentLoaded != null && scrollState.value > collapseThresholdPx
        }
    }
    val topBarTitle = currentLoaded?.profile?.name?.ifBlank { artist.name } ?: artist.name

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ListenBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
        ) {
            when (val current = state) {
                ArtistProfileUiState.Idle,
                ArtistProfileUiState.LoadingProfile -> {
                    Spacer(modifier = Modifier.height(76.dp))
                    ArtistLoadingContent()
                }

                is ArtistProfileUiState.Error -> {
                    Spacer(modifier = Modifier.height(76.dp))
                    ArtistErrorContent(
                        message = current.message,
                        onRetry = { retryProfile() }
                    )
                }

                is ArtistProfileUiState.ProfileLoaded -> {
                    ArtistHeroHeader(profile = current.profile)
                    Spacer(modifier = Modifier.height(22.dp))
                    PopularTracksSection(
                        tracks = current.profile.topTracks,
                        onTrackClick = onTrackClick,
                        likedTracksState = likedTracksState,
                        onToggleLike = onToggleLike
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    DiscographySection(
                        state = current.discography,
                        onRetry = { retryDiscography() },
                        onAlbumClick = onCatalogAlbumClick
                    )
                    if (current.profile.singles.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(24.dp))
                        SinglesSection(
                            tracks = current.profile.singles,
                            onTrackClick = onTrackClick,
                            likedTracksState = likedTracksState,
                            onToggleLike = onToggleLike
                        )
                    }
                    if (current.profile.relatedArtists.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(24.dp))
                        RelatedArtistsSection(
                            artists = current.profile.relatedArtists,
                            onArtistClick = onRelatedArtistClick
                        )
                    }
                    Spacer(modifier = Modifier.height(36.dp))
                }
            }
        }

        ArtistOverlayTopBar(
            title = topBarTitle,
            showTitle = showCollapsedTitle,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

@Composable
private fun ArtistOverlayTopBar(
    title: String,
    showTitle: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val barBackground by animateColorAsState(
        targetValue = if (showTitle) ListenSurface else Color.Transparent,
        label = "artist_topbar_bg"
    )
    val titleColor by animateColorAsState(
        targetValue = if (showTitle) ListenOnSurface else Color.Transparent,
        label = "artist_topbar_title"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(barBackground)
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    if (showTitle) Color.Transparent
                    else ListenBackground.copy(alpha = 0.45f)
                )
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
            text = title.ifBlank { "Artista" },
            color = titleColor,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArtistHeroHeader(profile: ArtistProfileResponse) {
    val bannerUrl = remember(profile.bannerUrl, profile.avatarUrl) {
        resolveArtistImageUrl(profile.bannerUrl) ?: resolveArtistImageUrl(profile.avatarUrl)
    }
    val avatarUrl = remember(profile.avatarUrl) { resolveArtistImageUrl(profile.avatarUrl) }
    val artistName = profile.name.ifBlank { "Artista" }
    val artistSubtitle = profile.subtitle.ifBlank { "Artista" }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(312.dp)
            .background(ListenBackground)
    ) {
        ArtistBannerBackdrop(
            artistName = artistName,
            bannerUrl = bannerUrl,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to ListenBackground.copy(alpha = 0.35f),
                        0.32f to Color.Transparent,
                        0.66f to ListenBackground.copy(alpha = 0.55f),
                        1.0f to ListenBackground
                    )
                )
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (avatarUrl != null) {
                ArtistAvatarThumb(
                    artistName = artistName,
                    avatarUrl = avatarUrl
                )
            }

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = artistName,
                    color = ListenOnSurface,
                    fontSize = 34.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = artistSubtitle,
                    color = ListenOnSurfaceVariant,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ArtistBannerBackdrop(
    artistName: String,
    bannerUrl: String?,
    modifier: Modifier = Modifier
) {
    if (bannerUrl == null) {
        ArtistBannerFallback(modifier = modifier)
        return
    }

    SubcomposeAsyncImage(
        model = bannerUrl,
        contentDescription = "Banner de $artistName",
        modifier = modifier,
        contentScale = ContentScale.Crop,
        loading = { ArtistBannerFallback(modifier = Modifier.fillMaxSize()) },
        error = { ArtistBannerFallback(modifier = Modifier.fillMaxSize()) }
    )
}

@Composable
private fun ArtistBannerFallback(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                0.0f to ListenSurfaceHigh,
                0.65f to ListenSurfaceLow,
                1.0f to ListenBackground
            )
        )
    )
}

@Composable
private fun ArtistAvatarThumb(
    artistName: String,
    avatarUrl: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(ListenSurfaceContainer)
            .border(1.5.dp, ListenOnSurface.copy(alpha = 0.22f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = avatarUrl,
            contentDescription = "Foto de $artistName",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            loading = { ArtistAvatarFallback(artistName = artistName) },
            error = { ArtistAvatarFallback(artistName = artistName) }
        )
    }
}

@Composable
private fun ArtistAvatarFallback(artistName: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ListenSurfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials(artistName),
            color = ListenOnSurfaceVariant,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

internal fun resolveArtistImageUrl(rawUrl: String?): String? {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) return null

    return runCatching {
        val uri = URI(trimmed)
        val scheme = uri.scheme?.lowercase()
        val host = uri.host
        if ((scheme == "http" || scheme == "https") && !host.isNullOrBlank()) {
            trimmed
        } else {
            null
        }
    }.getOrNull()
}

@Composable
private fun ArtistLoadingContent() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 72.dp),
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
                text = "Carregando perfil do artista...",
                color = ListenOnSurfaceVariant,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun ArtistErrorContent(
    message: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 32.dp)
    ) {
        ArtistMessageCard(
            title = "Não foi possível carregar o perfil",
            body = message,
            actionLabel = "Tentar novamente",
            onAction = onRetry
        )
    }
}

@Composable
private fun PopularTracksSection(
    tracks: List<YouTubeCatalogTrack>,
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ArtistSectionTitle(title = "Top músicas")
        Spacer(modifier = Modifier.height(12.dp))

        if (tracks.isEmpty()) {
            ArtistEmptyMessage(text = "Nenhuma música popular disponível.")
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                tracks.forEachIndexed { index, track ->
                    ArtistTrackRow(
                        index = index + 1,
                        track = track,
                        isLiked = likedTracksState.isLiked(track),
                        onToggleLike = onToggleLike?.let { callback -> { callback(track) } },
                        onTrackClick = onTrackClick
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistTrackRow(
    index: Int,
    track: YouTubeCatalogTrack,
    isLiked: Boolean,
    onToggleLike: (() -> Unit)?,
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {}
) {
    val trackImageUrl = remember(track.artworkUrl) { resolveArtistImageUrl(track.artworkUrl) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onTrackClick(track) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (trackImageUrl == null) {
                Text(
                    text = index.toString(),
                    color = ListenOnSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            } else {
                SubcomposeAsyncImage(
                    model = trackImageUrl,
                    contentDescription = "Capa de ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = { TrackIndexPlaceholder(index = index) },
                    error = { TrackIndexPlaceholder(index = index) }
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Música sem título" },
                color = ListenOnSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = track.artist.ifBlank { "Artista desconhecido" },
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (onToggleLike != null) {
            LikeHeartButton(
                isLiked = isLiked,
                onClick = onToggleLike,
                inactiveTint = ListenOnSurfaceVariant
            )
        }
    }
}

@Composable
private fun TrackIndexPlaceholder(index: Int) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ListenSurfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = index.toString(),
            color = ListenOnSurfaceVariant,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun DiscographySection(
    state: DiscographyUiState,
    onRetry: () -> Unit,
    onAlbumClick: (RecommendedAlbumResponse) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ArtistSectionTitle(title = "Álbuns")
        Spacer(modifier = Modifier.height(12.dp))

        when (state) {
            DiscographyUiState.Loading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = ListenOnSurfaceVariant,
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "Carregando discografia...",
                        color = ListenOnSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
            }

            is DiscographyUiState.Error -> {
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    ArtistMessageCard(
                        title = "Não foi possível carregar a discografia",
                        body = state.message,
                        actionLabel = "Tentar novamente",
                        onAction = onRetry
                    )
                }
            }

            is DiscographyUiState.Success -> {
                if (state.albums.isEmpty()) {
                    ArtistEmptyMessage(text = "Nenhum álbum encontrado.")
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(
                            items = state.albums,
                            key = { "${it.title}_${it.artist}_${it.trackCount}" }
                        ) { album ->
                            ArtistAlbumCard(
                                album = album,
                                onClick = { onAlbumClick(album) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistAlbumCard(
    album: RecommendedAlbumResponse,
    onClick: () -> Unit
) {
    val albumImageUrl = remember(album.artworkUrl) { resolveArtistImageUrl(album.artworkUrl) }
    val subtitle = remember(album.artist, album.trackCount) {
        listOf(
            album.artist,
            if (album.trackCount > 0) "${album.trackCount} faixas" else ""
        )
            .filter { it.isNotBlank() }
            .joinToString(" • ")
            .ifBlank { "Álbum" }
    }

    Column(
        modifier = Modifier
            .width(156.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(156.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (albumImageUrl == null) {
                SquareInitialsFallback(label = album.title)
            } else {
                SubcomposeAsyncImage(
                    model = albumImageUrl,
                    contentDescription = "Capa do álbum ${album.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = { SquareInitialsFallback(label = album.title) },
                    error = { SquareInitialsFallback(label = album.title) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = album.title.ifBlank { "Álbum sem título" },
            color = ListenOnSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = subtitle,
            color = ListenOnSurfaceVariant,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SinglesSection(
    tracks: List<YouTubeCatalogTrack>,
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ArtistSectionTitle(title = "Singles")
        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(
                items = tracks,
                key = { "${it.provider}:${it.externalId}_${it.title}_${it.artist}" }
            ) { track ->
                ArtistSingleCard(
                    track = track,
                    isLiked = likedTracksState.isLiked(track),
                    onToggleLike = onToggleLike?.let { callback -> { callback(track) } },
                    onClick = { onTrackClick(track) }
                )
            }
        }
    }
}

@Composable
private fun ArtistSingleCard(
    track: YouTubeCatalogTrack,
    isLiked: Boolean,
    onToggleLike: (() -> Unit)?,
    onClick: () -> Unit
) {
    val trackImageUrl = remember(track.artworkUrl) { resolveArtistImageUrl(track.artworkUrl) }

    Column(
        modifier = Modifier
            .width(148.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(148.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (trackImageUrl == null) {
                SquareInitialsFallback(label = track.title)
            } else {
                SubcomposeAsyncImage(
                    model = trackImageUrl,
                    contentDescription = "Capa de ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = { SquareInitialsFallback(label = track.title) },
                    error = { SquareInitialsFallback(label = track.title) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title.ifBlank { "Single sem título" },
                    color = ListenOnSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = track.artist.ifBlank { "Artista desconhecido" },
                    color = ListenOnSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (onToggleLike != null) {
                LikeHeartButton(
                    isLiked = isLiked,
                    onClick = onToggleLike,
                    iconSize = 16.dp,
                    touchSize = 28.dp,
                    inactiveTint = ListenOnSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RelatedArtistsSection(
    artists: List<ArtistCardDto>,
    onArtistClick: (ArtistCardDto) -> Unit = {}
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ArtistSectionTitle(title = "Os fãs também podem gostar de...")
        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(
                items = artists,
                key = { "${it.name}_${it.subtitle}" }
            ) { related ->
                RelatedArtistCard(
                    artist = related,
                    onClick = { onArtistClick(related) }
                )
            }
        }
    }
}

@Composable
private fun RelatedArtistCard(
    artist: ArtistCardDto,
    onClick: () -> Unit
) {
    val artistImageUrl = remember(artist.avatarUrl) { resolveArtistImageUrl(artist.avatarUrl) }

    Column(
        modifier = Modifier
            .width(126.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(126.dp)
                .clip(CircleShape)
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (artistImageUrl == null) {
                SquareInitialsFallback(label = artist.name)
            } else {
                SubcomposeAsyncImage(
                    model = artistImageUrl,
                    contentDescription = "Foto de ${artist.name}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = { SquareInitialsFallback(label = artist.name) },
                    error = { SquareInitialsFallback(label = artist.name) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = artist.name.ifBlank { "Artista" },
            color = ListenOnSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = artist.subtitle.ifBlank { "Artista" },
            color = ListenOnSurfaceVariant,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SquareInitialsFallback(label: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ListenSurfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials(label),
            color = ListenOnSurfaceVariant,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ArtistSectionTitle(title: String) {
    Text(
        text = title,
        color = ListenOnSurface,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun ArtistEmptyMessage(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            color = ListenOnSurfaceVariant,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun ArtistMessageCard(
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

private fun initials(label: String): String {
    return label.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "•" }
}