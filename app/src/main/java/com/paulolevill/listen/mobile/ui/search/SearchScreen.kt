package com.paulolevill.listen.mobile.ui.search

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.paulolevill.listen.mobile.ui.components.rememberSizedImageRequest
import com.paulolevill.listen.mobile.ui.components.stableAlbumKey
import com.paulolevill.listen.mobile.ui.components.stableArtistKey
import com.paulolevill.listen.mobile.ui.components.stableRecentSearchKey
import com.paulolevill.listen.mobile.ui.components.stableTrackKey
import com.paulolevill.listen.mobile.ui.components.stableUniqueKeys
import com.paulolevill.listen.mobile.ui.components.stableUserKey
import com.paulolevill.listen.mobile.data.likes.LikedTracksState
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.CatalogSearchUiState
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.search.RecentSearchEntry
import com.paulolevill.listen.mobile.data.social.filterOutCurrentUser
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SearchBackground = Color(0xFF09090B)
private val SearchSurface = Color(0xFF141416)
private val SearchSurfaceHigh = Color(0xFF1C1C20)
private val SearchBorder = Color(0xFF2E2E33)
private val SearchPillBorder = Color(0xFF6E6E77)
private val SearchText = Color.White
private val SearchMuted = Color(0xFFA1A1AA)

internal suspend fun executeParallelSearch(
    query: String,
    currentUsername: String?,
    searchUsers: suspend (String) -> ApiResult<UserSearchResponse>,
    performCatalogSearch: suspend (String) -> CatalogSearchUiState,
    onUsersResult: (List<PublicUserResponse>) -> Unit,
    onCatalogResult: (CatalogSearchUiState) -> Unit,
    performCatalogSearchProgressively: (suspend (String, (CatalogSearchUiState) -> Unit) -> Unit)? = null
) = coroutineScope {
    launch {
        val users = try {
            when (val usersRes = searchUsers(query)) {
                is ApiResult.Success -> filterOutCurrentUser(usersRes.data.users, currentUsername)
                else -> emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        onUsersResult(users)
    }
    launch {
        if (performCatalogSearchProgressively != null) {
            try {
                performCatalogSearchProgressively(query, onCatalogResult)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onCatalogResult(CatalogSearchUiState.Error("Não foi possível carregar os resultados."))
            }
        } else {
            val catalogState = try {
                performCatalogSearch(query)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                CatalogSearchUiState.Error("Não foi possível carregar os resultados.")
            }
            onCatalogResult(catalogState)
        }
    }
}

@Composable
fun SearchScreen(
    recentItems: List<RecentSearchEntry>,
    searchState: CatalogSearchUiState,
    onPerformSearch: suspend (String) -> CatalogSearchUiState,
    onPerformSearchProgressively: (suspend (String, (CatalogSearchUiState) -> Unit) -> Unit)? = null,
    onSearchStateChange: (CatalogSearchUiState) -> Unit,
    onBack: () -> Unit,
    onRemoveRecentItem: (RecentSearchEntry) -> Unit,
    onClearRecentTracks: () -> Unit,
    onArtistClick: (ArtistCardDto) -> Unit = {},
    onCatalogAlbumClick: (RecommendedAlbumResponse) -> Unit = {},
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    lastSearchedQuery: String = "",
    onLastSearchedQueryChange: (String) -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null,
    onAddToQueue: ((YouTubeCatalogTrack) -> Unit)? = null,
    currentUsername: String? = null,
    onUserClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var manualFetchNonce by remember { mutableIntStateOf(0) }
    val lastManualFetchNonce = remember { mutableIntStateOf(0) }
    var userResults by remember { mutableStateOf<List<PublicUserResponse>>(emptyList()) }

    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current

    val statusBarHeight = with(density) {
        WindowInsets.statusBars.getTop(this).toDp()
    }

    val normalizedQuery = query.trim()

    LaunchedEffect(normalizedQuery, manualFetchNonce, currentUsername) {
        if (normalizedQuery.length < 2) {
            userResults = emptyList()
            lastManualFetchNonce.intValue = manualFetchNonce
            onLastSearchedQueryChange("")
            onSearchStateChange(CatalogSearchUiState.Idle)
            return@LaunchedEffect
        }

        val isManualTrigger = manualFetchNonce != lastManualFetchNonce.intValue
        lastManualFetchNonce.intValue = manualFetchNonce
        val hasSettledResultForQuery = normalizedQuery == lastSearchedQuery && (
                searchState is CatalogSearchUiState.Success ||
                        searchState is CatalogSearchUiState.Empty ||
                        searchState is CatalogSearchUiState.Error
                )
        if (!isManualTrigger && hasSettledResultForQuery) {
            return@LaunchedEffect
        }
        if (!isManualTrigger) {
            delay(350)
        }

        onSearchStateChange(CatalogSearchUiState.Loading)
        onLastSearchedQueryChange(normalizedQuery)
        executeParallelSearch(
            query = normalizedQuery,
            currentUsername = currentUsername,
            searchUsers = { q -> ApiClient.safeApiCall { ApiClient.api.searchUsers(q) } },
            performCatalogSearch = onPerformSearch,
            onUsersResult = { userResults = it },
            onCatalogResult = onSearchStateChange,
            performCatalogSearchProgressively = onPerformSearchProgressively
        )
    }

    fun submitSearch(value: String = normalizedQuery) {
        val search = value.trim()
        if (search.isBlank()) return

        onQueryChange(search)
        focusManager.clearFocus()
        if (search.length >= 2) {
            manualFetchNonce++
        }
    }

    fun retrySearch() {
        if (normalizedQuery.length < 2) return
        manualFetchNonce++
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SearchBackground)
    ) {
        // Topbar mantida intacta.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = -statusBarHeight)
                .background(SearchSurface)
                .padding(top = statusBarHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 8.dp, bottom = 12.dp),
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
                    SearchIcon(
                        type = SearchIconType.Back,
                        color = SearchText,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(SearchSurface)
                        .border(
                            1.dp,
                            SearchBorder,
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchIcon(
                        type = SearchIconType.Search,
                        color = SearchMuted,
                        modifier = Modifier.size(19.dp)
                    )

                    Spacer(modifier = Modifier.size(10.dp))

                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = TextStyle(
                            color = SearchText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = { submitSearch() }
                        ),
                        decorationBox = { innerTextField ->
                            Box {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "O que você quer ouvir?",
                                        color = SearchMuted,
                                        fontSize = 14.sp
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )

                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable {
                                    onQueryChange("")
                                    focusManager.clearFocus()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SearchIcon(
                                type = SearchIconType.Close,
                                color = SearchMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Conteúdo da busca alinhado ao estilo de lista densa da referência.
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 6.dp,
                bottom = 24.dp
            )
        ) {
            when {
                normalizedQuery.isBlank() -> {
                    recentSearchesItems(
                        items = recentItems,
                        likedTracksState = likedTracksState,
                        onToggleLike = onToggleLike,
                        onAddToQueue = onAddToQueue,
                        onTrackClick = onTrackClick,
                        onArtistClick = onArtistClick,
                        onAlbumClick = onCatalogAlbumClick,
                        onRemoveClick = onRemoveRecentItem,
                        onClearAllClick = onClearRecentTracks
                    )
                }

                normalizedQuery.length < 2 -> {
                    item(key = "short_query_prompt") {
                        Text(
                            text = "Buscar",
                            color = SearchMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { submitSearch() }
                                .background(SearchSurface)
                                .padding(
                                    horizontal = 14.dp,
                                    vertical = 14.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SearchIcon(
                                type = SearchIconType.Search,
                                color = SearchMuted,
                                modifier = Modifier.size(19.dp)
                            )

                            Text(
                                text = "Buscar por \"$normalizedQuery\"",
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 12.dp),
                                color = SearchText,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                else -> {
                    searchResultsItems(
                        query = normalizedQuery,
                        state = searchState,
                        userResults = userResults,
                        onRetry = { retrySearch() },
                        onArtistClick = onArtistClick,
                        onCatalogAlbumClick = onCatalogAlbumClick,
                        onTrackClick = onTrackClick,
                        onUserClick = onUserClick,
                        likedTracksState = likedTracksState,
                        onToggleLike = onToggleLike,
                        onAddToQueue = onAddToQueue
                    )
                }
            }
        }
    }
}

private fun LazyListScope.searchResultsItems(
    query: String,
    state: CatalogSearchUiState,
    userResults: List<PublicUserResponse>,
    onRetry: () -> Unit,
    onArtistClick: (ArtistCardDto) -> Unit,
    onCatalogAlbumClick: (RecommendedAlbumResponse) -> Unit,
    onTrackClick: (YouTubeCatalogTrack) -> Unit,
    onUserClick: (String) -> Unit,
    likedTracksState: LikedTracksState,
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)?,
    onAddToQueue: ((YouTubeCatalogTrack) -> Unit)? = null
) {
    when (state) {
        CatalogSearchUiState.Idle,
        CatalogSearchUiState.Loading -> {
            item(key = "search_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 44.dp, bottom = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = SearchText,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Buscando \"$query\"...",
                            color = SearchMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        is CatalogSearchUiState.Error -> {
            item(key = "search_error") {
                SearchMessageCard(
                    title = "Não foi possível buscar agora",
                    body = state.message,
                    actionLabel = "Tentar novamente",
                    onAction = onRetry
                )
            }
        }

        CatalogSearchUiState.Empty -> {
            if (userResults.isNotEmpty()) {
                val userKeys = userResults.stableUniqueKeys { stableUserKey(it, prefix = "empty_user") }
                item(key = "empty_users_header") {
                    ResultSectionTitle("Usuários")
                    Spacer(modifier = Modifier.height(6.dp))
                }
                itemsIndexed(
                    items = userResults,
                    key = { index, _ -> userKeys[index] }
                ) { _, user ->
                    UserResultRow(user = user, onClick = { onUserClick(user.username) })
                }
            } else {
                item(key = "search_empty") {
                    SearchMessageCard(
                        title = "Nenhum resultado encontrado",
                        body = "Tente buscar por outro nome de música, artista, álbum ou usuário.",
                        actionLabel = null,
                        onAction = null
                    )
                }
            }
        }

        is CatalogSearchUiState.Success -> {
            val data = state.data
            val hasAny = data.tracks.isNotEmpty() ||
                data.albums.isNotEmpty() ||
                data.artists.isNotEmpty() ||
                userResults.isNotEmpty()
            if (!hasAny) {
                item(key = "search_success_empty") {
                    SearchMessageCard(
                        title = "Nenhum resultado encontrado",
                        body = "Tente buscar por outro nome de música, artista, álbum ou usuário.",
                        actionLabel = null,
                        onAction = null
                    )
                }
            } else {
                if (data.tracks.isNotEmpty()) {
                    val trackKeys = data.tracks.stableUniqueKeys(::stableTrackKey)
                    itemsIndexed(
                        items = data.tracks,
                        key = { index, _ -> trackKeys[index] }
                    ) { _, track ->
                        TrackResultRow(
                            track = track,
                            isLiked = likedTracksState.isLiked(track),
                            onToggleLike = onToggleLike?.let { callback -> { callback(track) } },
                            onAddToQueue = onAddToQueue?.let { callback -> { callback(track) } },
                            onClick = { onTrackClick(track) }
                        )
                    }
                    item(key = "tracks_spacer") {
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                }

                if (userResults.isNotEmpty()) {
                    val userKeys = userResults.stableUniqueKeys { stableUserKey(it, prefix = "user") }
                    item(key = "users_header") {
                        ResultSectionTitle("Usuários")
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    itemsIndexed(
                        items = userResults,
                        key = { index, _ -> userKeys[index] }
                    ) { _, user ->
                        UserResultRow(user = user, onClick = { onUserClick(user.username) })
                    }
                    item(key = "users_spacer") {
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                }

                if (data.albums.isNotEmpty()) {
                    val albumKeys = data.albums.stableUniqueKeys(::stableAlbumKey)
                    item(key = "albums_header") {
                        ResultSectionTitle("Álbuns")
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    itemsIndexed(
                        items = data.albums,
                        key = { index, _ -> albumKeys[index] }
                    ) { _, album ->
                        AlbumResultRow(album) { onCatalogAlbumClick(album) }
                    }
                    item(key = "albums_spacer") {
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                }

                if (data.artists.isNotEmpty()) {
                    val artistKeys = data.artists.stableUniqueKeys(::stableArtistKey)
                    item(key = "artists_header") {
                        ResultSectionTitle("Artistas")
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    itemsIndexed(
                        items = data.artists,
                        key = { index, _ -> artistKeys[index] }
                    ) { _, artist ->
                        ArtistResultRow(artist) { onArtistClick(artist) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultSectionTitle(title: String) {
    Text(
        text = title,
        color = SearchMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
}

@Composable
private fun UserResultRow(
    user: PublicUserResponse,
    onClick: () -> Unit
) {
    val label = user.displayName.ifBlank { user.username }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ResultArtwork(
            label = label,
            imageUrl = user.avatarUrl?.trim()?.takeIf { it.isNotEmpty() },
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = SearchText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MediaTypeBadge(
                    type = SearchIconType.User,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "Perfil • @${user.username}",
                    color = SearchMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TrackResultRow(
    track: YouTubeCatalogTrack,
    isLiked: Boolean,
    onToggleLike: (() -> Unit)?,
    onAddToQueue: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ResultArtwork(
            label = track.title,
            imageUrl = searchTrackArtworkUrl(track),
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(4.dp))
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Música sem título" },
                color = SearchText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MediaTypeBadge(
                    type = SearchIconType.TrackBadge,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "Música • ${track.artist.ifBlank { "Artista desconhecido" }}",
                    color = SearchMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (onToggleLike != null) {
            Spacer(modifier = Modifier.width(8.dp))
            LikeHeartButton(
                isLiked = isLiked,
                onClick = onToggleLike,
                inactiveTint = SearchMuted
            )
        }

        if (onAddToQueue != null) {
            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Mais opções de ${track.title}",
                        tint = SearchMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = SearchSurfaceHigh
                ) {
                    DropdownMenuItem(
                        text = { Text("Adicionar à fila", color = SearchText) },
                        onClick = {
                            menuExpanded = false
                            onAddToQueue()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumResultRow(
    album: RecommendedAlbumResponse,
    onClick: () -> Unit
) {
    val subtitle = listOf("Álbum", album.artist.takeIf { it.isNotBlank() })
        .filterNotNull()
        .joinToString(" • ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ResultArtwork(
            label = album.title,
            imageUrl = searchAlbumArtworkUrl(album),
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(4.dp))
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.title.ifBlank { "Álbum sem título" },
                color = SearchText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle.ifBlank { "Álbum" },
                color = SearchMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArtistResultRow(
    artist: ArtistCardDto,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ResultArtwork(
            label = artist.name,
            imageUrl = searchArtistAvatarUrl(artist),
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name.ifBlank { "Artista" },
                color = SearchText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = artist.subtitle.ifBlank { "Artista" },
                color = SearchMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MediaTypeBadge(
    type: SearchIconType,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(2.dp))
            .background(SearchMuted.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center
    ) {
        SearchIcon(
            type = type,
            color = SearchMuted,
            modifier = Modifier.fillMaxSize().padding(2.dp)
        )
    }
}

internal fun searchTrackArtworkUrl(track: YouTubeCatalogTrack): String? =
    track.artworkUrl.trim().takeIf { it.isNotEmpty() }

internal fun searchAlbumArtworkUrl(album: RecommendedAlbumResponse): String? =
    album.artworkUrl.trim().takeIf { it.isNotEmpty() }

internal fun searchArtistAvatarUrl(artist: ArtistCardDto): String? =
    artist.avatarUrl.trim().takeIf { it.isNotEmpty() }

@Composable
private fun ResultArtwork(
    label: String,
    imageUrl: String?,
    modifier: Modifier = Modifier
) {
    val artworkModel = imageUrl?.trim()?.takeIf { it.isNotEmpty() }
    Box(
        modifier = modifier.background(SearchSurfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        ResultArtworkFallback(label)
        if (artworkModel != null) {
            AsyncImage(
                model = artworkModel,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
private fun ResultArtworkFallback(label: String) {
    val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "•"
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = SearchMuted,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SearchMessageCard(
    title: String,
    body: String,
    actionLabel: String?,
    onAction: (() -> Unit)?
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(SearchSurface)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SearchIcon(
                type = SearchIconType.Search,
                color = SearchMuted,
                modifier = Modifier.size(28.dp)
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = title,
                color = SearchText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(7.dp))

            Text(
                text = body,
                color = SearchMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )

            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SearchSurfaceHigh)
                        .clickable(onClick = onAction)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = actionLabel,
                        color = SearchText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

private fun LazyListScope.recentSearchesItems(
    items: List<RecentSearchEntry>,
    likedTracksState: LikedTracksState,
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)?,
    onAddToQueue: ((YouTubeCatalogTrack) -> Unit)? = null,
    onTrackClick: (YouTubeCatalogTrack) -> Unit,
    onArtistClick: (ArtistCardDto) -> Unit,
    onAlbumClick: (RecommendedAlbumResponse) -> Unit,
    onRemoveClick: (RecentSearchEntry) -> Unit,
    onClearAllClick: () -> Unit
) {
    if (items.isEmpty()) {
        item(key = "recent_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 54.dp, bottom = 36.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(SearchSurfaceHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        SearchIcon(
                            type = SearchIconType.History,
                            color = SearchMuted,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "Suas pesquisas aparecerão aqui",
                        color = SearchText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )

                    Spacer(modifier = Modifier.height(5.dp))

                    Text(
                        text = "Pesquise por músicas, artistas e álbuns para começar.",
                        color = SearchMuted,
                        fontSize = 11.sp
                    )
                }
            }
        }
    } else {
        val recentKeys = items.stableUniqueKeys(::stableRecentSearchKey)
        itemsIndexed(
            items = items,
            key = { index, _ -> recentKeys[index] }
        ) { _, entry ->
            when (entry.type) {
                RecentSearchEntry.TYPE_TRACK -> entry.track?.let { track ->
                    RecentSearchTrackRow(
                        track = track,
                        isLiked = likedTracksState.isLiked(track),
                        onToggleLike = onToggleLike?.let { callback -> { callback(track) } },
                        onClick = { onTrackClick(track) },
                        onRemoveClick = { onRemoveClick(entry) }
                    )
                }
                RecentSearchEntry.TYPE_ARTIST -> entry.artist?.let { artist ->
                    RecentSearchArtistRow(
                        artist = artist,
                        onClick = { onArtistClick(artist) },
                        onRemoveClick = { onRemoveClick(entry) }
                    )
                }
                RecentSearchEntry.TYPE_ALBUM -> entry.album?.let { album ->
                    RecentSearchAlbumRow(
                        album = album,
                        onClick = { onAlbumClick(album) },
                        onRemoveClick = { onRemoveClick(entry) }
                    )
                }
            }
        }

        item(key = "recent_clear_all") {
            Spacer(modifier = Modifier.height(22.dp))

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, SearchPillBorder, RoundedCornerShape(50))
                        .clickable(onClick = onClearAllClick)
                        .padding(horizontal = 24.dp, vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Limpar buscas recentes",
                        color = SearchText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentSearchArtistRow(
    artist: ArtistCardDto,
    onClick: () -> Unit,
    onRemoveClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(SearchSurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            ResultArtworkFallback(artist.name)
            if (artist.avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = rememberSizedImageRequest(artist.avatarUrl, 52.dp),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name.ifBlank { "Artista" },
                color = SearchText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Artista",
                color = SearchMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemoveClick),
            contentAlignment = Alignment.Center
        ) {
            SearchIcon(
                type = SearchIconType.Close,
                color = SearchMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun RecentSearchAlbumRow(
    album: RecommendedAlbumResponse,
    onClick: () -> Unit,
    onRemoveClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(SearchSurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            ResultArtworkFallback(album.title)
            if (album.artworkUrl.isNotBlank()) {
                AsyncImage(
                    model = rememberSizedImageRequest(album.artworkUrl, 52.dp),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.title.ifBlank { "Álbum" },
                color = SearchText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (album.artist.isNotBlank()) {
                    "Álbum • ${album.artist}"
                } else {
                    "Álbum"
                },
                color = SearchMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemoveClick),
            contentAlignment = Alignment.Center
        ) {
            SearchIcon(
                type = SearchIconType.Close,
                color = SearchMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun RecentSearchTrackRow(
    track: YouTubeCatalogTrack,
    isLiked: Boolean,
    onToggleLike: (() -> Unit)?,
    onClick: () -> Unit,
    onRemoveClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(SearchSurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            if (track.artworkUrl.isNotBlank()) {
                ResultArtworkFallback(track.title)
                AsyncImage(
                    model = rememberSizedImageRequest(track.artworkUrl, 52.dp),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                SearchIcon(
                    type = SearchIconType.History,
                    color = SearchMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Música sem título" },
                color = SearchText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MediaTypeBadge(
                    type = SearchIconType.TrackBadge,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (track.artist.isNotBlank()) {
                        "Música • ${track.artist}"
                    } else {
                        "Música"
                    },
                    color = SearchMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (onToggleLike != null) {
            Spacer(modifier = Modifier.width(6.dp))
            LikeHeartButton(
                isLiked = isLiked,
                onClick = onToggleLike,
                inactiveTint = SearchMuted
            )
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemoveClick),
            contentAlignment = Alignment.Center
        ) {
            SearchIcon(
                type = SearchIconType.Close,
                color = SearchMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private enum class SearchIconType {
    Back,
    Search,
    Close,
    History,
    TrackBadge,
    User
}

@Composable
private fun SearchIcon(
    type: SearchIconType,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()

        when (type) {
            SearchIconType.Search -> {
                drawCircle(
                    color = color,
                    radius = size.width * 0.29f,
                    center = androidx.compose.ui.geometry.Offset(
                        size.width * 0.40f,
                        size.height * 0.40f
                    ),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = stroke
                    )
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.62f,
                        size.height * 0.62f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.88f,
                        size.height * 0.88f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }

            SearchIconType.Back -> {
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.78f,
                        size.height * 0.50f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.22f,
                        size.height * 0.50f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.22f,
                        size.height * 0.50f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.48f,
                        size.height * 0.23f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.22f,
                        size.height * 0.50f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.48f,
                        size.height * 0.77f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }

            SearchIconType.Close -> {
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.25f,
                        size.height * 0.25f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.75f,
                        size.height * 0.75f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.75f,
                        size.height * 0.25f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.25f,
                        size.height * 0.75f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }

            SearchIconType.History -> {
                drawArc(
                    color = color,
                    startAngle = -45f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(
                        size.width * 0.12f,
                        size.height * 0.12f
                    ),
                    size = androidx.compose.ui.geometry.Size(
                        size.width * 0.76f,
                        size.height * 0.76f
                    ),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = stroke
                    )
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.50f,
                        size.height * 0.28f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.50f,
                        size.height * 0.51f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.50f,
                        size.height * 0.51f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.68f,
                        size.height * 0.62f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }

            SearchIconType.TrackBadge -> {
                drawCircle(
                    color = color,
                    radius = size.width * 0.18f,
                    center = androidx.compose.ui.geometry.Offset(
                        size.width * 0.34f,
                        size.height * 0.72f
                    )
                )
                drawCircle(
                    color = color,
                    radius = size.width * 0.18f,
                    center = androidx.compose.ui.geometry.Offset(
                        size.width * 0.76f,
                        size.height * 0.62f
                    )
                )
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.48f,
                        size.height * 0.72f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.48f,
                        size.height * 0.24f
                    ),
                    strokeWidth = stroke.coerceAtLeast(1.4f),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.90f,
                        size.height * 0.62f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.90f,
                        size.height * 0.16f
                    ),
                    strokeWidth = stroke.coerceAtLeast(1.4f),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.48f,
                        size.height * 0.24f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.90f,
                        size.height * 0.16f
                    ),
                    strokeWidth = stroke.coerceAtLeast(1.4f),
                    cap = StrokeCap.Round
                )
            }

            SearchIconType.User -> {
                drawCircle(
                    color = color,
                    radius = size.width * 0.22f,
                    center = androidx.compose.ui.geometry.Offset(
                        size.width * 0.50f,
                        size.height * 0.34f
                    )
                )
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(
                        size.width * 0.18f,
                        size.height * 0.58f
                    ),
                    size = androidx.compose.ui.geometry.Size(
                        size.width * 0.64f,
                        size.height * 0.42f
                    ),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = stroke.coerceAtLeast(1.4f),
                        cap = StrokeCap.Round
                    )
                )
            }
        }
    }
}