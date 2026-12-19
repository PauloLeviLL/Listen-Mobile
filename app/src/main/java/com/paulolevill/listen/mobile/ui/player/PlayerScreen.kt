
package com.paulolevill.listen.mobile.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.Player
import com.paulolevill.listen.mobile.R
import com.paulolevill.listen.mobile.playback.PlaybackController
import com.paulolevill.listen.mobile.ui.home.HomeScreen
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationItemUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(
    lifecycleOwner: LifecycleOwner,
    modifier: Modifier = Modifier
) {
    val controllerState = remember {
        mutableStateOf<PlaybackController?>(null)
    }

    val connectionState = remember {
        mutableStateOf<ConnectionState>(ConnectionState.Disconnected)
    }

    val selectedNavigationItem = remember {
        mutableStateOf("home")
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
            id = "queue",
            label = "Na fila",
            icon = painterResource(R.drawable.ic_queue)
        ),
        BottomNavigationItemUi(
            id = "profile",
            label = "Perfil",
            icon = painterResource(R.drawable.ic_profile)
        )
    )

    HomeScreen(
        tracks = emptyList<RecommendedTrackUi>(),
        albums = emptyList<RecommendedAlbumUi>(),
        playerTitle = currentTitle,
        playerArtist = currentArtist,
        isPlaying = isPlaying,
        playerCover = null,
        playerProgress = playerProgress,
        navigationItems = navigationItems,
        selectedNavigationItem = selectedNavigationItem.value,
        onNavigationItemSelected = {
            selectedNavigationItem.value = it
        },
        onTrackClick = {},
        onAlbumClick = {},
        onQueueClick = {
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
        context = lifecycleOwner as android.content.Context,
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
