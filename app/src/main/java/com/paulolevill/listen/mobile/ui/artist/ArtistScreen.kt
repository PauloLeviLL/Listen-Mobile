package com.paulolevill.listen.mobile.ui.artist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import java.net.URI
import com.paulolevill.listen.mobile.data.remote.ArtistProfileUiState
import com.paulolevill.listen.mobile.data.remote.CatalogArtistRepository
import com.paulolevill.listen.mobile.data.remote.DiscographyUiState
import com.paulolevill.listen.mobile.data.remote.loadArtistDiscographyUiState
import com.paulolevill.listen.mobile.data.remote.loadArtistProfileUiState
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.theme.ListenBackground
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurface
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurfaceVariant
import com.paulolevill.listen.mobile.ui.theme.ListenSurface
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceContainer
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceHigh
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceLow
import kotlinx.coroutines.launch

@Composable
fun ArtistScreen(
    artist: ArtistCardDto,
    onBack: () -> Unit,
    onCatalogAlbumClick: (RecommendedAlbumResponse) -> Unit = {},
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    onRelatedArtistClick: (ArtistCardDto) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val repository = remember { CatalogArtistRepository() }
    val coroutineScope = rememberCoroutineScope()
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ListenBackground)
    ) {
        ArtistTopBar(onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            when (val current = state) {
                ArtistProfileUiState.Idle,
                ArtistProfileUiState.LoadingProfile -> ArtistLoadingContent()

                is ArtistProfileUiState.Error -> ArtistErrorContent(
                    message = current.message,
                    onRetry = { retryProfile() }
                )

                is ArtistProfileUiState.ProfileLoaded -> {
                    ArtistHeader(profile = current.profile)
                    Spacer(modifier = Modifier.height(28.dp))
                    PopularTracksSection(tracks = current.profile.topTracks, onTrackClick = onTrackClick)
                    DiscographySection(
                        state = current.discography,
                        onRetry = { retryDiscography() },
                        onAlbumClick = onCatalogAlbumClick
                    )
                    if (current.profile.singles.isNotEmpty()) {
                        SinglesSection(tracks = current.profile.singles, onTrackClick = onTrackClick)
                    }
                    if (current.profile.relatedArtists.isNotEmpty()) {
                        RelatedArtistsSection(artists = current.profile.relatedArtists, onArtistClick = onRelatedArtistClick)
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun ArtistTopBar(onBack: () -> Unit) {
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
                text = "Artista",
                color = ListenOnSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ArtistHeader(profile: ArtistProfileResponse) {
    val bannerUrl = remember(profile.bannerUrl) { resolveArtistImageUrl(profile.bannerUrl) }
    val avatarUrl = remember(profile.avatarUrl) { resolveArtistImageUrl(profile.avatarUrl) }
    val artistName = profile.name.ifBlank { "Artista" }
    val artistSubtitle = profile.subtitle.ifBlank { "Artista" }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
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
                        0.0f to ListenBackground.copy(alpha = 0.28f),
                        0.45f to Color.Transparent,
                        0.78f to ListenBackground.copy(alpha = 0.72f),
                        1.0f to ListenBackground
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to ListenBackground.copy(alpha = 0.55f),
                        0.22f to Color.Transparent,
                        0.78f to Color.Transparent,
                        1.0f to ListenBackground.copy(alpha = 0.45f)
                    )
                )
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ArtistProfileAvatar(
                artistName = artistName,
                avatarUrl = avatarUrl
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 4.dp)
            ) {
                Text(
                    text = artistName,
                    color = ListenOnSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = artistSubtitle,
                    color = ListenOnSurfaceVariant,
                    fontSize = 12.sp,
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
private fun ArtistProfileAvatar(
    artistName: String,
    avatarUrl: String?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(84.dp)
            .clip(CircleShape)
            .background(ListenSurfaceContainer)
            .border(width = 2.dp, color = ListenBackground.copy(alpha = 0.85f), shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (avatarUrl == null) {
            ArtistAvatarFallback(artistName = artistName)
        } else {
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
            fontSize = 26.sp,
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
            .padding(vertical = 56.dp),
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
                fontSize = 12.sp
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
            .padding(horizontal = 20.dp, vertical = 32.dp)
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
private fun PopularTracksSection(tracks: List<YouTubeCatalogTrack>, onTrackClick: (YouTubeCatalogTrack) -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        ArtistSectionTitle(title = "Músicas populares")
        Spacer(modifier = Modifier.height(10.dp))

        if (tracks.isEmpty()) {
            ArtistEmptyMessage(text = "Nenhuma música popular disponível.")
        } else {
                tracks.forEachIndexed { index, track ->
                ArtistTrackRow(index = index + 1, track = track, onTrackClick = onTrackClick)
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun ArtistTrackRow(index: Int, track: YouTubeCatalogTrack, onTrackClick: (YouTubeCatalogTrack) -> Unit = {}) {
    val trackImageUrl = resolveArtistImageUrl(track.artworkUrl)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = { onTrackClick(track) }),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (trackImageUrl == null) {
                Text(
                    text = index.toString(),
                    color = ListenOnSurfaceVariant,
                    fontSize = 12.sp
                )
            } else {
                SubcomposeAsyncImage(
                    model = trackImageUrl,
                    contentDescription = "Capa de ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = {
                        Text(
                            text = index.toString(),
                            color = ListenOnSurfaceVariant,
                            fontSize = 12.sp
                        )
                    },
                    error = {
                        Text(
                            text = index.toString(),
                            color = ListenOnSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Música sem título" },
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
    }
}

@Composable
private fun DiscographySection(
    state: DiscographyUiState,
    onRetry: () -> Unit,
    onAlbumClick: (RecommendedAlbumResponse) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        ArtistSectionTitle(title = "Discografia")
        Spacer(modifier = Modifier.height(10.dp))

        when (state) {
            DiscographyUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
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
            }

            is DiscographyUiState.Error -> {
                ArtistMessageCard(
                    title = "Não foi possível carregar a discografia",
                    body = state.message,
                    actionLabel = "Tentar novamente",
                    onAction = onRetry
                )
            }

            is DiscographyUiState.Success -> {
                if (state.albums.isEmpty()) {
                    ArtistEmptyMessage(text = "Nenhum álbum encontrado.")
                } else {
                    state.albums.forEach { album ->
                        ArtistAlbumRow(album = album) { onAlbumClick(album) }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun ArtistAlbumRow(
    album: RecommendedAlbumResponse,
    onClick: () -> Unit
) {
    val albumImageUrl = resolveArtistImageUrl(album.artworkUrl)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (albumImageUrl == null) {
                Text(
                    text = initials(album.title),
                    color = ListenOnSurfaceVariant,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            } else {
                SubcomposeAsyncImage(
                    model = albumImageUrl,
                    contentDescription = "Capa do álbum ${album.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = {
                        Text(
                            text = initials(album.title),
                            color = ListenOnSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    error = {
                        Text(
                            text = initials(album.title),
                            color = ListenOnSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.title.ifBlank { "Álbum sem título" },
                color = ListenOnSurface,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(3.dp))

            val subtitle = listOf(
                album.artist,
                if (album.trackCount > 0) "${album.trackCount} faixas" else ""
            )
                .filter { it.isNotBlank() }
                .joinToString(" • ")

            Text(
                text = subtitle.ifBlank { "Álbum" },
                color = ListenOnSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SinglesSection(tracks: List<YouTubeCatalogTrack>, onTrackClick: (YouTubeCatalogTrack) -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        ArtistSectionTitle(title = "Singles")
        Spacer(modifier = Modifier.height(10.dp))

        tracks.forEach { track ->
            ArtistSingleRow(track = track, onTrackClick = onTrackClick)
            Spacer(modifier = Modifier.height(8.dp))
        }

        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun ArtistSingleRow(track: YouTubeCatalogTrack, onTrackClick: (YouTubeCatalogTrack) -> Unit = {}) {
    val trackImageUrl = resolveArtistImageUrl(track.artworkUrl)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = { onTrackClick(track) }),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (trackImageUrl == null) {
                Text(
                    text = initials(track.title),
                    color = ListenOnSurfaceVariant,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            } else {
                SubcomposeAsyncImage(
                    model = trackImageUrl,
                    contentDescription = "Capa de ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = {
                        Text(
                            text = initials(track.title),
                            color = ListenOnSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    error = {
                        Text(
                            text = initials(track.title),
                            color = ListenOnSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Single sem título" },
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
    }
}

@Composable
private fun RelatedArtistsSection(artists: List<ArtistCardDto>, onArtistClick: (ArtistCardDto) -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        ArtistSectionTitle(title = "Artistas relacionados")
        Spacer(modifier = Modifier.height(10.dp))

        artists.forEach { artist ->
            RelatedArtistRow(artist = artist, onArtistClick = onArtistClick)
            Spacer(modifier = Modifier.height(8.dp))
        }

        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun RelatedArtistRow(artist: ArtistCardDto, onArtistClick: (ArtistCardDto) -> Unit = {}) {
    val artistImageUrl = resolveArtistImageUrl(artist.avatarUrl)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = { onArtistClick(artist) }),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (artistImageUrl == null) {
                Text(
                    text = initials(artist.name),
                    color = ListenOnSurfaceVariant,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            } else {
                SubcomposeAsyncImage(
                    model = artistImageUrl,
                    contentDescription = "Foto de ${artist.name}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = {
                        Text(
                            text = initials(artist.name),
                            color = ListenOnSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    error = {
                        Text(
                            text = initials(artist.name),
                            color = ListenOnSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name.ifBlank { "Artista" },
                color = ListenOnSurface,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(3.dp))

            Text(
                text = artist.subtitle.ifBlank { "Artista" },
                color = ListenOnSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArtistSectionTitle(title: String) {
    Text(
        text = title,
        color = ListenOnSurfaceVariant,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium
    )
}

@Composable
private fun ArtistEmptyMessage(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = ListenOnSurfaceVariant,
            fontSize = 12.sp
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
