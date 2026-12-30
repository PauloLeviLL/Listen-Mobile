package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse
import com.paulolevill.listen.mobile.ui.components.rememberSizedImageRequest
import com.paulolevill.listen.mobile.ui.components.stableUniqueKeys
import kotlinx.coroutines.CancellationException

data class CommunityPlaylistItem(
    val playlist: Playlist,
    val creatorName: String
)

sealed interface PublicPlaylistsUiState {
    data object Idle : PublicPlaylistsUiState
    data object Loading : PublicPlaylistsUiState
    data class Success(val items: List<CommunityPlaylistItem>) : PublicPlaylistsUiState
    data object Empty : PublicPlaylistsUiState
    data class Error(val message: String) : PublicPlaylistsUiState
}

internal const val MAX_HOME_COMMUNITY_PLAYLISTS = 20

internal suspend fun loadPlayedCommunityPlaylists(
    currentUserId: String?,
    fetchPlayedPlaylists: suspend () -> ApiResult<List<PlayedPlaylistResponse>>
): PublicPlaylistsUiState {
    if (currentUserId.isNullOrBlank()) {
        return PublicPlaylistsUiState.Empty
    }

    val result = try {
        fetchPlayedPlaylists()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return PublicPlaylistsUiState.Error("Não foi possível carregar as playlists.")
    }

    val rows = when (result) {
        is ApiResult.Success -> result.data
        is ApiResult.HttpError -> return PublicPlaylistsUiState.Error(
            result.apiMessage ?: "Não foi possível carregar as playlists (HTTP ${result.code})."
        )
        is ApiResult.NetworkError,
        is ApiResult.Timeout -> return PublicPlaylistsUiState.Error(
            "Sem conexão para carregar as playlists."
        )
        is ApiResult.InvalidResponse -> return PublicPlaylistsUiState.Error(
            "Não foi possível carregar as playlists."
        )
    }

    val seenIds = HashSet<String>()
    val items = rows
        .mapNotNull { dto ->
            val playlist = dto.toPlaylist()
            if (playlist.id.isBlank() || !seenIds.add(playlist.id)) return@mapNotNull null
            CommunityPlaylistItem(
                playlist = playlist,
                creatorName = dto.resolvedCreatorName()
            )
        }
        .sortedByDescending { it.playlist.updatedAtUtc ?: it.playlist.createdAt }
        .take(MAX_HOME_COMMUNITY_PLAYLISTS)

    return if (items.isEmpty()) {
        PublicPlaylistsUiState.Empty
    } else {
        PublicPlaylistsUiState.Success(items)
    }
}

@Composable
fun PublicPlaylistsSection(
    title: String,
    state: PublicPlaylistsUiState,
    onPlaylistClick: (Playlist) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (state) {
        PublicPlaylistsUiState.Idle -> Unit

        PublicPlaylistsUiState.Empty -> {
            Column(modifier = modifier.fillMaxWidth()) {
                SectionHeaderTitle(title)
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1C1C20))
                        .padding(horizontal = 16.dp, vertical = 18.dp)
                ) {
                    Text(
                        text = "Suas playlists favoritas aparecerão aqui quando você escutar playlists.",
                        color = Color(0xFFA1A1AA),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }

        PublicPlaylistsUiState.Loading -> {
            Column(modifier = modifier.fillMaxWidth()) {
                SectionHeaderTitle(title)
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    repeat(3) {
                        Column(
                            modifier = Modifier.width(148.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF222226))
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.75f)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF222226))
                            )
                        }
                    }
                }
            }
        }

        is PublicPlaylistsUiState.Error -> {
            Column(modifier = modifier.fillMaxWidth()) {
                SectionHeaderTitle(title)
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1C1C20))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = state.message,
                        color = Color(0xFFA1A1AA),
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    )
                    Text(
                        text = "Tentar novamente",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF2A2A2E))
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        is PublicPlaylistsUiState.Success -> {
            val itemKeys = remember(state.items) {
                state.items.stableUniqueKeys { "community_playlist:${it.playlist.id.trim()}" }
            }
            Column(modifier = modifier.fillMaxWidth()) {
                SectionHeaderTitle(title)
                Spacer(modifier = Modifier.height(12.dp))
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(end = 4.dp)
                ) {
                    itemsIndexed(
                        items = state.items,
                        key = { index, _ -> itemKeys[index] }
                    ) { _, item ->
                        CommunityPlaylistCard(
                            item = item,
                            onClick = { onPlaylistClick(item.playlist) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderTitle(title: String) {
    Text(
        text = title,
        color = Color.White,
        fontSize = 21.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    )
}

@Composable
private fun CommunityPlaylistCard(
    item: CommunityPlaylistItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val artworkModel = remember(item.playlist.customCoverUrl, item.playlist.coverUrl) {
        item.playlist.customCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: item.playlist.coverUrl?.trim()?.takeIf { it.isNotEmpty() }
    }

    Column(
        modifier = modifier
            .width(148.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF222226)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Listen",
                color = Color(0xFF52525B),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (artworkModel != null) {
                AsyncImage(
                    model = rememberSizedImageRequest(artworkModel, 148.dp),
                    contentDescription = "Capa da playlist ${item.playlist.name}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = item.playlist.name.ifBlank { "Playlist" },
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (item.creatorName.isNotBlank()) {
                Text(
                    text = item.creatorName,
                    color = Color(0xFFA1A1AA),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
