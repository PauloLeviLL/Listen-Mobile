
package com.paulolevill.listen.mobile.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.data.auth.AuthEvent
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistDetailUiState
import com.paulolevill.listen.mobile.data.playlist.PlaylistListUiState
import com.paulolevill.listen.mobile.data.playlist.LocalPlaylistAvailability
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationController
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationUiState
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.toRecommendedAlbumsUi
import com.paulolevill.listen.mobile.data.remote.toRecommendedTracksUi
import com.paulolevill.listen.mobile.data.remote.CatalogSearchRepository
import com.paulolevill.listen.mobile.data.remote.CatalogSearchUiState
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.HomeTrendingUiState
import com.paulolevill.listen.mobile.data.remote.loadHomeTrendingUiState
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.album.AlbumScreen
import com.paulolevill.listen.mobile.ui.artist.ArtistScreen
import com.paulolevill.listen.mobile.ui.auth.AuthMode
import com.paulolevill.listen.mobile.ui.auth.AuthScreen
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationBar
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationItemUi
import com.paulolevill.listen.mobile.ui.home.components.CategoryFilters
import com.paulolevill.listen.mobile.ui.home.components.HomeHeader
import com.paulolevill.listen.mobile.ui.home.components.MiniPlayer
import com.paulolevill.listen.mobile.ui.home.components.QueueMiniPlayer
import com.paulolevill.listen.mobile.ui.home.components.YouTubeMiniPlayer
import com.paulolevill.listen.mobile.ui.home.components.ProfileDrawer
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumsSection
import com.paulolevill.listen.mobile.ui.home.components.RecommendedArtistsSection
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTracksGrid
import com.paulolevill.listen.mobile.ui.home.components.RecommendationsSection
import com.paulolevill.listen.mobile.ui.library.LibraryScreen
import com.paulolevill.listen.mobile.ui.playlist.AddTracksScreen
import com.paulolevill.listen.mobile.ui.playlist.CreatePlaylistScreen
import com.paulolevill.listen.mobile.ui.playlist.PlaylistScreen
import com.paulolevill.listen.mobile.ui.profile.ProfileScreen
import com.paulolevill.listen.mobile.ui.search.SearchScreen
import com.paulolevill.listen.mobile.ui.settings.SettingsScreen
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurface
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurfaceVariant
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceHigh
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceLow
import com.paulolevill.listen.mobile.playback.PlaybackController
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import kotlinx.coroutines.launch

private val HomeCategories = listOf(
    "Tudo",
    "Recomendado",
    "Em Alta",
    "Curtidas",
    "Histórico"
)

private val HomeTopBarBackground = Color(0xFF141416)

@Composable
fun HomeScreen(
    tracks: List<RecommendedTrackUi>,
    albums: List<RecommendedAlbumUi>,
    playlists: List<Playlist>,
    onCreatePlaylist: (String) -> Unit,
    playbackController: PlaybackController?,
    navigationItems: List<BottomNavigationItemUi>,
    selectedNavigationItem: String,
    onNavigationItemSelected: (String) -> Unit,
    onTrackClick: (RecommendedTrackUi) -> Unit,
    onCatalogTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    onCatalogAlbumPlay: (List<YouTubeCatalogTrack>) -> Unit = {},
    onAlbumClick: (RecommendedAlbumUi) -> Unit,
    onRelatedArtistClick: (ArtistCardDto) -> Unit = {},
    onQueueClick: () -> Unit,
    onPlayRecommendations: () -> Unit,
    onPlayPause: () -> Unit,
    onMiniPlayerClick: () -> Unit,
    onSkipPrevious: () -> Unit = {},
    onSkipNext: () -> Unit = {},
    selectedPlaylist: Playlist? = null,
    onPlaylistClick: (Playlist) -> Unit = {},
    onPlaylistBack: () -> Unit = {},
    onPlaylistRename: (String) -> Unit = {},
    onPlaylistCoverChange: (String?) -> Unit = {},
    onPlaylistVisibilityChange: (Boolean) -> Unit = {},
    onPlaylistShare: () -> Unit = {},
    onPlaylistAddTracks: () -> Unit = {},
    onPlaylistDelete: () -> Unit = {},
    isAddingTracks: Boolean = false,
    onAddTracksBack: () -> Unit = {},
    playlistListState: PlaylistListUiState = PlaylistListUiState.Idle,
    onRetryPlaylists: () -> Unit = {},
    playlistDetailState: PlaylistDetailUiState = PlaylistDetailUiState.Idle,
    onRetryPlaylistDetail: () -> Unit = {},
    modifier: Modifier = Modifier,
    onSearchClick: () -> Unit = {},
    onNotificationsClick: () -> Unit = {},
    onHistoryClick: () -> Unit = {},
    isSettingsOpen: Boolean = false,
    onSettingsOpen: () -> Unit = {},
    onSettingsClose: () -> Unit = {},
    onProfileEditClick: () -> Unit = {},
    onProfileSettingsClick: () -> Unit = {},
    onProfileOpen: () -> Unit = {},
    onProfileBack: () -> Unit = {},
    onProfileViewAllPlaylists: () -> Unit = {},
    selectedArtist: ArtistCardDto? = null,
    onArtistClick: (ArtistCardDto) -> Unit = {},
    onArtistBack: () -> Unit = {},
    selectedAlbum: RecommendedAlbumResponse? = null,
    onCatalogAlbumClick: (RecommendedAlbumResponse) -> Unit = {},
    onCatalogAlbumBack: () -> Unit = {},
    defaultVolume: Float = 1f,
    reduceMotion: Boolean = false,
    onDefaultVolumeChange: (Float) -> Unit = {},
    onReduceMotionChange: (Boolean) -> Unit = {},
    authState: AuthUiState = AuthSession.state.value,
    migrationController: PlaylistMigrationController? = null,
    migrationState: PlaylistMigrationUiState = PlaylistMigrationUiState.AwaitingAuthentication,
    localPlaylistAvailability: LocalPlaylistAvailability = LocalPlaylistAvailability.Checking,
    activeYouTubeTrack: YouTubeEmbedTrack? = null,
    activeQueueItem: PlaybackQueueItem? = null,
    isQueuePlaying: Boolean = false,
    queuePositionMs: Long? = null,
    queueDurationMs: Long? = null
) {
    var selectedCategory by remember {
        mutableStateOf("Tudo")
    }

    val recentSearches = remember {
        mutableStateListOf<String>()
    }

    val catalogSearchRepository = remember { CatalogSearchRepository() }
    var searchQuery by remember { mutableStateOf("") }
    var searchState by remember { mutableStateOf<CatalogSearchUiState>(CatalogSearchUiState.Idle) }
    var lastSearchedQuery by remember { mutableStateOf("") }

    LaunchedEffect(selectedNavigationItem) {
        if (selectedNavigationItem != "search") {
            searchQuery = ""
            searchState = CatalogSearchUiState.Idle
            lastSearchedQuery = ""
        }
    }

    val homeCoroutineScope = rememberCoroutineScope()
    val homeFeedRepository = remember { HomeFeedRepository() }
    val homeFeedController = remember { HomeFeedController(homeFeedRepository, homeCoroutineScope) }
    val homeFeedState by homeFeedController.state.collectAsState()

    LaunchedEffect(authState) {
        homeFeedController.setAuthenticated((authState as? AuthUiState.LoggedIn)?.user?.id)
    }

    LaunchedEffect(Unit) {
        homeFeedController.selectFilter(HomeFeedFilter.ALL)
    }

    fun retryHomeFeed() {
        homeFeedController.refresh()
    }

    var isCreateExpanded by remember {
        mutableStateOf(false)
    }

    var isProfileDrawerOpen by remember {
        mutableStateOf(false)
    }

    // A sessão vem do dono da tela e alimenta drawer, perfil e ações.
    val authUser = (authState as? AuthUiState.LoggedIn)?.user

    var authScreenVisible by remember {
        mutableStateOf(false)
    }
    var authMode by remember {
        mutableStateOf(AuthMode.Login)
    }
    var showLogoutConfirm by remember {
        mutableStateOf(false)
    }

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        AuthSession.events.collect { event ->
            when (event) {
                AuthEvent.SessionExpired -> Toast
                    .makeText(
                        context,
                        "Sua sessão expirou. Entre novamente.",
                        Toast.LENGTH_SHORT
                    )
                    .show()

                AuthEvent.SessionNotPersisted -> Toast
                    .makeText(
                        context,
                        "Sessão ativa apenas em memória. Não foi possível salvar seus dados de acesso.",
                        Toast.LENGTH_LONG
                    )
                    .show()
            }
        }
    }

    BackHandler(enabled = isProfileDrawerOpen) {
        isProfileDrawerOpen = false
    }

    BackHandler(enabled = selectedArtist != null && selectedAlbum == null) {
        onArtistBack()
    }

    BackHandler(enabled = selectedAlbum != null) {
        onCatalogAlbumBack()
    }

    val blurRadius by animateDpAsState(
        targetValue = if (isCreateExpanded) 3.dp else 0.dp,
        animationSpec = if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.9f,
                stiffness = 300f
            )
        },
        label = "createBackgroundBlur"
    )

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        if (selectedNavigationItem == "createPlaylist") {
            CreatePlaylistScreen(
                playlistNumber = playlists.size + 1,
                onCancel = {
                    onNavigationItemSelected("home")
                },
                onCreate = { name ->
                    onCreatePlaylist(name)
                    isCreateExpanded = false
                },
                modifier = Modifier.fillMaxSize()
            )
        } else if (authScreenVisible) {
            AuthScreen(
                mode = authMode,
                onBack = { authScreenVisible = false },
                onModeChange = { authMode = it },
                onAuthenticated = { authScreenVisible = false },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val imeInsets = WindowInsets.ime
            val isAddTracksActive = isAddingTracks && selectedPlaylist != null

            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .blur(blurRadius)
                    ) {
                        if (selectedAlbum != null) {
                            AlbumScreen(
                                album = selectedAlbum,
                                onBack = onCatalogAlbumBack,
                                onTrackClick = onCatalogTrackClick,
                                onPlayAlbum = onCatalogAlbumPlay,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (selectedArtist != null) {
                            ArtistScreen(
                                artist = selectedArtist,
                                onBack = onArtistBack,
                                onCatalogAlbumClick = onCatalogAlbumClick,
                                onTrackClick = onCatalogTrackClick,
                                onRelatedArtistClick = onRelatedArtistClick,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (isSettingsOpen) {
                            SettingsScreen(
                                defaultVolume = defaultVolume,
                                reduceMotion = reduceMotion,
                                onDefaultVolumeChange = onDefaultVolumeChange,
                                onReduceMotionChange = onReduceMotionChange,
                                onBack = {
                                    onSettingsClose()
                                },
                                onSignOut = {
                                    showLogoutConfirm = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                        } else if (isAddingTracks && selectedPlaylist != null) {
                            AddTracksScreen(
                                playlistName = selectedPlaylist.name,
                                onBack = onAddTracksBack,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (selectedPlaylist != null) {
                            PlaylistScreen(
                                playlist = selectedPlaylist,
                                onBack = onPlaylistBack,
                                onRename = onPlaylistRename,
                                onCoverChange = onPlaylistCoverChange,
                                onShare = onPlaylistShare,
                                onAddTracks = onPlaylistAddTracks,
                                onDelete = onPlaylistDelete,
                                detailState = playlistDetailState,
                                onDetailRetry = onRetryPlaylistDetail,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            when (selectedNavigationItem) {

                                "search" -> {
                                    SearchScreen(
                                        recentSearches = recentSearches,
                                        searchState = searchState,
                                        onPerformSearch = { q ->
                                            when (val result = catalogSearchRepository.searchOverview(q)) {
                                                is ApiResult.Success -> {
                                                    val data = result.data
                                                    val isEmpty = data.tracks.isEmpty() && data.albums.isEmpty() && data.artists.isEmpty()
                                                    if (isEmpty) CatalogSearchUiState.Empty else CatalogSearchUiState.Success(data)
                                                }
                                                is ApiResult.HttpError -> CatalogSearchUiState.Error("Não foi possível carregar os resultados.")
                                                is ApiResult.NetworkError -> CatalogSearchUiState.Error("Sem conexão com a internet.")
                                                is ApiResult.Timeout -> CatalogSearchUiState.Error("A busca demorou demais. Tente novamente.")
                                                is ApiResult.InvalidResponse -> CatalogSearchUiState.Error("Resposta inválida do servidor.")
                                            }
                                        },
                                        onSearchStateChange = { searchState = it },
                                        onBack = {
                                            onNavigationItemSelected("home")
                                        },
                                        onSearchSubmitted = { search ->
                                            recentSearches.remove(search)
                                            recentSearches.add(0, search)

                                            if (recentSearches.size > 20) {
                                                recentSearches.removeAt(
                                                    recentSearches.lastIndex
                                                )
                                            }
                                        },
                                        onRemoveRecentSearch = { search ->
                                            recentSearches.remove(search)
                                        },
                                        onArtistClick = onArtistClick,
                                        onCatalogAlbumClick = onCatalogAlbumClick,
                                        onTrackClick = onCatalogTrackClick,
                                        query = searchQuery,
                                        onQueryChange = { searchQuery = it },
                                        lastSearchedQuery = lastSearchedQuery,
                                        onLastSearchedQueryChange = { lastSearchedQuery = it },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                "library" -> {
                                    LibraryScreen(
                                        playlistListState = playlistListState,
                                        onRetryPlaylists = onRetryPlaylists,
                                        onPlaylistClick = onPlaylistClick,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                "profile" -> {
                                    ProfileScreen(
                                        playlistListState = playlistListState,
                                        onRetryPlaylists = onRetryPlaylists,
                                        onPlaylistClick = onPlaylistClick,
                                        authUser = authUser,
                                        authenticatedSession = authState as? AuthUiState.LoggedIn,
                                        migrationController = migrationController,
                                        migrationState = migrationState,
                                        localPlaylistAvailability = localPlaylistAvailability,
                                        onEditClick = onProfileEditClick,
                                        onSettingsClick = onProfileSettingsClick,
                                        onBack = onProfileBack,
                                        onViewAllPlaylists = onProfileViewAllPlaylists,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                else -> {
                                    // Home original restaurada.
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                    ) {
                                        // Topbar: dimensões e posição originais.
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .offset(y = 0.dp)
                                                .background(HomeTopBarBackground)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 20.dp)
                                                    .padding(
                                                        top = 8.dp,
                                                        bottom = 12.dp
                                                    )
                                                    .height(48.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                HomeHeader(
                                                    onClick = {
                                                        isProfileDrawerOpen = true
                                                    }
                                                )

                                                CategoryFilters(
                                                    categories = HomeCategories,
                                                    selectedCategory = selectedCategory,
                                                    onCategorySelected = { category ->
                                                        selectedCategory = category
                                                        homeFeedController.selectFilter(
                                                            HomeFeedFilter.entries.firstOrNull { it.label == category }
                                                                ?: HomeFeedFilter.ALL
                                                        )
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }

                                        // Conteúdo principal da Home.
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                                .verticalScroll(rememberScrollState())
                                                .padding(horizontal = 20.dp)
                                        ) {
                                            Spacer(
                                                modifier = Modifier.height(28.dp)
                                            )

                                            RecommendationsSection(
                                                onQueueClick = onQueueClick,
                                                onPlayClick = onPlayRecommendations
                                            )

                                            Spacer(
                                                modifier = Modifier.height(20.dp)
                                            )

                                            when (homeFeedState.selectedFilter) {
                                                HomeFeedFilter.RECOMMENDED -> {
                                                    when (val state = homeFeedState.recommendationsState) {
                                                        HomeFeedLoadState.Loading -> HomeTrendingLoading()
                                                        is HomeFeedLoadState.Error -> HomeTrendingError(
                                                            message = state.message,
                                                            onRetry = { retryHomeFeed() }
                                                        )
                                                        HomeFeedLoadState.Empty -> HomeTrendingEmpty()
                                                        else -> {
                                                            val recommendations = homeFeedState.recommendations
                                                            if (recommendations == null) {
                                                                HomeTrendingEmpty()
                                                            } else {
                                                                recommendations.shelves.forEach { shelf ->
                                                                    if (shelf.tracks.isNotEmpty()) {
                                                                        Text(
                                                                            text = shelf.title,
                                                                            color = Color.White,
                                                                            fontSize = 19.sp,
                                                                            fontWeight = FontWeight.SemiBold
                                                                        )
                                                                        Spacer(modifier = Modifier.height(12.dp))
                                                                        RecommendedTracksGrid(
                                                                            tracks = shelf.tracks.toRecommendedTracksUi(),
                                                                            onTrackClick = onTrackClick,
                                                                            likedIds = homeFeedState.likedIds,
                                                                            onLikeClick = { track ->
                                                                                homeFeedController.toggleLike(track)
                                                                            }
                                                                        )
                                                                        Spacer(modifier = Modifier.height(20.dp))
                                                                    }
                                                                }
                                                                if (recommendations.albums.isNotEmpty()) {
                                                                    RecommendedAlbumsSection(
                                                                        title = "Álbuns recomendados",
                                                                        albums = recommendations.toRecommendedAlbumsUi(),
                                                                        onAlbumClick = onAlbumClick
                                                                    )
                                                                    Spacer(modifier = Modifier.height(20.dp))
                                                                }
                                                                if (recommendations.artists.isNotEmpty()) {
                                                                    RecommendedArtistsSection(
                                                                        title = "Artistas para você",
                                                                        artists = recommendations.artists,
                                                                        onArtistClick = onArtistClick
                                                                    )
                                                                    Spacer(modifier = Modifier.height(20.dp))
                                                                }
                                                            }
                                                        }
                                                    }
                                                }

                                                HomeFeedFilter.TRENDING -> {
                                                    when (val state = homeFeedState.trendingState) {
                                                        HomeFeedLoadState.Loading -> HomeTrendingLoading()
                                                        is HomeFeedLoadState.Error -> HomeTrendingError(
                                                            message = state.message,
                                                            onRetry = { retryHomeFeed() }
                                                        )
                                                        HomeFeedLoadState.Empty -> HomeTrendingEmpty()
                                                        else -> RecommendedTracksGrid(
                                                            tracks = homeFeedState.trending,
                                                            onTrackClick = onTrackClick,
                                                            likedIds = homeFeedState.likedIds,
                                                            onLikeClick = { track ->
                                                                homeFeedController.toggleLike(track)
                                                            }
                                                        )
                                                    }
                                                }

                                                HomeFeedFilter.LIKED -> {
                                                    when (val state = homeFeedState.likedState) {
                                                        HomeFeedLoadState.Loading -> HomeTrendingLoading()
                                                        is HomeFeedLoadState.Error -> HomeTrendingError(
                                                            message = state.message,
                                                            onRetry = { retryHomeFeed() }
                                                        )
                                                        HomeFeedLoadState.Empty -> HomeTrendingEmpty()
                                                        else -> RecommendedTracksGrid(
                                                            tracks = homeFeedState.liked,
                                                            onTrackClick = onTrackClick,
                                                            likedIds = homeFeedState.likedIds,
                                                            onLikeClick = { track ->
                                                                homeFeedController.toggleLike(track)
                                                            }
                                                        )
                                                    }
                                                }

                                                HomeFeedFilter.HISTORY -> {
                                                    when (val state = homeFeedState.historyState) {
                                                        HomeFeedLoadState.Loading -> HomeTrendingLoading()
                                                        is HomeFeedLoadState.Error -> HomeTrendingError(
                                                            message = state.message,
                                                            onRetry = { retryHomeFeed() }
                                                        )
                                                        HomeFeedLoadState.Empty -> HomeTrendingEmpty()
                                                        else -> RecommendedTracksGrid(
                                                            tracks = homeFeedState.history,
                                                            onTrackClick = onTrackClick,
                                                            likedIds = homeFeedState.likedIds,
                                                            onLikeClick = { track ->
                                                                homeFeedController.toggleLike(track)
                                                            }
                                                        )
                                                    }
                                                }

                                                HomeFeedFilter.ALL -> {
                                                    val recommendations = homeFeedState.recommendations
                                                    if (recommendations != null) {
                                                        recommendations.shelves.forEach { shelf ->
                                                            if (shelf.tracks.isNotEmpty()) {
                                                                Text(
                                                                    text = shelf.title,
                                                                    color = Color.White,
                                                                    fontSize = 19.sp,
                                                                    fontWeight = FontWeight.SemiBold
                                                                )
                                                                Spacer(modifier = Modifier.height(12.dp))
                                                                RecommendedTracksGrid(
                                                                    tracks = shelf.tracks.toRecommendedTracksUi(),
                                                                    onTrackClick = onTrackClick,
                                                                    likedIds = homeFeedState.likedIds,
                                                                    onLikeClick = { track ->
                                                                        homeFeedController.toggleLike(track)
                                                                    }
                                                                )
                                                                Spacer(modifier = Modifier.height(20.dp))
                                                            }
                                                        }
                                                        if (recommendations.albums.isNotEmpty()) {
                                                            RecommendedAlbumsSection(
                                                                title = "Álbuns recomendados",
                                                                albums = recommendations.toRecommendedAlbumsUi(),
                                                                onAlbumClick = onAlbumClick
                                                            )
                                                            Spacer(modifier = Modifier.height(20.dp))
                                                        }
                                                        if (recommendations.artists.isNotEmpty()) {
                                                            RecommendedArtistsSection(
                                                                title = "Artistas para você",
                                                                artists = recommendations.artists,
                                                                onArtistClick = onArtistClick
                                                            )
                                                            Spacer(modifier = Modifier.height(20.dp))
                                                        }
                                                    } else if (homeFeedState.recommendationsState is HomeFeedLoadState.Loading) {
                                                        HomeTrendingLoading()
                                                    } else if (homeFeedState.recommendationsState is HomeFeedLoadState.Error) {
                                                        HomeTrendingError(
                                                            message = (homeFeedState.recommendationsState as HomeFeedLoadState.Error).message,
                                                            onRetry = { retryHomeFeed() }
                                                        )
                                                    }

                                                    when (val trending = homeFeedState.trendingState) {
                                                        HomeFeedLoadState.Loading -> HomeTrendingLoading()
                                                        is HomeFeedLoadState.Error -> HomeTrendingError(
                                                            message = trending.message,
                                                            onRetry = { retryHomeFeed() }
                                                        )
                                                        HomeFeedLoadState.Empty -> Unit
                                                        else -> {
                                                            if (homeFeedState.trending.isNotEmpty()) {
                                                                Text(
                                                                    text = "Em alta",
                                                                    color = Color.White,
                                                                    fontSize = 19.sp,
                                                                    fontWeight = FontWeight.SemiBold
                                                                )
                                                                Spacer(modifier = Modifier.height(12.dp))
                                                                RecommendedTracksGrid(
                                                                    tracks = homeFeedState.trending,
                                                                    onTrackClick = onTrackClick,
                                                                    likedIds = homeFeedState.likedIds,
                                                                    onLikeClick = { track ->
                                                                        homeFeedController.toggleLike(track)
                                                                    }
                                                                )
                                                                Spacer(modifier = Modifier.height(20.dp))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Conjunto inferior: MiniPlayer / painel Criar + Tabbar.
                    Column(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Transição única entre MiniPlayer e painel Criar.
                        AnimatedContent(
                            targetState = isCreateExpanded,
                            transitionSpec = {
                                if (reduceMotion) {
                                    fadeIn(snap()) togetherWith fadeOut(snap())
                                } else if (targetState) {
                                    (
                                            slideInVertically(
                                                animationSpec = spring(
                                                    dampingRatio = 0.85f,
                                                    stiffness = 350f
                                                ),
                                                initialOffsetY = { height -> height }
                                            ) + fadeIn(
                                                animationSpec = spring(
                                                    dampingRatio = 0.9f,
                                                    stiffness = 350f
                                                )
                                            )
                                            ) togetherWith (
                                            slideOutVertically(
                                                animationSpec = spring(
                                                    dampingRatio = 0.85f,
                                                    stiffness = 350f
                                                ),
                                                targetOffsetY = { height -> -height / 4 }
                                            ) + fadeOut(
                                                animationSpec = spring(
                                                    dampingRatio = 0.9f,
                                                    stiffness = 350f
                                                )
                                            )
                                            )
                                } else {
                                    (
                                            slideInVertically(
                                                animationSpec = spring(
                                                    dampingRatio = 0.85f,
                                                    stiffness = 350f
                                                ),
                                                initialOffsetY = { height -> height }
                                            ) + fadeIn(
                                                animationSpec = spring(
                                                    dampingRatio = 0.9f,
                                                    stiffness = 350f
                                                )
                                            )
                                            ) togetherWith (
                                            slideOutVertically(
                                                animationSpec = spring(
                                                    dampingRatio = 0.85f,
                                                    stiffness = 350f
                                                ),
                                                targetOffsetY = { height -> height }
                                            ) + fadeOut(
                                                animationSpec = spring(
                                                    dampingRatio = 0.9f,
                                                    stiffness = 350f
                                                )
                                            )
                                            )
                                }
                            },
                            label = "createPanelTransition"
                        ) { expanded ->
                            if (expanded) {
                                // Painel Criar.
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(
                                            RoundedCornerShape(
                                                topStart = 20.dp,
                                                topEnd = 20.dp
                                            )
                                        )
                                        .background(Color(0xFF1C1C20))
                                        .border(
                                            width = 1.dp,
                                            color = Color.White.copy(alpha = 0.08f),
                                            shape = RoundedCornerShape(
                                                topStart = 20.dp,
                                                topEnd = 20.dp
                                            )
                                        )
                                        .padding(
                                            horizontal = 24.dp,
                                            vertical = 20.dp
                                        ),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                isCreateExpanded = false
                                                onNavigationItemSelected("createPlaylist")
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                                    ) {
                                        Text(
                                            text = "♫",
                                            color = Color.White,
                                            fontSize = 38.sp,
                                            fontWeight = FontWeight.Normal
                                        )

                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Playlist",
                                                color = Color.White,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )

                                            Text(
                                                text = "Crie uma playlist com suas músicas",
                                                color = Color(0xFFA1A1AA),
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            } else {
                                val currentController = playbackController
                                when {
                                    activeQueueItem is PlaybackQueueItem.YouTube -> {
                                        YouTubeMiniPlayer(
                                            track = activeQueueItem.track,
                                            onClick = onMiniPlayerClick,
                                            isPlaying = isQueuePlaying,
                                            onPlayPause = onPlayPause,
                                            onSkipPrevious = onSkipPrevious,
                                            onSkipNext = onSkipNext
                                        )
                                    }
                                    activeQueueItem != null -> {
                                        QueueMiniPlayer(
                                            title = activeQueueItem.title,
                                            artist = activeQueueItem.artist,
                                            artworkUri = activeQueueItem.artworkUri,
                                            isPlaying = isQueuePlaying,
                                            positionMs = queuePositionMs,
                                            durationMs = queueDurationMs ?: activeQueueItem.durationMs,
                                            onPlayPause = onPlayPause,
                                            onClick = onMiniPlayerClick,
                                            onSkipPrevious = onSkipPrevious,
                                            onSkipNext = onSkipNext
                                        )
                                    }
                                    activeYouTubeTrack != null -> {
                                        YouTubeMiniPlayer(
                                            track = activeYouTubeTrack,
                                            onClick = onMiniPlayerClick,
                                            isPlaying = isQueuePlaying,
                                            onPlayPause = onPlayPause,
                                            onSkipPrevious = onSkipPrevious,
                                            onSkipNext = onSkipNext
                                        )
                                    }
                                    currentController != null &&
                                        currentController.queueItemCount.intValue > 0 &&
                                        currentController.currentQueueIndex.intValue >= 0 -> {
                                        MiniPlayer(
                                            controller = currentController,
                                            onPlayPause = onPlayPause,
                                            onClick = onMiniPlayerClick,
                                            onSkipPrevious = onSkipPrevious,
                                            onSkipNext = onSkipNext
                                        )
                                    }
                                }
                            }
                        }

                        // Tabbar sempre visível.
                        BottomNavigationBar(
                            items = navigationItems,
                            selectedItemId = selectedNavigationItem,
                            onItemSelected = { item ->
                                onSettingsClose()
                                onNavigationItemSelected(item)
                            },
                            isCreateExpanded = isCreateExpanded,
                            onCreateExpandedChange = { expanded ->
                                isCreateExpanded = expanded
                            }
                        )
                    }
                }
            ) { measurables, constraints ->
                val contentMeasurable = measurables[0]
                val bottomBarMeasurable = measurables[1]

                val bottomBarPlaceable = bottomBarMeasurable.measure(
                    constraints.copy(minHeight = 0)
                )

                val imeBottom = if (isAddTracksActive) {
                    imeInsets.getBottom(this)
                } else {
                    0
                }

                val reservedBottom = maxOf(bottomBarPlaceable.height, imeBottom)
                val contentHeight = if (constraints.hasBoundedHeight) {
                    (constraints.maxHeight - reservedBottom).coerceAtLeast(0)
                } else {
                    constraints.maxHeight
                }

                val contentPlaceable = contentMeasurable.measure(
                    constraints.copy(
                        minHeight = if (constraints.hasBoundedHeight) contentHeight else 0,
                        maxHeight = contentHeight
                    )
                )

                val layoutHeight = if (constraints.hasBoundedHeight) {
                    constraints.maxHeight
                } else {
                    contentPlaceable.height + bottomBarPlaceable.height
                }

                layout(constraints.maxWidth, layoutHeight) {
                    bottomBarPlaceable.placeRelative(
                        x = 0,
                        y = layoutHeight - bottomBarPlaceable.height
                    )
                    contentPlaceable.placeRelative(
                        x = 0,
                        y = 0
                    )
                }
            }
        }

        // Drawer sobreposto à tela inteira, inclusive MiniPlayer e Tabbar.
        ProfileDrawer(
            visible = isProfileDrawerOpen,
            onDismiss = {
                isProfileDrawerOpen = false
            },
            onRecentesClick = {
                isProfileDrawerOpen = false
                onHistoryClick()
            },
            authUser = authUser,
            onLoginClick = {
                authMode = AuthMode.Login
                authScreenVisible = true
            },
            onRegisterClick = {
                authMode = AuthMode.Register
                authScreenVisible = true
            },
            onLogoutClick = {
                showLogoutConfirm = true
            },
            onProfileClick = {
                isProfileDrawerOpen = false
                onProfileOpen()
            },
            onSettingsClick = {
                isProfileDrawerOpen = false
                onSettingsOpen()
            },
            reduceMotion = reduceMotion
        )

        if (showLogoutConfirm) {
            AlertDialog(
                onDismissRequest = { showLogoutConfirm = false },
                containerColor = Color(0xFF141416),
                title = {
                    Text(
                        text = "Sair da conta",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                },
                text = {
                    Text(
                        text = "Suas playlists continuam salvas neste dispositivo. Você poderá entrar novamente quando quiser.",
                        color = Color(0xFFA1A1AA),
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLogoutConfirm = false
                            homeCoroutineScope.launch {
                                AuthSession.logoutAwaiting()
                            }
                        }
                    ) {
                        Text(
                            text = "Sair",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showLogoutConfirm = false }
                    ) {
                        Text(
                            text = "Cancelar",
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun HomeTrendingLoading() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                color = ListenOnSurface,
                strokeWidth = 2.dp
            )

            Spacer(
                modifier = Modifier.height(14.dp)
            )

            Text(
                text = "Carregando tendências...",
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun HomeTrendingEmpty() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Nenhuma tendência disponível no momento.",
            color = ListenOnSurfaceVariant,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun HomeTrendingError(
    message: String,
    onRetry: () -> Unit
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
                text = "Não foi possível carregar as tendências",
                color = ListenOnSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(
                modifier = Modifier.height(7.dp)
            )

            Text(
                text = message,
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )

            Spacer(
                modifier = Modifier.height(14.dp)
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(ListenSurfaceHigh)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Tentar novamente",
                    color = ListenOnSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
