package com.paulolevill.listen.mobile.ui.home

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.paulolevill.listen.mobile.ui.components.rememberSizedImageRequest
import com.paulolevill.listen.mobile.ui.components.stableAlbumKey
import com.paulolevill.listen.mobile.ui.components.stableUniqueKeys
import androidx.media3.common.util.UnstableApi
import com.paulolevill.listen.mobile.data.auth.AuthEvent
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.likes.LikedAlbumsState
import com.paulolevill.listen.mobile.data.likes.LikedTracksState
import com.paulolevill.listen.mobile.data.likes.likeKey
import com.paulolevill.listen.mobile.data.likes.toCatalogTrack
import com.paulolevill.listen.mobile.data.playlist.LocalPlaylistAvailability
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistDetailUiState
import com.paulolevill.listen.mobile.data.playlist.PlaylistListUiState
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationController
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationUiState
import com.paulolevill.listen.mobile.data.recommendations.RecommendationExposureTracker
import com.paulolevill.listen.mobile.data.recommendations.hasMeaningfulViewportIntersection
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.CatalogSearchRepository
import com.paulolevill.listen.mobile.data.remote.CatalogSearchStreamEvent
import com.paulolevill.listen.mobile.data.remote.CatalogSearchStreamHttpException
import com.paulolevill.listen.mobile.data.remote.CatalogSearchUiState
import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import com.paulolevill.listen.mobile.data.remote.reduceCatalogSearchStreamEvent
import com.paulolevill.listen.mobile.data.search.RecentSearchEntry
import com.paulolevill.listen.mobile.data.search.RecentSearchTracksStore
import com.paulolevill.listen.mobile.data.search.SharedPreferencesRecentSearchKeyValueStore
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.remote.toRecommendedAlbumUi
import com.paulolevill.listen.mobile.data.remote.toRecommendedAlbumsUi
import com.paulolevill.listen.mobile.data.remote.toRecommendedTracksUi
import com.paulolevill.listen.mobile.data.remote.toCatalogTrack
import com.paulolevill.listen.mobile.playback.PlaybackController
import com.paulolevill.listen.mobile.playback.PlaybackQueueContext
import com.paulolevill.listen.mobile.playback.PlaybackQueueContextType
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.resolveShelfContextType
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import com.paulolevill.listen.mobile.ui.album.AlbumScreen
import com.paulolevill.listen.mobile.ui.artist.ArtistScreen
import com.paulolevill.listen.mobile.ui.auth.AuthMode
import com.paulolevill.listen.mobile.ui.auth.AuthScreen
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationBar
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationItemUi
import com.paulolevill.listen.mobile.ui.home.components.CategoryFilters
import com.paulolevill.listen.mobile.ui.home.components.HomeHeader
import com.paulolevill.listen.mobile.ui.home.components.MiniPlayer
import com.paulolevill.listen.mobile.ui.home.components.ProfileDrawer
import com.paulolevill.listen.mobile.ui.home.components.QueueMiniPlayer
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumUi
import com.paulolevill.listen.mobile.ui.home.components.PublicPlaylistsSection
import com.paulolevill.listen.mobile.ui.home.components.PublicPlaylistsUiState
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumsSection
import com.paulolevill.listen.mobile.ui.home.components.loadPlayedCommunityPlaylists
import com.paulolevill.listen.mobile.ui.home.components.RecommendedArtistsSection
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import com.paulolevill.listen.mobile.ui.home.components.YouTubeMiniPlayer
import com.paulolevill.listen.mobile.ui.library.LibraryScreen
import com.paulolevill.listen.mobile.ui.playlist.AddTracksScreen
import com.paulolevill.listen.mobile.ui.playlist.AddTracksSubmitResult
import com.paulolevill.listen.mobile.ui.playlist.CreatePlaylistScreen
import com.paulolevill.listen.mobile.data.social.isSameUser
import com.paulolevill.listen.mobile.ui.playlist.PlaylistScreen
import com.paulolevill.listen.mobile.ui.playlist.addTrackCandidateKey
import com.paulolevill.listen.mobile.ui.profile.ProfileScreen
import com.paulolevill.listen.mobile.ui.profile.PublicUserProfileScreen
import com.paulolevill.listen.mobile.ui.search.SearchScreen
import com.paulolevill.listen.mobile.ui.settings.SettingsScreen
import com.paulolevill.listen.mobile.ui.theme.AlbumArtworkTheme
import com.paulolevill.listen.mobile.ui.theme.DEFAULT_ALBUM_ARTWORK_THEME
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurface
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurfaceVariant
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceHigh
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceLow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val HomeCategories = listOf(
    "Tudo",
    "Recomendado",
    "Em Alta",
    "Curtidas",
    "Histórico"
)

private val HomeTopBarBackground = Color(0xFF141416)
private val HomeCanvasBackground = Color(0xFF0A0A0C)
private val HomeAmbientGlow = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF1F1D2B).copy(alpha = 0.55f),
        Color(0xFF0A0A0C).copy(alpha = 0.0f)
    )
)

@androidx.annotation.OptIn(UnstableApi::class)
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
    onSearchTrackClick: (YouTubeCatalogTrack) -> Unit = onCatalogTrackClick,
    onCatalogTrackClickFromPlaylist: (YouTubeCatalogTrack, String) -> Unit = { track, _ ->
        onCatalogTrackClick(track)
    },
    onAddToQueue: (YouTubeCatalogTrack) -> Unit = {},
    onPlayContext: (List<YouTubeCatalogTrack>, Int, PlaybackQueueContext, String?) -> Unit = { tracks, startIndex, _, playlistId ->
        tracks.getOrNull(startIndex)?.let { track ->
            if (playlistId != null) onCatalogTrackClickFromPlaylist(track, playlistId)
            else onCatalogTrackClick(track)
        }
    },
    activeQueueContext: PlaybackQueueContext = PlaybackQueueContext(),
    onTogglePlaylistShuffle: (String) -> Unit = {},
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
    onPlaylistPickCover: (Playlist) -> Unit = {},
    onPlaylistVisibilityChange: (Boolean) -> Unit = {},
    onPlaylistShare: () -> Unit = {},
    onPlaylistAddTracks: () -> Unit = {},
    onPlaylistDelete: () -> Unit = {},
    isAddingTracks: Boolean = false,
    onAddTracksBack: () -> Unit = {},
    onConfirmAddTracks: suspend (List<YouTubeCatalogTrack>) -> AddTracksSubmitResult = {
        AddTracksSubmitResult(addedCount = 0, duplicateCount = 0)
    },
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
    selectedPublicUsername: String? = null,
    onPublicUserClick: (String) -> Unit = {},
    onPublicUserBack: () -> Unit = {},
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
    queueDurationMs: Long? = null,
    queuePositionMsProvider: () -> Long? = { queuePositionMs },
    queueDurationMsProvider: () -> Long? = { queueDurationMs },
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLikeTrack: (YouTubeCatalogTrack) -> Unit = {},
    likedAlbumsState: LikedAlbumsState = LikedAlbumsState(),
    onToggleLikeAlbum: (RecommendedAlbumResponse) -> Unit = {},
    onRefreshLikes: () -> Unit = {},
    artworkTheme: AlbumArtworkTheme = DEFAULT_ALBUM_ARTWORK_THEME,
    exposureTracker: RecommendationExposureTracker? = null,
    exposureScope: kotlinx.coroutines.CoroutineScope? = null
) {
    var selectedCategory by remember { mutableStateOf("Tudo") }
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
    val homeFeedState = homeFeedController.state.collectAsState().value

    LaunchedEffect(authState) {
        homeFeedController.setAuthenticated((authState as? AuthUiState.LoggedIn)?.user?.id)
    }

    LaunchedEffect(Unit) {
        homeFeedController.selectFilter(HomeFeedFilter.ALL)
    }

    fun retryHomeFeed() {
        if (homeFeedState.selectedFilter == HomeFeedFilter.LIKED) {
            onRefreshLikes()
        } else {
            homeFeedController.refresh()
        }
    }

    var isCreateExpanded by remember { mutableStateOf(false) }
    var isProfileDrawerOpen by remember { mutableStateOf(false) }
    val authUser = (authState as? AuthUiState.LoggedIn)?.user
    val recentContext = LocalContext.current
    val recentSearchTracksStore = remember(recentContext) {
        RecentSearchTracksStore(SharedPreferencesRecentSearchKeyValueStore(recentContext))
    }
    val recentSearchOwnerKey = recentSearchTracksStore.ownerKey(authUser?.id)
    val latestRecentSearchOwnerKey = rememberUpdatedState(recentSearchOwnerKey)
    val authUserId = authUser?.id
    val latestAuthUserId = rememberUpdatedState(authUserId)

    val effectiveExposureScope = exposureScope ?: homeCoroutineScope
    val recommendationsPresentationId = if (
        homeFeedState.recommendations != null && homeFeedState.recommendationsLoadId > 0L
    ) {
        "load:${homeFeedState.recommendationsLoadId}"
    } else {
        null
    }

    LaunchedEffect(recommendationsPresentationId, authUserId, exposureTracker) {
        val tracker = exposureTracker ?: return@LaunchedEffect
        val presentationId = recommendationsPresentationId ?: return@LaunchedEffect
        if (!authUserId.isNullOrBlank()) {
            tracker.ensureExposureSession(authUserId, presentationId)
            effectiveExposureScope.launch { tracker.flushPending() }
        }
    }

    LaunchedEffect(selectedNavigationItem, authUserId, exposureTracker) {
        val tracker = exposureTracker ?: return@LaunchedEffect
        if (selectedNavigationItem == "home" && !authUserId.isNullOrBlank()) {
            effectiveExposureScope.launch { tracker.flushPending() }
        }
    }

    val homeFeedContentOnShown: (String, RecommendedTrackUi) -> Unit = { shelfId, track ->
        val provider = track.provider
        val externalId = track.externalId
        if (!provider.isNullOrBlank() && !externalId.isNullOrBlank()) {
            exposureTracker?.let { tracker ->
                if (tracker.recordShown(shelfId, provider, externalId)) {
                    effectiveExposureScope.launch {
                        tracker.persistBufferedEvents()
                        tracker.flushPending()
                    }
                }
            }
        }
    }
    val homeFeedContentOnClicked: (String, RecommendedTrackUi) -> Unit = { shelfId, track ->
        val provider = track.provider
        val externalId = track.externalId
        if (!provider.isNullOrBlank() && !externalId.isNullOrBlank()) {
            exposureTracker?.let { tracker ->
                tracker.recordClicked(shelfId, provider, externalId)
                effectiveExposureScope.launch {
                    tracker.persistBufferedEvents()
                    tracker.flushPending()
                }
            }
        }
    }
    var publicPlaylistsState by remember(authUserId) {
        mutableStateOf<PublicPlaylistsUiState>(
            if (authUserId.isNullOrBlank()) PublicPlaylistsUiState.Empty else PublicPlaylistsUiState.Loading
        )
    }
    var publicPlaylistsRetryNonce by remember(authUserId) { mutableIntStateOf(0) }
    LaunchedEffect(authUserId, publicPlaylistsRetryNonce, selectedNavigationItem) {
        val ownerSnapshot = authUserId?.trim()?.takeIf { it.isNotEmpty() }
        if (ownerSnapshot == null) {
            publicPlaylistsState = PublicPlaylistsUiState.Empty
            return@LaunchedEffect
        }
        if (selectedNavigationItem != "home" && publicPlaylistsState !is PublicPlaylistsUiState.Idle) {
            return@LaunchedEffect
        }
        if (publicPlaylistsState !is PublicPlaylistsUiState.Success) {
            publicPlaylistsState = PublicPlaylistsUiState.Loading
        }
        val loaded = loadPlayedCommunityPlaylists(
            currentUserId = ownerSnapshot,
            fetchPlayedPlaylists = {
                ApiClient.safeApiCall { ApiClient.homeApi.getPlayedPlaylists() }
            }
        )
        if (latestAuthUserId.value?.trim() == ownerSnapshot) {
            publicPlaylistsState = loaded
        }
    }
    var recentSearchEntries by remember(recentSearchOwnerKey) {
        mutableStateOf<List<RecentSearchEntry>>(emptyList())
    }
    LaunchedEffect(recentSearchTracksStore, recentSearchOwnerKey) {
        val loaded = withContext(Dispatchers.IO) {
            recentSearchTracksStore.loadItems(recentSearchOwnerKey)
        }
        if (latestRecentSearchOwnerKey.value == recentSearchOwnerKey) {
            recentSearchEntries = loaded
        }
    }

    var authScreenVisible by remember { mutableStateOf(false) }
    var authMode by remember { mutableStateOf(AuthMode.Login) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        AuthSession.events.collect { event ->
            when (event) {
                AuthEvent.SessionExpired -> Toast
                    .makeText(context, "Sua sessão expirou. Entre novamente.", Toast.LENGTH_SHORT)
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

    BackHandler(enabled = isProfileDrawerOpen) { isProfileDrawerOpen = false }
    BackHandler(enabled = selectedPublicUsername != null && selectedAlbum == null && selectedArtist == null) { onPublicUserBack() }
    BackHandler(enabled = selectedArtist != null && selectedAlbum == null) { onArtistBack() }
    BackHandler(enabled = selectedAlbum != null) { onCatalogAlbumBack() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HomeCanvasBackground)
    ) {
        if (selectedNavigationItem == "createPlaylist") {
            CreatePlaylistScreen(
                playlistNumber = playlists.size + 1,
                onCancel = { onNavigationItemSelected("home") },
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
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                        if (selectedAlbum != null) {
                            AlbumScreen(
                                album = selectedAlbum,
                                onBack = onCatalogAlbumBack,
                                onTrackClick = onCatalogTrackClick,
                                onPlayAlbum = onCatalogAlbumPlay,
                                likedTracksState = likedTracksState,
                                onToggleLike = onToggleLikeTrack,
                                isAlbumLiked = likedAlbumsState.isLiked(selectedAlbum),
                                onToggleAlbumLike = { onToggleLikeAlbum(selectedAlbum) },
                                modifier = Modifier.weight(1f)
                            )
                        } else if (selectedArtist != null) {
                            ArtistScreen(
                                artist = selectedArtist,
                                onBack = onArtistBack,
                                onCatalogAlbumClick = onCatalogAlbumClick,
                                onTrackClick = onCatalogTrackClick,
                                onRelatedArtistClick = onRelatedArtistClick,
                                likedTracksState = likedTracksState,
                                onToggleLike = onToggleLikeTrack,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (isAddingTracks && selectedPlaylist != null) {
                            val existingKeys = remember(playlistDetailState) {
                                (playlistDetailState as? PlaylistDetailUiState.Success)
                                    ?.tracks
                                    ?.map { addTrackCandidateKey(it) }
                                    ?.toSet()
                                    ?: emptySet()
                            }
                            AddTracksScreen(
                                playlistName = selectedPlaylist.name,
                                onBack = onAddTracksBack,
                                existingTrackKeys = existingKeys,
                                likedTracks = likedTracksState.likedTracks,
                                likedLoadState = likedTracksState.loadState,
                                onRetryLikes = onRefreshLikes,
                                onConfirmAddTracks = onConfirmAddTracks,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (selectedPlaylist != null) {
                            val isOwnPlaylist = playlists.any { it.id == selectedPlaylist.id } ||
                                selectedPublicUsername == null ||
                                isSameUser(selectedPublicUsername, authUser?.username)
                            val playlistOwnerName = if (isOwnPlaylist) {
                                authUser?.displayName?.trim()?.takeIf { it.isNotEmpty() }
                                    ?: authUser?.username?.trim()?.takeIf { it.isNotEmpty() }
                            } else {
                                selectedPublicUsername
                            }
                            var pendingPlaylistShuffle by remember(selectedPlaylist.id) { mutableStateOf(false) }
                            val isActivePlaylistQueue = activeQueueContext.type == PlaybackQueueContextType.PLAYLIST &&
                                activeQueueContext.id == selectedPlaylist.id
                            val effectivePlaylistShuffle = if (isActivePlaylistQueue) {
                                activeQueueContext.effectiveShuffleEnabled
                            } else {
                                pendingPlaylistShuffle
                            }
                            PlaylistScreen(
                                playlist = selectedPlaylist,
                                onBack = onPlaylistBack,
                                onRename = onPlaylistRename,
                                onCoverChange = onPlaylistCoverChange,
                                onPickCoverClick = { onPlaylistPickCover(selectedPlaylist) },
                                onShare = onPlaylistShare,
                                onAddTracks = onPlaylistAddTracks,
                                onDelete = onPlaylistDelete,
                                detailState = playlistDetailState,
                                onDetailRetry = onRetryPlaylistDetail,
                                onTrackClick = { track ->
                                    val detailTracks = (playlistDetailState as? PlaylistDetailUiState.Success)?.tracks
                                    if (!detailTracks.isNullOrEmpty()) {
                                        val idx = detailTracks.indexOfFirst {
                                            it.provider == track.provider && it.externalId == track.externalId
                                        }.coerceAtLeast(0)
                                        onPlayContext(
                                            detailTracks,
                                            idx,
                                            PlaybackQueueContext(
                                                type = PlaybackQueueContextType.PLAYLIST,
                                                id = selectedPlaylist.id,
                                                shuffleEnabled = effectivePlaylistShuffle
                                            ),
                                            selectedPlaylist.id
                                        )
                                    } else {
                                        onCatalogTrackClickFromPlaylist(track, selectedPlaylist.id)
                                    }
                                },
                                likedTracksState = likedTracksState,
                                onToggleLike = onToggleLikeTrack,
                                isReadOnly = !isOwnPlaylist,
                                ownerName = playlistOwnerName,
                                isShuffleEnabled = effectivePlaylistShuffle,
                                onToggleShuffle = {
                                    if (isActivePlaylistQueue) {
                                        onTogglePlaylistShuffle(selectedPlaylist.id)
                                    } else {
                                        pendingPlaylistShuffle = !pendingPlaylistShuffle
                                    }
                                },
                                onPlaySequential = {
                                    val detailTracks = (playlistDetailState as? PlaylistDetailUiState.Success)?.tracks
                                    if (!detailTracks.isNullOrEmpty()) {
                                        pendingPlaylistShuffle = false
                                        onPlayContext(
                                            detailTracks,
                                            0,
                                            PlaybackQueueContext(
                                                type = PlaybackQueueContextType.PLAYLIST,
                                                id = selectedPlaylist.id,
                                                shuffleEnabled = false
                                            ),
                                            selectedPlaylist.id
                                        )
                                    }
                                },
                                onPlayShuffle = {
                                    val detailTracks = (playlistDetailState as? PlaylistDetailUiState.Success)?.tracks
                                    if (!detailTracks.isNullOrEmpty()) {
                                        pendingPlaylistShuffle = true
                                        val randomStart = kotlin.random.Random.nextInt(detailTracks.size)
                                        onPlayContext(
                                            detailTracks,
                                            randomStart,
                                            PlaybackQueueContext(
                                                type = PlaybackQueueContextType.PLAYLIST,
                                                id = selectedPlaylist.id,
                                                shuffleEnabled = true
                                            ),
                                            selectedPlaylist.id
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        } else if (selectedPublicUsername != null) {
                            PublicUserProfileScreen(
                                username = selectedPublicUsername,
                                currentUsername = authUser?.username,
                                isAuthenticated = authUser != null,
                                likedTracksState = likedTracksState,
                                onToggleLike = onToggleLikeTrack,
                                onTrackClick = onCatalogTrackClick,
                                onPlaylistClick = onPlaylistClick,
                                onUserClick = onPublicUserClick,
                                onFeedback = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
                                onBack = onPublicUserBack,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (isSettingsOpen) {
                            SettingsScreen(
                                defaultVolume = defaultVolume,
                                reduceMotion = reduceMotion,
                                onDefaultVolumeChange = onDefaultVolumeChange,
                                onReduceMotionChange = onReduceMotionChange,
                                onBack = onSettingsClose,
                                onSignOut = { showLogoutConfirm = true },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            when (selectedNavigationItem) {
                                "search" -> {
                                    SearchScreen(
                                        recentItems = recentSearchEntries,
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
                                        onPerformSearchProgressively = { q, emitState ->
                                            var accumulated = CatalogSearchOverviewResponse(query = q)
                                            var hasAnyResult = false
                                            var receivedDone = false
                                            try {
                                                catalogSearchRepository.searchStream(q).collect { event ->
                                                    when (event) {
                                                        is CatalogSearchStreamEvent.Done -> {
                                                            receivedDone = true
                                                            emitState(
                                                                if (hasAnyResult) CatalogSearchUiState.Success(accumulated)
                                                                else CatalogSearchUiState.Empty
                                                            )
                                                        }
                                                        is CatalogSearchStreamEvent.Tracks,
                                                        is CatalogSearchStreamEvent.Albums,
                                                        is CatalogSearchStreamEvent.Artists -> {
                                                            accumulated = reduceCatalogSearchStreamEvent(accumulated, event)
                                                            hasAnyResult = accumulated.tracks.isNotEmpty() ||
                                                                accumulated.albums.isNotEmpty() ||
                                                                accumulated.artists.isNotEmpty()
                                                            if (hasAnyResult) {
                                                                emitState(CatalogSearchUiState.Success(accumulated))
                                                            }
                                                        }
                                                    }
                                                }
                                                if (!receivedDone && !hasAnyResult) {
                                                    emitState(CatalogSearchUiState.Error("Não foi possível carregar os resultados."))
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: java.net.SocketTimeoutException) {
                                                if (!hasAnyResult) emitState(CatalogSearchUiState.Error("A busca demorou demais. Tente novamente."))
                                            } catch (_: CatalogSearchStreamHttpException) {
                                                if (!hasAnyResult) emitState(CatalogSearchUiState.Error("Não foi possível carregar os resultados."))
                                            } catch (_: java.io.IOException) {
                                                if (!hasAnyResult) emitState(CatalogSearchUiState.Error("Sem conexão com a internet."))
                                            }
                                        },
                                        onSearchStateChange = { searchState = it },
                                        onBack = { onNavigationItemSelected("home") },
                                        onRemoveRecentItem = { entry ->
                                            val ownerSnapshot = recentSearchOwnerKey
                                            homeCoroutineScope.launch {
                                                val updated = withContext(Dispatchers.IO) {
                                                    recentSearchTracksStore.removeItem(ownerSnapshot, entry)
                                                }
                                                if (latestRecentSearchOwnerKey.value == ownerSnapshot) {
                                                    recentSearchEntries = updated
                                                }
                                            }
                                        },
                                        onClearRecentTracks = {
                                            val ownerSnapshot = recentSearchOwnerKey
                                            homeCoroutineScope.launch {
                                                withContext(Dispatchers.IO) {
                                                    recentSearchTracksStore.clear(ownerSnapshot)
                                                }
                                                if (latestRecentSearchOwnerKey.value == ownerSnapshot) {
                                                    recentSearchEntries = emptyList()
                                                }
                                            }
                                        },
                                        onArtistClick = { artist ->
                                            val ownerSnapshot = recentSearchOwnerKey
                                            homeCoroutineScope.launch {
                                                val updated = withContext(Dispatchers.IO) {
                                                    recentSearchTracksStore.addArtist(ownerSnapshot, artist)
                                                }
                                                if (latestRecentSearchOwnerKey.value == ownerSnapshot) {
                                                    recentSearchEntries = updated
                                                }
                                            }
                                            onArtistClick(artist)
                                        },
                                        onCatalogAlbumClick = { album ->
                                            val ownerSnapshot = recentSearchOwnerKey
                                            homeCoroutineScope.launch {
                                                val updated = withContext(Dispatchers.IO) {
                                                    recentSearchTracksStore.addAlbum(ownerSnapshot, album)
                                                }
                                                if (latestRecentSearchOwnerKey.value == ownerSnapshot) {
                                                    recentSearchEntries = updated
                                                }
                                            }
                                            onCatalogAlbumClick(album)
                                        },
                                        onTrackClick = { track ->
                                            val ownerSnapshot = recentSearchOwnerKey
                                            homeCoroutineScope.launch {
                                                val updated = withContext(Dispatchers.IO) {
                                                    recentSearchTracksStore.addTrack(ownerSnapshot, track)
                                                }
                                                if (latestRecentSearchOwnerKey.value == ownerSnapshot) {
                                                    recentSearchEntries = updated
                                                }
                                            }
                                            onSearchTrackClick(track)
                                        },
                                        query = searchQuery,
                                        onQueryChange = { searchQuery = it },
                                        lastSearchedQuery = lastSearchedQuery,
                                        onLastSearchedQueryChange = { lastSearchedQuery = it },
                                        likedTracksState = likedTracksState,
                                        onToggleLike = onToggleLikeTrack,
                                        onAddToQueue = onAddToQueue,
                                        currentUsername = authUser?.username,
                                        onUserClick = onPublicUserClick,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                "library" -> {
                                    LibraryScreen(
                                        playlistListState = playlistListState,
                                        onRetryPlaylists = onRetryPlaylists,
                                        onPlaylistClick = onPlaylistClick,
                                        onPlaylistCoverClick = onPlaylistPickCover,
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
                                    val likedRecommendedTracks = remember(likedTracksState.likedTracks) {
                                        likedTracksState.likedTracks.toRecommendedTracksUi()
                                    }
                                    HomeFeedContent(
                                        selectedCategory = selectedCategory,
                                        userAvatarUrl = authUser?.avatarUrl,
                                        onCategorySelected = { category ->
                                            selectedCategory = category
                                            homeFeedController.selectFilter(
                                                HomeFeedFilter.entries.firstOrNull { it.label == category }
                                                    ?: HomeFeedFilter.ALL
                                            )
                                        },
                                        onOpenDrawer = { isProfileDrawerOpen = true },
                                        selectedFilter = homeFeedState.selectedFilter,
                                        recommendationsState = homeFeedState.recommendationsState,
                                        trendingState = homeFeedState.trendingState,
                                        likedState = likedTracksState.loadState,
                                        likedAlbums = likedAlbumsState.likedAlbums,
                                        likedAlbumsState = likedAlbumsState,
                                        onToggleLikeAlbum = onToggleLikeAlbum,
                                        historyState = homeFeedState.historyState,
                                        recommendations = homeFeedState.recommendations,
                                        trendingTracks = homeFeedState.trending,
                                        likedTracks = likedRecommendedTracks,
                                        historyTracks = homeFeedState.history,
                                        likedIds = likedTracksState.likedKeys,
                                        fallbackTracks = tracks,
                                        fallbackAlbums = albums,
                                        onRetry = { retryHomeFeed() },
                                        onTrackClick = onTrackClick,
                                        onToggleLike = { track -> onToggleLikeTrack(track.toCatalogTrack()) },
                                        onPlayTrackList = { list -> list.firstOrNull()?.let(onTrackClick) },
                                        onPlayRecommendations = onPlayRecommendations,
                                        onQueueClick = onQueueClick,
                                        onAddToQueue = onAddToQueue,
                                        onPlayContext = onPlayContext,
                                        onAlbumClick = onAlbumClick,
                                        onArtistClick = onArtistClick,
                                        publicPlaylistsState = publicPlaylistsState,
                                        onPublicPlaylistClick = onPlaylistClick,
                                        onRetryPublicPlaylists = { publicPlaylistsRetryNonce += 1 },
                                        onRecommendationShown = homeFeedContentOnShown,
                                        onRecommendationClicked = homeFeedContentOnClicked,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        }

                        CreatePanelScrim(
                            visible = isCreateExpanded,
                            reduceMotion = reduceMotion,
                            onDismiss = { isCreateExpanded = false }
                        )
                    }

                    // Conjunto inferior: MiniPlayer / painel Criar + Tabbar.
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AnimatedContent(
                            targetState = isCreateExpanded,
                            transitionSpec = {
                                if (reduceMotion) {
                                    fadeIn(snap()) togetherWith fadeOut(snap())
                                } else if (targetState) {
                                    (
                                            slideInVertically(
                                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 350f),
                                                initialOffsetY = { height -> height }
                                            ) + fadeIn(spring(dampingRatio = 0.9f, stiffness = 350f))
                                            ) togetherWith (
                                            slideOutVertically(
                                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 350f),
                                                targetOffsetY = { height -> -height / 4 }
                                            ) + fadeOut(spring(dampingRatio = 0.9f, stiffness = 350f))
                                            )
                                } else {
                                    (
                                            slideInVertically(
                                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 350f),
                                                initialOffsetY = { height -> height }
                                            ) + fadeIn(spring(dampingRatio = 0.9f, stiffness = 350f))
                                            ) togetherWith (
                                            slideOutVertically(
                                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 350f),
                                                targetOffsetY = { height -> height }
                                            ) + fadeOut(spring(dampingRatio = 0.9f, stiffness = 350f))
                                            )
                                }
                            },
                            label = "createPanelTransition"
                        ) { expanded ->
                            if (expanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                                        .background(Color(0xFF1C1C20))
                                        .border(
                                            width = 1.dp,
                                            color = Color.White.copy(alpha = 0.08f),
                                            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                                        )
                                        .padding(horizontal = 24.dp, vertical = 20.dp),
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
                                            fontSize = 38.sp
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                            onSkipNext = onSkipNext,
                                            isLiked = likedTracksState.isLiked(
                                                activeQueueItem.track.provider,
                                                activeQueueItem.track.externalId
                                            ),
                                            onToggleLike = {
                                                onToggleLikeTrack(activeQueueItem.track.toCatalogTrack())
                                            },
                                            positionMsProvider = queuePositionMsProvider,
                                            durationMsProvider = remember(queueDurationMsProvider, activeQueueItem.durationMs) {
                                                { queueDurationMsProvider() ?: activeQueueItem.durationMs }
                                            },
                                            artworkTheme = artworkTheme
                                        )
                                    }
                                    activeQueueItem != null -> {
                                        QueueMiniPlayer(
                                            title = activeQueueItem.title,
                                            artist = activeQueueItem.artist,
                                            artworkUri = activeQueueItem.artworkUri,
                                            isPlaying = isQueuePlaying,
                                            positionMsProvider = queuePositionMsProvider,
                                            durationMsProvider = remember(queueDurationMsProvider, activeQueueItem.durationMs) {
                                                { queueDurationMsProvider() ?: activeQueueItem.durationMs }
                                            },
                                            onPlayPause = onPlayPause,
                                            onClick = onMiniPlayerClick,
                                            onSkipPrevious = onSkipPrevious,
                                            onSkipNext = onSkipNext,
                                            artworkTheme = artworkTheme
                                        )
                                    }
                                    activeYouTubeTrack != null -> {
                                        YouTubeMiniPlayer(
                                            track = activeYouTubeTrack,
                                            onClick = onMiniPlayerClick,
                                            isPlaying = isQueuePlaying,
                                            onPlayPause = onPlayPause,
                                            onSkipPrevious = onSkipPrevious,
                                            onSkipNext = onSkipNext,
                                            isLiked = likedTracksState.isLiked(
                                                activeYouTubeTrack.provider,
                                                activeYouTubeTrack.externalId
                                            ),
                                            onToggleLike = {
                                                onToggleLikeTrack(activeYouTubeTrack.toCatalogTrack())
                                            },
                                            positionMsProvider = queuePositionMsProvider,
                                            durationMsProvider = remember(queueDurationMsProvider, activeYouTubeTrack.durationMs) {
                                                { queueDurationMsProvider() ?: activeYouTubeTrack.durationMs }
                                            },
                                            artworkTheme = artworkTheme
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
                                            onSkipNext = onSkipNext,
                                            artworkTheme = artworkTheme
                                        )
                                    }
                                }
                            }
                        }

                        BottomNavigationBar(
                            items = navigationItems,
                            selectedItemId = selectedNavigationItem,
                            onItemSelected = { item ->
                                onSettingsClose()
                                onNavigationItemSelected(item)
                            },
                            isCreateExpanded = isCreateExpanded,
                            onCreateExpandedChange = { expanded -> isCreateExpanded = expanded }
                        )
                    }
                }
            ) { measurables, constraints ->
                val contentMeasurable = measurables[0]
                val bottomBarMeasurable = measurables[1]

                val bottomBarPlaceable = bottomBarMeasurable.measure(constraints.copy(minHeight = 0))
                val imeBottom = if (isAddTracksActive) imeInsets.getBottom(this) else 0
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
                    bottomBarPlaceable.placeRelative(x = 0, y = layoutHeight - bottomBarPlaceable.height)
                    contentPlaceable.placeRelative(x = 0, y = 0)
                }
            }
        }

        ProfileDrawer(
            visible = isProfileDrawerOpen,
            onDismiss = { isProfileDrawerOpen = false },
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
            onLogoutClick = { showLogoutConfirm = true },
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
                    Text("Sair da conta", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                },
                text = {
                    Text(
                        "Suas playlists continuam salvas neste dispositivo. Você poderá entrar novamente quando quiser.",
                        color = Color(0xFFA1A1AA),
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLogoutConfirm = false
                            homeCoroutineScope.launch { AuthSession.logoutAwaiting() }
                        }
                    ) {
                        Text("Sair", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutConfirm = false }) {
                        Text("Cancelar", color = Color(0xFFA1A1AA))
                    }
                }
            )
        }
    }
}

@Composable
private fun HomeFeedContent(
    selectedCategory: String,
    userAvatarUrl: String?,
    onCategorySelected: (String) -> Unit,
    onOpenDrawer: () -> Unit,
    selectedFilter: HomeFeedFilter,
    recommendationsState: HomeFeedLoadState,
    trendingState: HomeFeedLoadState,
    likedState: HomeFeedLoadState,
    likedAlbums: List<RecommendedAlbumResponse> = emptyList(),
    likedAlbumsState: LikedAlbumsState = LikedAlbumsState(),
    onToggleLikeAlbum: (RecommendedAlbumResponse) -> Unit = {},
    historyState: HomeFeedLoadState,
    recommendations: com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse?,
    trendingTracks: List<RecommendedTrackUi>,
    likedTracks: List<RecommendedTrackUi>,
    historyTracks: List<RecommendedTrackUi>,
    likedIds: Set<String>,
    fallbackTracks: List<RecommendedTrackUi>,
    fallbackAlbums: List<RecommendedAlbumUi>,
    onRetry: () -> Unit,
    onTrackClick: (RecommendedTrackUi) -> Unit,
    onToggleLike: (RecommendedTrackUi) -> Unit,
    onPlayTrackList: (List<RecommendedTrackUi>) -> Unit,
    onPlayRecommendations: () -> Unit,
    onQueueClick: () -> Unit,
    onAddToQueue: (YouTubeCatalogTrack) -> Unit = {},
    onPlayContext: (List<YouTubeCatalogTrack>, Int, PlaybackQueueContext, String?) -> Unit = { _, _, _, _ -> },
    onAlbumClick: (RecommendedAlbumUi) -> Unit,
    onArtistClick: (ArtistCardDto) -> Unit,
    publicPlaylistsState: PublicPlaylistsUiState = PublicPlaylistsUiState.Empty,
    onPublicPlaylistClick: (Playlist) -> Unit = {},
    onRetryPublicPlaylists: () -> Unit = {},
    onRecommendationShown: (String, RecommendedTrackUi) -> Unit = { _, _ -> },
    onRecommendationClicked: (String, RecommendedTrackUi) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    var likedSearchQuery by remember { mutableStateOf("") }
    var historySearchQuery by remember { mutableStateOf("") }
    var feedViewportBounds by remember { mutableStateOf<Rect?>(null) }

    val filteredLikedTracks by remember(likedTracks) {
        derivedStateOf { filterHomeTracks(likedTracks, likedSearchQuery) }
    }
    val filteredHistoryTracks by remember(historyTracks) {
        derivedStateOf { filterHomeTracks(historyTracks, historySearchQuery) }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(HomeCanvasBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = 0.dp)
                .background(HomeTopBarBackground)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 10.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HomeHeader(
                    avatarUrl = userAvatarUrl,
                    onClick = onOpenDrawer
                )
                CategoryFilters(
                    categories = HomeCategories,
                    selectedCategory = selectedCategory,
                    onCategorySelected = onCategorySelected,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    feedViewportBounds = coords.boundsInWindow()
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(HomeAmbientGlow)
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp)
            ) {
                Spacer(modifier = Modifier.height(14.dp))

                val recommendationShelvesTracks = remember(recommendations) {
                    recommendations?.shelves?.map { it.tracks.toRecommendedTracksUi() }.orEmpty()
                }

                when (selectedFilter) {
                    HomeFeedFilter.RECOMMENDED -> {
                        when (recommendationsState) {
                            HomeFeedLoadState.Loading -> HomeTrendingLoading()
                            is HomeFeedLoadState.Error -> HomeTrendingError(recommendationsState.message, onRetry)
                            HomeFeedLoadState.Empty -> HomeTrendingEmpty()
                            else -> {
                                if (recommendations == null) {
                                    HomeTrendingEmpty()
                                } else {
                                    recommendations.shelves.forEachIndexed { index, shelf ->
                                        val shelfTracks = recommendationShelvesTracks.getOrNull(index).orEmpty()
                                        if (shelfTracks.isNotEmpty()) {
                                            val shelfContext = buildShelfPlaybackContext(shelf.id)
                                            val shelfCatalogTracks = shelfTracks.map { it.toCatalogTrack() }
                                            HomeTrackColumnsSection(
                                                title = shelf.title,
                                                tracks = shelfTracks,
                                                likedIds = likedIds,
                                                onTrackClick = { clicked ->
                                                    if (shelfContext != null) {
                                                        shelfContext.id?.let { sid -> onRecommendationClicked(sid, clicked) }
                                                        val startIdx = shelfTracks.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                                                        onPlayContext(
                                                            shelfCatalogTracks,
                                                            startIdx,
                                                            shelfContext,
                                                            null
                                                        )
                                                    } else {
                                                        onTrackClick(clicked)
                                                    }
                                                },
                                                onToggleLike = onToggleLike,
                                                onPlayAll = {
                                                    if (shelfContext != null) {
                                                        onPlayContext(
                                                            shelfCatalogTracks,
                                                            0,
                                                            shelfContext,
                                                            null
                                                        )
                                                    } else {
                                                        onPlayTrackList(shelfTracks)
                                                    }
                                                },
                                                onQueueClick = onQueueClick,
                                                onAddToQueue = onAddToQueue,
                                                exposureShelfId = shelfContext?.id,
                                                viewportBounds = feedViewportBounds,
                                                onTrackShown = onRecommendationShown
                                            )
                                            Spacer(modifier = Modifier.height(24.dp))
                                        }
                                    }
                                    if (recommendations.albums.isNotEmpty()) {
                                        RecommendedAlbumsSection(
                                            title = "Favoritos antigos",
                                            albums = recommendations.toRecommendedAlbumsUi(),
                                            onAlbumClick = onAlbumClick
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                    if (recommendations.artists.isNotEmpty()) {
                                        RecommendedArtistsSection(
                                            title = "Artistas para você",
                                            artists = recommendations.artists,
                                            onArtistClick = onArtistClick
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HomeFeedFilter.TRENDING -> {
                        when (trendingState) {
                            HomeFeedLoadState.Loading -> HomeTrendingLoading()
                            is HomeFeedLoadState.Error -> HomeTrendingError(trendingState.message, onRetry)
                            HomeFeedLoadState.Empty -> HomeTrendingEmpty()
                            else -> HomeTrackColumnsSection(
                                title = "Em alta",
                                tracks = trendingTracks,
                                likedIds = likedIds,
                                onTrackClick = onTrackClick,
                                onToggleLike = onToggleLike,
                                onPlayAll = { onPlayTrackList(trendingTracks) },
                                onQueueClick = onQueueClick
                            )
                        }
                    }

                    HomeFeedFilter.LIKED -> {
                        val trimmedLikedQuery = likedSearchQuery.trim()
                        val filteredLikedAlbums = if (trimmedLikedQuery.isEmpty()) {
                            likedAlbums
                        } else {
                            likedAlbums.filter {
                                it.title.contains(trimmedLikedQuery, ignoreCase = true) ||
                                    it.artist.contains(trimmedLikedQuery, ignoreCase = true)
                            }
                        }
                        val hasAnyLiked = likedTracks.isNotEmpty() || likedAlbums.isNotEmpty()
                        val isLikedLoading = likedState == HomeFeedLoadState.Loading &&
                            likedAlbumsState.loadState == HomeFeedLoadState.Loading
                        val likedError = (likedState as? HomeFeedLoadState.Error)?.message
                            ?: (likedAlbumsState.loadState as? HomeFeedLoadState.Error)?.message

                        when {
                            isLikedLoading && !hasAnyLiked -> HomeTrendingLoading()
                            likedError != null && !hasAnyLiked -> HomeTrendingError(likedError, onRetry)
                            !hasAnyLiked -> HomeTrendingEmpty()
                            else -> {
                                HomeListSearchBar(
                                    query = likedSearchQuery,
                                    onQueryChange = { likedSearchQuery = it },
                                    placeholder = "Buscar em Curtidas"
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                if (filteredLikedTracks.isEmpty() && filteredLikedAlbums.isEmpty() && trimmedLikedQuery.isNotEmpty()) {
                                    HomeSearchEmpty(trimmedLikedQuery)
                                } else {
                                    if (filteredLikedTracks.isNotEmpty()) {
                                        HomeTrackColumnsSection(
                                            title = "Músicas curtidas",
                                            tracks = filteredLikedTracks,
                                            likedIds = likedIds,
                                            onTrackClick = onTrackClick,
                                            onToggleLike = onToggleLike,
                                            onPlayAll = { onPlayTrackList(filteredLikedTracks) },
                                            onQueueClick = onQueueClick
                                        )
                                        if (filteredLikedAlbums.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(24.dp))
                                        }
                                    }
                                    if (filteredLikedAlbums.isNotEmpty()) {
                                        HomeLikedAlbumsSection(
                                            albums = filteredLikedAlbums,
                                            likedAlbumsState = likedAlbumsState,
                                            onAlbumClick = { album -> onAlbumClick(album.toRecommendedAlbumUi()) },
                                            onToggleLike = onToggleLikeAlbum
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HomeFeedFilter.HISTORY -> {
                        when (historyState) {
                            HomeFeedLoadState.Loading -> HomeTrendingLoading()
                            is HomeFeedLoadState.Error -> HomeTrendingError(historyState.message, onRetry)
                            HomeFeedLoadState.Empty -> HomeTrendingEmpty()
                            else -> {
                                HomeListSearchBar(
                                    query = historySearchQuery,
                                    onQueryChange = { historySearchQuery = it },
                                    placeholder = "Buscar no Histórico"
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                if (filteredHistoryTracks.isEmpty() && historySearchQuery.isNotBlank()) {
                                    HomeSearchEmpty(historySearchQuery.trim())
                                } else {
                                    HomeTrackColumnsSection(
                                        title = "Histórico",
                                        tracks = filteredHistoryTracks,
                                        likedIds = likedIds,
                                        onTrackClick = onTrackClick,
                                        onToggleLike = onToggleLike,
                                        onPlayAll = { onPlayTrackList(filteredHistoryTracks) },
                                        onQueueClick = onQueueClick
                                    )
                                }
                            }
                        }
                    }

                    HomeFeedFilter.ALL -> {
                        if (recommendations != null) {
                            var renderedShelf = false
                            recommendations.shelves.forEachIndexed { index, shelf ->
                                val shelfTracks = recommendationShelvesTracks.getOrNull(index).orEmpty()
                                if (shelfTracks.isNotEmpty()) {
                                    val shelfTitle = if (!renderedShelf) "Mixes de músicas" else shelf.title
                                    val shelfContext = buildShelfPlaybackContext(shelf.id)
                                    val shelfCatalogTracks = shelfTracks.map { it.toCatalogTrack() }
                                    HomeTrackColumnsSection(
                                        title = shelfTitle,
                                        tracks = shelfTracks,
                                        likedIds = likedIds,
                                        onTrackClick = { clicked ->
                                            if (shelfContext != null) {
                                                shelfContext.id?.let { sid -> onRecommendationClicked(sid, clicked) }
                                                val startIdx = shelfTracks.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                                                onPlayContext(
                                                    shelfCatalogTracks,
                                                    startIdx,
                                                    shelfContext,
                                                    null
                                                )
                                            } else {
                                                onTrackClick(clicked)
                                            }
                                        },
                                        onToggleLike = onToggleLike,
                                        onPlayAll = {
                                            if (shelfContext != null) {
                                                onPlayContext(
                                                    shelfCatalogTracks,
                                                    0,
                                                    shelfContext,
                                                    null
                                                )
                                            } else {
                                                onPlayTrackList(shelfTracks)
                                            }
                                        },
                                        onQueueClick = onQueueClick,
                                        onAddToQueue = onAddToQueue,
                                        exposureShelfId = shelfContext?.id,
                                        viewportBounds = feedViewportBounds,
                                        onTrackShown = onRecommendationShown
                                    )
                                    renderedShelf = true
                                    Spacer(modifier = Modifier.height(24.dp))
                                }
                            }
                            if (!renderedShelf && fallbackTracks.isNotEmpty()) {
                                HomeTrackColumnsSection(
                                    title = "Mixes de músicas",
                                    tracks = fallbackTracks,
                                    likedIds = likedIds,
                                    onTrackClick = onTrackClick,
                                    onToggleLike = onToggleLike,
                                    onPlayAll = onPlayRecommendations,
                                    onQueueClick = onQueueClick
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                            }

                            val albumsToShow = recommendations.toRecommendedAlbumsUi().ifEmpty { fallbackAlbums }
                            if (albumsToShow.isNotEmpty()) {
                                RecommendedAlbumsSection(
                                    title = "Favoritos antigos",
                                    albums = albumsToShow,
                                    onAlbumClick = onAlbumClick
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                            }

                            if (recommendations.artists.isNotEmpty()) {
                                RecommendedArtistsSection(
                                    title = "Artistas para você",
                                    artists = recommendations.artists,
                                    onArtistClick = onArtistClick
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                            }
                        } else if (recommendationsState is HomeFeedLoadState.Loading) {
                            HomeTrendingLoading()
                        } else if (recommendationsState is HomeFeedLoadState.Error) {
                            HomeTrendingError(recommendationsState.message, onRetry)
                        }

                        if (trendingState !is HomeFeedLoadState.Loading &&
                            trendingState !is HomeFeedLoadState.Error &&
                            trendingState !is HomeFeedLoadState.Empty &&
                            trendingTracks.isNotEmpty()
                        ) {
                            HomeTrackColumnsSection(
                                title = "Em alta",
                                tracks = trendingTracks,
                                likedIds = likedIds,
                                onTrackClick = onTrackClick,
                                onToggleLike = onToggleLike,
                                onPlayAll = { onPlayTrackList(trendingTracks) },
                                onQueueClick = onQueueClick
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                        }

                        PublicPlaylistsSection(
                            title = "Playlists favoritas",
                            state = publicPlaylistsState,
                            onPlaylistClick = onPublicPlaylistClick,
                            onRetry = onRetryPublicPlaylists
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTrackColumnsSection(
    title: String,
    tracks: List<RecommendedTrackUi>,
    likedIds: Set<String>,
    onTrackClick: (RecommendedTrackUi) -> Unit,
    onToggleLike: (RecommendedTrackUi) -> Unit,
    onPlayAll: () -> Unit,
    onQueueClick: () -> Unit,
    onAddToQueue: (YouTubeCatalogTrack) -> Unit = {},
    exposureShelfId: String? = null,
    viewportBounds: Rect? = null,
    onTrackShown: (String, RecommendedTrackUi) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val columns = remember(tracks) { tracks.chunked(4) }
    val rowListState = rememberLazyListState()

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                    .clickable(onClick = onPlayAll)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Tocar tudo",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columnWidth = (maxWidth - 44.dp).coerceAtLeast(260.dp)

            LazyRow(
                state = rowListState,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(
                    items = columns,
                    key = { col -> col.firstOrNull()?.id ?: col.hashCode() }
                ) { columnTracks ->
                    Column(
                        modifier = Modifier.width(columnWidth),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        columnTracks.forEach { track ->
                            HomeCompactTrackRow(
                                track = track,
                                isLiked = track.likeKey()?.let { it in likedIds } ?: false,
                                onClick = { onTrackClick(track) },
                                onToggleLike = { onToggleLike(track) },
                                onQueueClick = { onAddToQueue(track.toCatalogTrack()) },
                                exposureShelfId = exposureShelfId,
                                viewportBounds = viewportBounds,
                                onTrackShown = onTrackShown
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeCompactTrackRow(
    track: RecommendedTrackUi,
    isLiked: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onQueueClick: () -> Unit,
    exposureShelfId: String? = null,
    viewportBounds: Rect? = null,
    onTrackShown: (String, RecommendedTrackUi) -> Unit = { _, _ -> }
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val artworkUrl = track.artworkUrl
        .trim()
        .takeIf { it.isNotEmpty() }

    val visibilityModifier = if (exposureShelfId != null && viewportBounds != null) {
        Modifier.onGloballyPositioned { coords ->
            if (!coords.isAttached) return@onGloballyPositioned
            val itemBounds = coords.boundsInWindow()
            if (hasMeaningfulViewportIntersection(
                    itemLeft = itemBounds.left,
                    itemTop = itemBounds.top,
                    itemRight = itemBounds.right,
                    itemBottom = itemBounds.bottom,
                    viewportLeft = viewportBounds.left,
                    viewportTop = viewportBounds.top,
                    viewportRight = viewportBounds.right,
                    viewportBottom = viewportBounds.bottom
                )
            ) {
                onTrackShown(exposureShelfId, track)
            }
        }
    } else {
        Modifier
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(visibilityModifier)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(ListenSurfaceLow),
            contentAlignment = Alignment.Center
        ) {
            TrackArtworkFallback(track.title)
            if (artworkUrl != null) {
                AsyncImage(
                    model = rememberSizedImageRequest(artworkUrl, 52.dp),
                    contentDescription = "Capa de ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = track.artist,
                color = Color(0xFFA1A1AA),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        LikeHeartButton(
            isLiked = isLiked,
            onClick = onToggleLike,
            iconSize = 18.dp,
            touchSize = 34.dp,
            inactiveTint = Color(0xFFA1A1AA),
            activeTint = Color.White
        )

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Mais opções",
                    tint = Color(0xFFD4D4D8),
                    modifier = Modifier.size(20.dp)
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = Color(0xFF1C1C20)
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            if (isLiked) "Remover curtida" else "Curtir",
                            color = Color.White
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isLiked) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Outlined.FavoriteBorder
                            },
                            contentDescription = null,
                            tint = Color.White
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleLike()
                    }
                )

                DropdownMenuItem(
                    text = {
                        Text("Adicionar à fila", color = Color.White)
                    },
                    onClick = {
                        menuExpanded = false
                        onQueueClick()
                    }
                )
            }
        }
    }
}

@Composable
private fun TrackArtworkFallback(title: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title.firstOrNull()?.uppercaseChar()?.toString() ?: "♪",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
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
            CircularProgressIndicator(modifier = Modifier.size(28.dp), color = ListenOnSurface, strokeWidth = 2.dp)
            Spacer(modifier = Modifier.height(14.dp))
            Text("Carregando tendências...", color = ListenOnSurfaceVariant, fontSize = 12.sp)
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
        Text("Nenhuma tendência disponível no momento.", color = ListenOnSurfaceVariant, fontSize = 12.sp)
    }
}

internal fun buildRecommendationsPresentationId(
    recommendations: com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
): String {
    val sb = StringBuilder()
    for (shelf in recommendations.shelves) {
        sb.append(shelf.id.trim().lowercase()).append(':')
        for (track in shelf.tracks) {
            sb.append(track.provider.trim().lowercase())
                .append('/')
                .append(track.externalId.trim())
                .append(',')
        }
        sb.append(';')
    }
    return sb.toString()
}

internal fun buildShelfPlaybackContext(shelfId: String): PlaybackQueueContext? {
    val contextType = resolveShelfContextType(shelfId) ?: return null
    return PlaybackQueueContext(type = contextType, id = shelfId)
}

internal fun filterHomeTracks(
    tracks: List<RecommendedTrackUi>,
    query: String
): List<RecommendedTrackUi> {
    val normalizedQuery = query.trim()
    if (normalizedQuery.isEmpty()) return tracks
    return tracks.filter { track ->
        track.title.contains(normalizedQuery, ignoreCase = true) ||
            track.artist.contains(normalizedQuery, ignoreCase = true)
    }
}

@Composable
private fun HomeListSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(50)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(44.dp)
            .clip(shape)
            .background(HomeTopBarBackground)
            .border(1.dp, Color(0xFF2E2E33), shape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = ListenOnSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )

        Spacer(modifier = Modifier.width(10.dp))

        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            cursorBrush = SolidColor(Color.White),
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { focusManager.clearFocus() }
            ),
            decorationBox = { innerTextField ->
                Box {
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = ListenOnSurfaceVariant,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        )

        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable {
                        onQueryChange("")
                        focusManager.clearFocus()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Limpar pesquisa",
                    tint = ListenOnSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun HomeSearchEmpty(query: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Nenhuma música encontrada para \"$query\".",
            color = ListenOnSurfaceVariant,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun HomeTrendingError(message: String, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ListenSurfaceLow)
            .padding(horizontal = 20.dp, vertical = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Não foi possível carregar as tendências", color = ListenOnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(7.dp))
            Text(message, color = ListenOnSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(ListenSurfaceHigh)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text("Tentar novamente", color = ListenOnSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun HomeLikedAlbumsSection(
    albums: List<RecommendedAlbumResponse>,
    likedAlbumsState: LikedAlbumsState,
    onAlbumClick: (RecommendedAlbumResponse) -> Unit,
    onToggleLike: (RecommendedAlbumResponse) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Álbuns curtidos",
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp
        )

        Spacer(modifier = Modifier.height(12.dp))

        val albumKeys = remember(albums) { albums.stableUniqueKeys(::stableAlbumKey) }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(end = 4.dp)
        ) {
            itemsIndexed(
                items = albums,
                key = { index, _ -> albumKeys[index] }
            ) { _, album ->
                Box(modifier = Modifier.width(148.dp)) {
                    com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumCard(
                        album = album.toRecommendedAlbumUi(),
                        onClick = { onAlbumClick(album) }
                    )
                    com.paulolevill.listen.mobile.ui.components.LikeHeartButton(
                        isLiked = likedAlbumsState.isLiked(album),
                        onClick = { onToggleLike(album) },
                        inactiveTint = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                    )
                }
            }
        }
    }
}

@Composable
private fun CreatePanelScrim(
    visible: Boolean,
    reduceMotion: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val alphaState = animateFloatAsState(
        targetValue = if (visible) 0.5f else 0f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.9f, stiffness = 300f),
        label = "createBackgroundScrim"
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val currentAlpha = alphaState.value
                if (currentAlpha > 0f) {
                    drawRect(color = Color.Black, alpha = currentAlpha)
                }
            }
            .then(
                if (visible) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                } else {
                    Modifier
                }
            )
    )
}
