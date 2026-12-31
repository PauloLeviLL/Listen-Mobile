
package com.paulolevill.listen.mobile.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import com.paulolevill.listen.mobile.R
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.likes.LikedAlbumsController
import com.paulolevill.listen.mobile.data.likes.LikedTracksController
import com.paulolevill.listen.mobile.data.lyrics.LyricsCoordinator
import com.paulolevill.listen.mobile.data.lyrics.LyricsRequest
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistCoordinator
import com.paulolevill.listen.mobile.data.playlist.PlaylistListUiState
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationComposition
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationUiState
import com.paulolevill.listen.mobile.data.playlist.PlaylistRepository
import com.paulolevill.listen.mobile.data.playlist.PlaylistWriteResult
import com.paulolevill.listen.mobile.data.playlist.RemotePlaylistRepository
import com.paulolevill.listen.mobile.data.playlist.SharedPreferencesPlaylistCoverStore
import com.paulolevill.listen.mobile.data.playlist.cropAndCompressCoverBitmap
import com.paulolevill.listen.mobile.data.playlist.decodeCoverBitmapFromUri
import com.paulolevill.listen.mobile.data.playlist.uploadPlaylistCoverBytes
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.PlaybackResolutionRepository
import com.paulolevill.listen.mobile.data.remote.TrackLyricsRepository
import com.paulolevill.listen.mobile.data.remote.TrackRecommendationsRepository
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.remote.toCatalogTrack
import com.paulolevill.listen.mobile.playback.ActivePlaybackModality
import com.paulolevill.listen.mobile.playback.CatalogPlaybackCoordinator
import com.paulolevill.listen.mobile.playback.CatalogPlaybackResult
import com.paulolevill.listen.mobile.playback.PlaybackController
import com.paulolevill.listen.mobile.playback.PlaybackEventReporter
import com.paulolevill.listen.mobile.data.remote.toRecommendedAlbumResponse
import com.paulolevill.listen.mobile.playback.PlaybackModality
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.PlaybackSessionCoordinator
import com.paulolevill.listen.mobile.playback.WebViewYouTubeEmbedPlaybackAdapter
import com.paulolevill.listen.mobile.playback.YouTubePlaybackBridge
import com.paulolevill.listen.mobile.ui.album.AlbumSelectionState
import com.paulolevill.listen.mobile.ui.artist.ArtistSelectionState
import com.paulolevill.listen.mobile.ui.home.HomeScreen
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationItemUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import com.paulolevill.listen.mobile.ui.playlist.AddTracksSubmitResult
import com.paulolevill.listen.mobile.ui.playlist.PlaylistCoverCropScreen
import com.paulolevill.listen.mobile.ui.playlist.addTrackCandidateKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import com.paulolevill.listen.mobile.ui.theme.AlbumArtworkThemeController
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceLow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(
    lifecycleOwner: LifecycleOwner,
    modifier: Modifier = Modifier,
    defaultVolume: Float = 1f,
    reduceMotion: Boolean = false,
    onDefaultVolumeChange: (Float) -> Unit = {},
    onReduceMotionChange: (Boolean) -> Unit = {}
) {
    val controllerState = remember {
        mutableStateOf<PlaybackController?>(null)
    }

    val connectionState = remember {
        mutableStateOf(ConnectionState.Disconnected)
    }

    val selectedNavigationItem = remember {
        mutableStateOf("home")
    }

    val selectedPlaylist = remember {
        mutableStateOf<Playlist?>(null)
    }
    val publicProfileStack = remember {
        mutableStateListOf<String>()
    }

    val isAddingTracks = remember {
        mutableStateOf(false)
    }

    val isSettingsOpen = remember {
        mutableStateOf(false)
    }

    val artistSelection = remember {
        ArtistSelectionState()
    }

    val albumSelection = remember {
        AlbumSelectionState()
    }

    val applicationContext = LocalContext.current.applicationContext
    val migrationController = remember(applicationContext) {
        PlaylistMigrationComposition.get(applicationContext)
    }
    val migrationState by migrationController.state.collectWhileStarted(lifecycleOwner)
    val localPlaylistAvailability by migrationController.localPlaylistAvailability
        .collectWhileStarted(lifecycleOwner)

    val playlistRepository = remember(lifecycleOwner) {
        PlaylistRepository(lifecycleOwner as Context)
    }

    // C2: leitura remota autenticada via coordinator (isolada por conta).
    val remotePlaylistSource = remember {
        RemotePlaylistRepository(ApiClient.api)
    }
    val playlistCoverStore = remember(lifecycleOwner) {
        SharedPreferencesPlaylistCoverStore(lifecycleOwner as Context)
    }
    val playlistCoordinator = remember(lifecycleOwner) {
        PlaylistCoordinator(
            localSource = playlistRepository,
            remoteSource = remotePlaylistSource,
            coverStore = playlistCoverStore,
            authState = AuthSession.state
        )
    }

    val authState by AuthSession.state.collectWhileStarted(lifecycleOwner)
    val playlistListState by playlistCoordinator.listState.collectAsState()
    val playlistDetailState by playlistCoordinator.detailState.collectAsState()
    val playlistRetryScope = rememberCoroutineScope()
    val catalogPlaybackScope = rememberCoroutineScope()
    val catalogPlaybackCoordinator = remember {
        CatalogPlaybackCoordinator(PlaybackResolutionRepository()::resolvePlayback)
    }
    val trackRecommendationsRepository = remember {
        TrackRecommendationsRepository()
    }
    val context = LocalContext.current
    val exposureTracker = remember(context) {
        com.paulolevill.listen.mobile.data.recommendations.RecommendationExposureTracker(
            store = com.paulolevill.listen.mobile.data.recommendations.RecommendationExposureStore(
                com.paulolevill.listen.mobile.data.recommendations.SharedPreferencesRecommendationExposureKeyValueStore(context)
            )
        )
    }
    val playbackEventReporter = remember(catalogPlaybackScope, exposureTracker) {
        PlaybackEventReporter(
            scope = catalogPlaybackScope,
            exposureTracker = exposureTracker
        )
    }

    DisposableEffect(lifecycleOwner, exposureTracker, catalogPlaybackScope) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                catalogPlaybackScope.launch { exposureTracker.flushPending() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val lyricsScope = rememberCoroutineScope()
    val lyricsCoordinator = remember(lyricsScope) {
        LyricsCoordinator(
            repository = TrackLyricsRepository(),
            scope = lyricsScope
        )
    }
    val lyricsState by lyricsCoordinator.state.collectAsState()

    DisposableEffect(lyricsCoordinator) {
        onDispose {
            lyricsCoordinator.clear()
        }
    }

    // Falhas de escrita (C3) usam o mesmo feedback do aviso de sessão
    // expirada: Toast, sem alterar o layout aprovado.
    fun showWriteError(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val pendingCoverPlaylist = remember { mutableStateOf<Playlist?>(null) }
    val cropTargetPlaylist = remember { mutableStateOf<Playlist?>(null) }
    val cropBitmap = remember { mutableStateOf<Bitmap?>(null) }
    val isUploadingCover = remember { mutableStateOf(false) }
    val coverUploadError = remember { mutableStateOf<String?>(null) }

    fun closeCoverCropEditor() {
        val oldBitmap = cropBitmap.value
        cropBitmap.value = null
        cropTargetPlaylist.value = null
        coverUploadError.value = null
        isUploadingCover.value = false
        if (oldBitmap != null && !oldBitmap.isRecycled) {
            oldBitmap.recycle()
        }
    }

    val coverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = pendingCoverPlaylist.value
        pendingCoverPlaylist.value = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult

        playlistRetryScope.launch {
            val decoded = withContext(Dispatchers.IO) {
                decodeCoverBitmapFromUri(context, uri)
            }
            if (decoded == null) {
                showWriteError("Não foi possível abrir a imagem selecionada.")
            } else {
                closeCoverCropEditor()
                cropTargetPlaylist.value = target
                cropBitmap.value = decoded
            }
        }
    }

    fun startPlaylistCoverPicker(playlist: Playlist) {
        if (!playlist.isRemote) {
            showWriteError("Entre na sua conta para definir uma capa personalizada.")
            return
        }
        pendingCoverPlaylist.value = playlist
        coverPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val likedTracksController = remember(catalogPlaybackScope) {
        LikedTracksController(
            repository = HomeFeedRepository(),
            scope = catalogPlaybackScope,
            onFeedback = ::showWriteError
        )
    }
    val likedTracksState by likedTracksController.state.collectAsState()

    val likedAlbumsController = remember(catalogPlaybackScope) {
        LikedAlbumsController(
            repository = HomeFeedRepository(),
            scope = catalogPlaybackScope,
            onFeedback = ::showWriteError
        )
    }
    val likedAlbumsState by likedAlbumsController.state.collectAsState()

    val artworkThemeController = remember(applicationContext, catalogPlaybackScope) {
        AlbumArtworkThemeController(
            context = applicationContext,
            scope = catalogPlaybackScope
        )
    }
    val artworkTheme by artworkThemeController.theme.collectAsState()

    LaunchedEffect(authState) {
        val userId = (authState as? AuthUiState.LoggedIn)?.user?.id
        likedTracksController.setAuthenticated(userId)
        likedAlbumsController.setAuthenticated(userId)
    }

    val playbackSessionCoordinator = remember(context) {
        PlaybackSessionCoordinator(
            catalogCoordinator = catalogPlaybackCoordinator,
            scope = catalogPlaybackScope,
            createYouTubeAdapter = { YouTubePlaybackBridge.createAdapter(context) },
            enqueueAndPlayMedia3 = { item ->
                val playbackController = controllerState.value
                playbackController != null &&
                    playbackController.isConnected.value &&
                    playbackController.setQueue(listOf(item)) &&
                    playbackController.playAt(0)
            },
            stopMedia3 = {
                val playbackController = controllerState.value
                if (playbackController != null && playbackController.isConnected.value) {
                    playbackController.setQueue(emptyList())
                }
            },
            onUnavailable = { reason ->
                showWriteError(reason)
            },
            onFailure = { kind ->
                val message = when (kind) {
                    CatalogPlaybackResult.FailureKind.NETWORK -> "Sem conexão com a internet."
                    CatalogPlaybackResult.FailureKind.TIMEOUT -> "A requisição demorou demais."
                    CatalogPlaybackResult.FailureKind.SESSION_UNAVAILABLE ->
                        "Sessão de reprodução indisponível."
                    CatalogPlaybackResult.FailureKind.INVALID_TRACK,
                    CatalogPlaybackResult.FailureKind.HTTP,
                    CatalogPlaybackResult.FailureKind.INVALID_RESPONSE ->
                        "Não foi possível iniciar esta faixa."
                }
                showWriteError(message)
            },
            playMedia3 = {
                val playbackController = controllerState.value
                if (playbackController != null && playbackController.isConnected.value) {
                    playbackController.play()
                }
            },
            pauseMedia3 = {
                val playbackController = controllerState.value
                if (playbackController != null && playbackController.isConnected.value) {
                    playbackController.pause()
                }
            },
            seekMedia3 = { positionMs ->
                val playbackController = controllerState.value
                playbackController != null &&
                    playbackController.isConnected.value &&
                    playbackController.seekTo(positionMs)
            },
            onYouTubeAdapterChanged = { adapter ->
                YouTubePlaybackBridge.onActiveAdapterChanged(adapter)
            },
            onQueueChanged = { items, currentIndex ->
                YouTubePlaybackBridge.updateQueue(items, currentIndex)
            },
            recommendationsSource = trackRecommendationsRepository,
            playbackEventReporter = playbackEventReporter,
            onRadioFeedback = { message ->
                showWriteError(message)
            }
        )
    }
    DisposableEffect(playbackSessionCoordinator) {
        YouTubePlaybackBridge.setQueueNavigation { index ->
            playbackSessionCoordinator.playAt(index)
        }
        onDispose {
            YouTubePlaybackBridge.setQueueNavigation(null)
        }
    }
    val sessionUiStateState = playbackSessionCoordinator.uiState.collectAsState()
    val sessionUiState = sessionUiStateState.value
    val queuePositionMsProvider = remember(sessionUiStateState) {
        { sessionUiStateState.value.positionMs }
    }
    val queueDurationMsProvider = remember(sessionUiStateState) {
        { sessionUiStateState.value.durationMs }
    }

    val themeTrackKey = sessionUiState.activeYouTubeTrack?.mediaId
        ?: sessionUiState.currentItem?.itemId
        ?: controllerState.value?.let { ctrl ->
            if (ctrl.queueItemCount.intValue > 0 && ctrl.currentQueueIndex.intValue >= 0) {
                "legacy:${ctrl.currentQueueIndex.intValue}:${ctrl.currentArtworkUri.value.orEmpty()}"
            } else {
                null
            }
        }
    val themeArtworkUrl = sessionUiState.currentItem?.artworkUri
        ?.takeIf { it.isNotBlank() }
        ?: sessionUiState.activeYouTubeTrack?.artworkUrl?.takeIf { it.isNotBlank() }
        ?: controllerState.value?.currentArtworkUri?.value

    LaunchedEffect(themeTrackKey, themeArtworkUrl) {
        artworkThemeController.updateTrack(themeTrackKey, themeArtworkUrl)
    }
    val youTubeAdapter by playbackSessionCoordinator.youTubeAdapter.collectAsState()
    val youTubeState = youTubeAdapter?.state?.collectAsState()?.value
    val youTubeClipMode = remember { mutableStateOf(false) }
    val youTubeClipBounds = remember { mutableStateOf<Rect?>(null) }
    val playerRootOrigin = remember { mutableStateOf(Offset.Zero) }
    val isYouTubeMode = sessionUiState.modality == ActivePlaybackModality.YOUTUBE_EMBED
    val youTubeView = (youTubeAdapter as? WebViewYouTubeEmbedPlaybackAdapter)?.view

    LaunchedEffect(sessionUiState.fullPlayerVisible, isYouTubeMode) {
        if (!sessionUiState.fullPlayerVisible || !isYouTubeMode) {
            youTubeClipMode.value = false
            youTubeClipBounds.value = null
        }
    }

    fun selectCatalogTrack(track: YouTubeCatalogTrack) {
        playbackSessionCoordinator.selectCatalogTrack(track)
    }

    LaunchedEffect(playlistCoordinator, authState) {
        playlistCoordinator.onAuthStateChanged(authState)

        // Evita manter uma playlist remota selecionada após logout:
        // sem sessão, o detalhe não tem fonte e a tela ficaria presa
        // ao indicador de carregamento.
        if (authState is AuthUiState.LoggedOut) {
            selectedPlaylist.value = null
            isAddingTracks.value = false
        }
    }

    LaunchedEffect(playlistCoordinator, migrationController, migrationState) {
        val hasCompletedRun = when (val state = migrationState) {
            is PlaylistMigrationUiState.Completed -> state.summary != null
            is PlaylistMigrationUiState.CompletedWithIssues -> true
            else -> false
        }
        if (!hasCompletedRun || migrationController.state.value != migrationState) {
            return@LaunchedEffect
        }

        val session = migrationController.currentAuthenticatedSessionOrNull()
            ?: return@LaunchedEffect
        playlistCoordinator.refreshAfterMigration(session)
    }

    LaunchedEffect(playlistCoordinator, selectedPlaylist.value) {
        val playlist = selectedPlaylist.value

        if (playlist != null && playlist.isRemote) {
            playlistCoordinator.loadDetail(playlist.id)
        } else {
            playlistCoordinator.resetDetail()
        }
    }

    val playlists = remember(playlistListState) {
        mutableStateListOf<Playlist>().apply {
            addAll(
                (playlistListState as? PlaylistListUiState.Success)
                    ?.playlists
                    ?: emptyList()
            )
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {

            override fun onStart(owner: LifecycleOwner) {
                if (connectionState.value == ConnectionState.Connecting) return

                if (controllerState.value?.isConnected?.value == true) return

                connectToService(
                    controllerState,
                    connectionState,
                    lifecycleOwner
                )
            }

            override fun onDestroy(owner: LifecycleOwner) {
                playbackSessionCoordinator.release()
                controllerState.value?.disconnect()
                controllerState.value = null
                connectionState.value = ConnectionState.Disconnected
            }

            override fun onResume(owner: LifecycleOwner) {
                playbackSessionCoordinator.onHostForeground()
            }

            override fun onStop(owner: LifecycleOwner) {
                playbackSessionCoordinator.onHostBackground()
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playbackSessionCoordinator.release()
            controllerState.value?.disconnect()
            controllerState.value = null
            connectionState.value = ConnectionState.Disconnected
        }
    }

    val controller = controllerState.value

    LaunchedEffect(controller, defaultVolume) {
        controller?.setVolume(defaultVolume)
    }

    val isPlaying = controller?.isPlaying?.value == true
    val isBuffering = controller?.playbackState?.value == Player.STATE_BUFFERING

    LaunchedEffect(controller, isPlaying, isBuffering) {
        if (controller != null) {
            controller.updateProgress()

            while (isPlaying && !isBuffering) {
                delay(250)
                controller.updateProgress()
            }
        }
    }

    val activeQueueItem = sessionUiState.currentItem
    PlayerLyricsSyncEffect(
        coordinator = lyricsCoordinator,
        currentItem = activeQueueItem,
        sessionDurationMs = sessionUiState.durationMs
    )
    val media3PlaybackState = controller?.playbackState?.value ?: Player.STATE_IDLE
    val media3IsPlaying = controller?.isPlaying?.value == true
    val media3ErrorCode = controller?.playbackErrorCode?.value
    val media3Position = controller?.currentPosition?.value ?: 0L
    val media3Duration = controller?.duration?.value ?: 0L
    val media3QueueRevision = controller?.queueRevision?.intValue ?: 0
    val media3QueueIndex = controller?.currentQueueIndex?.intValue ?: -1
    val media3CurrentMediaId = if (activeQueueItem is PlaybackQueueItem.Media3) {
        controller?.currentQueueItem()?.mediaId
    } else {
        null
    }

    LaunchedEffect(
        controller,
        sessionUiState.modality,
        activeQueueItem?.itemId,
        sessionUiState.playbackSessionToken,
        media3CurrentMediaId,
        media3PlaybackState,
        media3IsPlaying,
        media3ErrorCode,
        media3Position,
        media3Duration,
        media3QueueRevision,
        media3QueueIndex
    ) {
        if (controller != null &&
            activeQueueItem is PlaybackQueueItem.Media3 &&
            media3CurrentMediaId != null
        ) {
            playbackSessionCoordinator.updateMedia3Playback(
                mediaId = media3CurrentMediaId,
                playbackState = media3PlaybackState,
                isPlaying = media3IsPlaying,
                errorCode = media3ErrorCode,
                positionMs = media3Position,
                durationMs = media3Duration,
                playbackSessionToken = sessionUiState.playbackSessionToken
            )
        }
    }

    val navigationItems = listOf(
        BottomNavigationItemUi(
            id = "home",
            label = "Início",
            icon = painterResource(R.drawable.ic_home)
        ),
        BottomNavigationItemUi(
            id = "search",
            label = "Buscar",
            icon = painterResource(R.drawable.ic_search)
        ),
        BottomNavigationItemUi(
            id = "library",
            label = "Sua biblioteca",
            icon = painterResource(R.drawable.ic_library)
        ),
        BottomNavigationItemUi(
            id = "create",
            label = "Criar",
            icon = null
        )
    )

    val fullPlayerYouTubeOpen = sessionUiState.fullPlayerVisible &&
        (controller != null || isYouTubeMode)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                playerRootOrigin.value = coordinates.positionInRoot()
            }
    ) {
    val isPublicProfileVisible = publicProfileStack.isNotEmpty() &&
        selectedPlaylist.value == null &&
        !isAddingTracks.value &&
        albumSelection.selectedAlbum == null &&
        artistSelection.selectedArtist == null

    HomeScreen(
        tracks = emptyList<RecommendedTrackUi>(),
        albums = emptyList<RecommendedAlbumUi>(),
        playlists = playlists,
        playlistListState = playlistListState,
        onRetryPlaylists = {
            playlistRetryScope.launch {
                playlistCoordinator.retry()
            }
        },
        playlistDetailState = playlistDetailState,
        onRetryPlaylistDetail = {
            playlistRetryScope.launch {
                selectedPlaylist.value?.let { playlist ->
                    playlistCoordinator.loadDetail(playlist.id)
                }
            }
        },

        // C3: a criação passa pelo coordinator, que ramifica por
        // autenticação (remoto para logado, local para deslogado) e
        // reemite a lista — o snapshot local é regenerado a partir do
        // playlistListState.
        onCreatePlaylist = { name ->
            playlistRetryScope.launch {
                when (val result = playlistCoordinator.createPlaylist(name)) {
                    is PlaylistWriteResult.Success -> {
                        selectedPlaylist.value = result.playlist
                        isAddingTracks.value = false
                        selectedNavigationItem.value = "library"
                    }

                    is PlaylistWriteResult.Error -> {
                        showWriteError(result.message)
                    }

                    PlaylistWriteResult.Discarded,
                    PlaylistWriteResult.Deleted -> Unit
                }
            }
        },

        playbackController = controller,

        navigationItems = navigationItems,
        selectedNavigationItem = selectedNavigationItem.value,

        onNavigationItemSelected = { item ->
            isAddingTracks.value = false
            selectedPlaylist.value = null
            publicProfileStack.clear()
            artistSelection.close()
            albumSelection.close()
            selectedNavigationItem.value = item
        },

        isSettingsOpen = isSettingsOpen.value,
        onSettingsOpen = {
            isSettingsOpen.value = true
        },
        onSettingsClose = {
            isSettingsOpen.value = false
        },

        onProfileOpen = {
            publicProfileStack.clear()
            selectedNavigationItem.value = "profile"
        },

        onTrackClick = { track -> selectCatalogTrack(track.toCatalogTrack()) },
        onCatalogTrackClick = { track -> selectCatalogTrack(track) },
        onSearchTrackClick = { track -> playbackSessionCoordinator.selectTrackWithRadio(track) },
        onCatalogTrackClickFromPlaylist = { track, playlistId ->
            playbackSessionCoordinator.selectCatalogTrack(track, sourcePlaylistId = playlistId)
        },
        onAddToQueue = { track ->
            playbackSessionCoordinator.enqueueTrack(track)
        },
        onPlayContext = { tracks, startIndex, context, playlistId ->
            playbackSessionCoordinator.selectCatalogContext(
                tracks = tracks,
                startIndex = startIndex,
                context = context,
                sourcePlaylistId = playlistId
            )
        },
        activeQueueContext = sessionUiState.queueContext,
        onTogglePlaylistShuffle = { playlistId ->
            val current = sessionUiState.queueContext
            if (current.type == com.paulolevill.listen.mobile.playback.PlaybackQueueContextType.PLAYLIST &&
                current.id == playlistId
            ) {
                playbackSessionCoordinator.togglePlaylistShuffle()
            }
        },
        onRelatedArtistClick = { artist -> artistSelection.open(artist) },
        onAlbumClick = { album -> albumSelection.open(album.toRecommendedAlbumResponse()) },

        onQueueClick = {
            isAddingTracks.value = false
            selectedPlaylist.value = null
            publicProfileStack.clear()
            selectedNavigationItem.value = "queue"
        },

        onPlayRecommendations = {
            playbackSessionCoordinator.prepareForMedia3Playback()
            controller?.play()
        },

        onPlayPause = {
            if (sessionUiState.currentItem != null) {
                playbackSessionCoordinator.togglePlayPause()
            } else {
                playbackSessionCoordinator.prepareForMedia3Playback()
                controller?.togglePlayPause()
            }
        },

        onMiniPlayerClick = {
            playbackSessionCoordinator.openFullPlayer()
        },

        onSkipPrevious = {
            if (sessionUiState.currentItem != null) {
                playbackSessionCoordinator.skipToPrevious()
            } else {
                controller?.skipToPrevious()
            }
        },

        onSkipNext = {
            if (sessionUiState.currentItem != null) {
                playbackSessionCoordinator.skipToNext()
            } else {
                controller?.skipToNext()
            }
        },

        selectedPlaylist = selectedPlaylist.value,

        onPlaylistClick = { playlist ->
            isAddingTracks.value = false
            selectedPlaylist.value = playlist
        },

        onPlaylistBack = {
            isAddingTracks.value = false
            selectedPlaylist.value = null
        },

        // C3: renomear/capa passam pelo coordinator. A lista é atualizada
        // por ele (patch por id); a UI apenas reflete a playlist aberta.
        onPlaylistRename = { newName ->
            selectedPlaylist.value?.let { current ->
                playlistRetryScope.launch {
                    when (
                        val result = playlistCoordinator.renamePlaylist(
                            current.id,
                            newName
                        )
                    ) {
                        is PlaylistWriteResult.Success -> {
                            if (selectedPlaylist.value?.id == result.playlist.id) {
                                selectedPlaylist.value = result.playlist
                            }
                        }

                        is PlaylistWriteResult.Error -> {
                            showWriteError(result.message)
                        }

                        PlaylistWriteResult.Discarded,
                        PlaylistWriteResult.Deleted -> Unit
                    }
                }
            }
        },

        onPlaylistCoverChange = { coverId ->
            selectedPlaylist.value?.let { current ->
                val updated = playlistCoordinator.updateCover(
                    current.id,
                    coverId
                )

                if (updated != null &&
                    selectedPlaylist.value?.id == updated.id
                ) {
                    selectedPlaylist.value = updated
                }
            }
        },
        onPlaylistPickCover = { playlist -> startPlaylistCoverPicker(playlist) },

        onPlaylistVisibilityChange = { isPublic ->
            selectedPlaylist.value?.let { current ->
                val updated = playlistRepository.updateVisibility(
                    current.id,
                    isPublic
                )

                if (updated != null) {
                    val index = playlists.indexOfFirst {
                        it.id == updated.id
                    }

                    if (index >= 0) {
                        playlists[index] = updated
                    }

                    selectedPlaylist.value = updated
                }
            }
        },

        // C3: exclusão remota (somente playlists remotas exibem a ação na
        // interface). O coordinator limpa lista, detalhe e o espelho de
        // capa da conta atual; a UI fecha a playlist excluída.
        onPlaylistDelete = {
            selectedPlaylist.value?.let { current ->
                val playlistId = current.id

                playlistRetryScope.launch {
                    when (
                        val result = playlistCoordinator.deletePlaylist(playlistId)
                    ) {
                        PlaylistWriteResult.Deleted -> {
                            if (selectedPlaylist.value?.id == playlistId) {
                                selectedPlaylist.value = null
                                isAddingTracks.value = false
                            }
                        }

                        is PlaylistWriteResult.Error -> {
                            showWriteError(result.message)
                        }

                        is PlaylistWriteResult.Success,
                        PlaylistWriteResult.Discarded -> Unit
                    }
                }
            }
        },

        onPlaylistShare = {
            // Compartilhamento será implementado posteriormente.
        },

        onPlaylistAddTracks = {
            isAddingTracks.value = true
        },

        isAddingTracks = isAddingTracks.value,

        onAddTracksBack = {
            isAddingTracks.value = false
        },

        onConfirmAddTracks = { tracksToAdd ->
            val target = selectedPlaylist.value
            if (target == null || !target.isRemote) {
                AddTracksSubmitResult(
                    addedCount = 0,
                    duplicateCount = 0,
                    failedKeys = tracksToAdd.map { addTrackCandidateKey(it) }.toSet(),
                    errorMessage = "Entre na sua conta para adicionar músicas a playlists remotas."
                )
            } else {
                var addedCount = 0
                var duplicateCount = 0
                val failedKeys = mutableSetOf<String>()
                var lastError: String? = null

                try {
                    for (track in tracksToAdd) {
                        val key = addTrackCandidateKey(track)
                        when (val result = ApiClient.safeApiCall { ApiClient.api.addPlaylistTrack(target.id, track) }) {
                            is ApiResult.Success -> addedCount += 1
                            is ApiResult.HttpError -> {
                                if (result.code == 409) {
                                    duplicateCount += 1
                                } else {
                                    failedKeys.add(key)
                                    lastError = result.apiMessage ?: "Não foi possível adicionar uma ou mais músicas."
                                }
                            }
                            is ApiResult.NetworkError -> {
                                failedKeys.add(key)
                                lastError = "Sem conexão com a internet."
                            }
                            is ApiResult.Timeout -> {
                                failedKeys.add(key)
                                lastError = "A requisição demorou demais."
                            }
                            is ApiResult.InvalidResponse -> {
                                failedKeys.add(key)
                                lastError = result.message
                            }
                        }
                    }
                } finally {
                    // Garante atualização local mesmo se a coroutine for cancelada após
                    // algumas faixas já terem sido gravadas, sem engolir CancellationException.
                    if (addedCount > 0 || duplicateCount > 0) {
                        withContext(NonCancellable) {
                            playlistCoordinator.loadDetail(target.id)
                            playlistCoordinator.retry()
                        }
                    }
                }

                if (failedKeys.isEmpty()) {
                    val msg = when {
                        addedCount == 1 -> "1 música adicionada à playlist."
                        addedCount > 1 -> "$addedCount músicas adicionadas à playlist."
                        duplicateCount > 0 -> "As músicas selecionadas já estavam na playlist."
                        else -> "Nenhuma música adicionada."
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }

                AddTracksSubmitResult(
                    addedCount = addedCount,
                    duplicateCount = duplicateCount,
                    failedKeys = failedKeys,
                    errorMessage = lastError
                )
            }
        },

        onProfileEditClick = {},
        onProfileSettingsClick = {
            isSettingsOpen.value = true
        },
        onProfileBack = {
            selectedNavigationItem.value = "home"
        },
        onProfileViewAllPlaylists = {
            selectedNavigationItem.value = "library"
        },

        selectedArtist = artistSelection.selectedArtist,
        onArtistClick = { artist -> artistSelection.open(artist) },
        onArtistBack = { artistSelection.back() },

        selectedAlbum = albumSelection.selectedAlbum,
        onCatalogAlbumClick = { album -> albumSelection.open(album) },
        onCatalogAlbumBack = { albumSelection.close() },
        onCatalogAlbumPlay = { tracks -> playbackSessionCoordinator.selectCatalogAlbum(tracks, 0) },
        selectedPublicUsername = publicProfileStack.lastOrNull(),
        onPublicUserClick = { username ->
            selectedPlaylist.value = null
            publicProfileStack.add(username)
        },
        onPublicUserBack = {
            if (publicProfileStack.isNotEmpty()) {
                publicProfileStack.removeAt(publicProfileStack.lastIndex)
            }
        },

        defaultVolume = defaultVolume,
        reduceMotion = reduceMotion,
        onDefaultVolumeChange = onDefaultVolumeChange,
        onReduceMotionChange = onReduceMotionChange,

        authState = authState,
        migrationController = migrationController,
        migrationState = migrationState,
        localPlaylistAvailability = localPlaylistAvailability,
        activeYouTubeTrack = sessionUiState.activeYouTubeTrack,
        activeQueueItem = sessionUiState.currentItem,
        isQueuePlaying = sessionUiState.isPlaying,
        queuePositionMsProvider = queuePositionMsProvider,
        queueDurationMsProvider = queueDurationMsProvider,
        likedTracksState = likedTracksState,
        onToggleLikeTrack = { track -> likedTracksController.toggleLike(track) },
        likedAlbumsState = likedAlbumsState,
        onToggleLikeAlbum = { album -> likedAlbumsController.toggleLike(album) },
        onRefreshLikes = {
            likedTracksController.refresh()
            likedAlbumsController.refresh()
        },
        artworkTheme = artworkTheme,
        exposureTracker = exposureTracker,
        exposureScope = catalogPlaybackScope,

        modifier = Modifier
            .fillMaxSize()
            .then(
                if (artistSelection.selectedArtist == null && !isPublicProfileVisible) {
                    Modifier.windowInsetsPadding(WindowInsets.statusBars)
                } else {
                    Modifier
                }
            )
    )
        if (artistSelection.selectedArtist == null &&
            !isPublicProfileVisible &&
            !fullPlayerYouTubeOpen
        ) {
            // Mantém o fundo da barra de status apenas nas telas com topbar padrão.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(ListenSurfaceLow)
            )
        }
        AnimatedVisibility(
            visible = fullPlayerYouTubeOpen,
            enter = if (reduceMotion) {
                EnterTransition.None
            } else {
                slideInVertically(
                    initialOffsetY = { it / 2 },
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                ) + scaleIn(
                    initialScale = 0.96f,
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                ) + fadeIn(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                )
            },
            exit = if (reduceMotion) {
                ExitTransition.None
            } else {
                slideOutVertically(
                    targetOffsetY = { it / 2 },
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                ) + scaleOut(
                    targetScale = 0.96f,
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                ) + fadeOut(
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                )
            },
            modifier = Modifier.fillMaxSize()
        ) {
            FullPlayerScreen(
                controller = controller,
                onClose = { playbackSessionCoordinator.closeFullPlayer() },
                isYouTubeMode = isYouTubeMode,
                youTubeTrack = sessionUiState.activeYouTubeTrack,
                youTubeState = youTubeState,
                // O host persistente da WebView fica montado neste Box raiz; o FullPlayer
                // apenas informa o modo Clipe e a área 16:9 onde o slot deve aparecer.
                youTubeView = null,
                onYouTubeClipModeChanged = { isClip -> youTubeClipMode.value = isClip },
                onYouTubeClipBoundsChanged = { bounds -> youTubeClipBounds.value = bounds },
                onYouTubePlay = {
                    playbackSessionCoordinator.play()
                },
                onYouTubePause = {
                    playbackSessionCoordinator.pause()
                },
                onYouTubeSeekTo = { positionMs ->
                    playbackSessionCoordinator.seekTo(positionMs)
                },
                onYouTubeEndSession = {
                    playbackSessionCoordinator.endYouTubeSession()
                },
                globalQueue = sessionUiState.queue,
                globalQueueContext = sessionUiState.queueContext,
                globalCurrentIndex = sessionUiState.currentIndex,
                currentQueueItem = sessionUiState.currentItem,
                playbackStatus = sessionUiState.playbackStatus,
                globalIsPlaying = sessionUiState.isPlaying,
                globalPositionMs = sessionUiState.positionMs,
                globalDurationMs = sessionUiState.durationMs,
                errorMessage = sessionUiState.errorMessage,
                lyricsState = lyricsState,
                onRetryLyrics = { lyricsCoordinator.retry() },
                likedTracksState = likedTracksState,
                onToggleLike = { track -> likedTracksController.toggleLike(track) },
                artworkTheme = artworkTheme,
                onPlayAt = { index -> playbackSessionCoordinator.playAt(index) },
                onMoveQueueItem = { fromIndex, toIndex ->
                    playbackSessionCoordinator.moveQueueItem(fromIndex, toIndex)
                },
                onSkipPrevious = { playbackSessionCoordinator.skipToPrevious() },
                onSkipNext = { playbackSessionCoordinator.skipToNext() },
                onTogglePlayPause = { playbackSessionCoordinator.togglePlayPause() },
                onSeek = { positionMs -> playbackSessionCoordinator.seekTo(positionMs) },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (youTubeView != null) {
            val rootOrigin = playerRootOrigin.value
            val visibleClipBounds = youTubeClipBounds.value?.takeIf {
                sessionUiState.fullPlayerVisible &&
                    isYouTubeMode &&
                    youTubeClipMode.value
            }?.let { bounds ->
                Rect(
                    left = bounds.left - rootOrigin.x,
                    top = bounds.top - rootOrigin.y,
                    right = bounds.right - rootOrigin.x,
                    bottom = bounds.bottom - rootOrigin.y
                )
            }
            PersistentYouTubeEmbedHost(
                youTubeView = youTubeView,
                clipBounds = visibleClipBounds,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }

        val activeCropBitmap = cropBitmap.value
        val activeCropPlaylist = cropTargetPlaylist.value
        if (activeCropBitmap != null && activeCropPlaylist != null) {
            PlaylistCoverCropScreen(
                bitmap = activeCropBitmap,
                playlistName = activeCropPlaylist.name,
                isUploading = isUploadingCover.value,
                errorMessage = coverUploadError.value,
                onCancel = { closeCoverCropEditor() },
                onConfirm = { cropRect ->
                    if (isUploadingCover.value) return@PlaylistCoverCropScreen
                    isUploadingCover.value = true
                    coverUploadError.value = null
                    playlistRetryScope.launch {
                        val jpegBytes = withContext(Dispatchers.Default) {
                            cropAndCompressCoverBitmap(activeCropBitmap, cropRect)
                        }
                        if (jpegBytes == null) {
                            isUploadingCover.value = false
                            coverUploadError.value = "Não foi possível preparar a imagem (limite de 5 MB)."
                            return@launch
                        }

                        when (val result = uploadPlaylistCoverBytes(ApiClient.api, activeCropPlaylist.id, jpegBytes)) {
                            is ApiResult.Success -> {
                                val updated = playlistCoordinator.applyRemoteCoverUpdate(
                                    playlistId = activeCropPlaylist.id,
                                    customCoverUrl = result.data.customCoverUrl,
                                    coverUrl = result.data.coverUrl,
                                    updatedAtUtc = result.data.updatedAtUtc
                                )
                                if (updated != null && selectedPlaylist.value?.id == updated.id) {
                                    selectedPlaylist.value = updated
                                }
                                closeCoverCropEditor()
                                Toast.makeText(context, "Capa da playlist atualizada.", Toast.LENGTH_SHORT).show()
                            }
                            is ApiResult.HttpError -> {
                                isUploadingCover.value = false
                                if (result.code == 409) {
                                    playlistCoordinator.retry()
                                    if (selectedPlaylist.value?.id == activeCropPlaylist.id) {
                                        playlistCoordinator.loadDetail(activeCropPlaylist.id)
                                    }
                                    coverUploadError.value = "A capa foi alterada em outro dispositivo. Atualizamos os dados; tente novamente."
                                } else {
                                    coverUploadError.value = result.apiMessage ?: "Não foi possível enviar a capa."
                                }
                            }
                            is ApiResult.NetworkError -> {
                                isUploadingCover.value = false
                                coverUploadError.value = "Sem conexão com a internet. Tente novamente."
                            }
                            is ApiResult.Timeout -> {
                                isUploadingCover.value = false
                                coverUploadError.value = "O envio demorou demais. Tente novamente."
                            }
                            is ApiResult.InvalidResponse -> {
                                isUploadingCover.value = false
                                coverUploadError.value = result.message
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun PersistentYouTubeEmbedHost(
    youTubeView: WebView,
    clipBounds: Rect?,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val visibleBounds = clipBounds?.takeIf { it.width > 0f && it.height > 0f }
    val isClipVisible = visibleBounds != null
    val slotModifier = if (visibleBounds != null) {
        Modifier
            .offset {
                IntOffset(
                    x = visibleBounds.left.roundToInt(),
                    y = visibleBounds.top.roundToInt()
                )
            }
            .size(
                width = with(density) { visibleBounds.width.toDp() },
                height = with(density) { visibleBounds.height.toDp() }
            )
    } else {
        // Mantém o viewport mínimo mesmo com o Full Player fechado ou em Capa.
        Modifier.size(200.dp, 200.dp)
    }
    Box(
        modifier = modifier
            .then(slotModifier)
            .zIndex(if (isClipVisible) 1f else -1f)
            .graphicsLayer {
                alpha = if (isClipVisible) 1f else 0f
                translationX = if (isClipVisible) 0f else -10_000f
            }
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
    ) {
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
                    webView.requestLayout()
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
internal fun PlayerLyricsSyncEffect(
    coordinator: LyricsCoordinator,
    currentItem: PlaybackQueueItem?,
    sessionDurationMs: Long?
) {
    LaunchedEffect(
        coordinator,
        currentItem?.mediaId,
        currentItem?.modality,
        currentItem?.title,
        currentItem?.artist
    ) {
        coordinator.syncWithQueueItem(currentItem, sessionDurationMs)
    }
}

internal fun LyricsCoordinator.syncWithQueueItem(
    currentItem: PlaybackQueueItem?,
    sessionDurationMs: Long?
) {
    val request = currentItem?.let { lyricsRequestFor(it, sessionDurationMs) }
    if (request == null) {
        clear()
    } else {
        requestLyrics(request)
    }
}

internal fun lyricsRequestFor(
    item: PlaybackQueueItem,
    sessionDurationMs: Long?
): LyricsRequest? {
    if (!isLyricsEligible(item.modality)) return null
    return LyricsRequest(
        mediaId = item.mediaId,
        modality = item.modality,
        title = item.title,
        artist = item.artist,
        durationMs = item.durationMs?.takeIf { it > 0L }
            ?: sessionDurationMs?.takeIf { it > 0L }
    )
}

internal fun isLyricsEligible(modality: PlaybackModality): Boolean =
    modality == PlaybackModality.YOUTUBE_EMBED ||
        modality == PlaybackModality.LICENSED_STREAM

@Composable
private fun <T> StateFlow<T>.collectWhileStarted(
    lifecycleOwner: LifecycleOwner
): State<T> {
    val source = this
    return produceState(
        initialValue = source.value,
        key1 = source,
        key2 = lifecycleOwner
    ) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            source.collect { value = it }
        }
    }
}

private fun connectToService(
    controllerState: androidx.compose.runtime.MutableState<PlaybackController?>,
    connectionState: androidx.compose.runtime.MutableState<ConnectionState>,
    lifecycleOwner: LifecycleOwner
) {
    if (controllerState.value?.isConnected?.value == true) return

    connectionState.value = ConnectionState.Connecting

    PlaybackController.connect(
        context = lifecycleOwner as Context,
        lifecycleOwner = lifecycleOwner,
        onConnected = { controller ->
            controllerState.value = controller
            connectionState.value = ConnectionState.Connected
        },
        onError = { error ->
            connectionState.value = ConnectionState.Error
            error.printStackTrace()
        }
    )
}

enum class ConnectionState {
    Disconnected,
    Connecting,
    Connected,
    Error
}
