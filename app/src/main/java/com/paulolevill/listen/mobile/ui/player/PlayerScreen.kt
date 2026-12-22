
package com.paulolevill.listen.mobile.ui.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.Player
import com.paulolevill.listen.mobile.R
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistCoordinator
import com.paulolevill.listen.mobile.data.playlist.PlaylistListUiState
import com.paulolevill.listen.mobile.data.playlist.PlaylistRepository
import com.paulolevill.listen.mobile.data.playlist.RemotePlaylistRepository
import com.paulolevill.listen.mobile.data.playlist.SharedPreferencesPlaylistCoverStore
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.playback.PlaybackController
import com.paulolevill.listen.mobile.ui.album.AlbumSelectionState
import com.paulolevill.listen.mobile.ui.artist.ArtistSelectionState
import com.paulolevill.listen.mobile.ui.home.HomeScreen
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationItemUi
import com.paulolevill.listen.mobile.ui.profile.ProfileScreen
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    val authState by AuthSession.state.collectAsState()
    val playlistListState by playlistCoordinator.listState.collectAsState()
    val playlistDetailState by playlistCoordinator.detailState.collectAsState()
    val playlistRetryScope = rememberCoroutineScope()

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
                controllerState.value?.disconnect()
                controllerState.value = null
                connectionState.value = ConnectionState.Disconnected
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controllerState.value?.disconnect()
            controllerState.value = null
            connectionState.value = ConnectionState.Disconnected
        }
    }

    val controller = controllerState.value

    LaunchedEffect(controller, defaultVolume) {
        controller?.setVolume(defaultVolume)
    }

    val currentTitle = controller?.currentTitle?.value ?: "Nenhuma música"
    val currentArtist = controller?.currentArtist?.value ?: "Listen"
    val isPlaying = controller?.isPlaying?.value == true
    val isBuffering = controller?.playbackState?.value == Player.STATE_BUFFERING

    val currentPosition = controller?.currentPosition?.value ?: 0L
    val duration = controller?.duration?.value ?: 0L

    val playerProgress = if (duration > 0L) {
        (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    LaunchedEffect(controller, isPlaying, isBuffering) {
        if (controller != null) {
            controller.updateProgress()

            while (isPlaying && !isBuffering) {
                delay(250)
                controller.updateProgress()
            }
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

        onCreatePlaylist = { name ->
            val playlist = playlistRepository.createPlaylist(name)

            playlists.add(playlist)
            selectedPlaylist.value = playlist
            isAddingTracks.value = false
            selectedNavigationItem.value = "library"
        },

        playerTitle = currentTitle,
        playerArtist = currentArtist,
        isPlaying = isPlaying,
        playerCover = null,
        playerProgress = playerProgress,

        navigationItems = navigationItems,
        selectedNavigationItem = selectedNavigationItem.value,

        onNavigationItemSelected = { item ->
            isAddingTracks.value = false
            selectedPlaylist.value = null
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
            selectedNavigationItem.value = "profile"
        },

        onTrackClick = {},
        onAlbumClick = {},

        onQueueClick = {
            isAddingTracks.value = false
            selectedPlaylist.value = null
            selectedNavigationItem.value = "queue"
        },

        onPlayRecommendations = {
            controller?.play()
        },

        onPlayPause = {
            controller?.togglePlayPause()
        },

        onMiniPlayerClick = {
            // A tela completa do player será implementada posteriormente.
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

        onPlaylistRename = { newName ->
            selectedPlaylist.value?.let { current ->
                val updated = playlistRepository.renamePlaylist(
                    current.id,
                    newName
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

        onPlaylistCoverChange = { coverId ->
            selectedPlaylist.value?.let { current ->
                val updated = playlistRepository.updateCover(
                    current.id,
                    coverId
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
        onArtistBack = { artistSelection.close() },

        selectedAlbum = albumSelection.selectedAlbum,
        onCatalogAlbumClick = { album -> albumSelection.open(album) },
        onCatalogAlbumBack = { albumSelection.close() },

        defaultVolume = defaultVolume,
        reduceMotion = reduceMotion,
        onDefaultVolumeChange = onDefaultVolumeChange,
        onReduceMotionChange = onReduceMotionChange,

        modifier = modifier
    )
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
