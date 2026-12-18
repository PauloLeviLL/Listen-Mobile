package com.paulolevill.listen.mobile.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.Player
import com.paulolevill.listen.mobile.R
import com.paulolevill.listen.mobile.playback.PlaybackController

@Composable
fun PlayerScreen(
    lifecycleOwner: LifecycleOwner,
    modifier: Modifier = Modifier
) {
    val controllerState = remember { mutableStateOf<PlaybackController?>(null) }
    val connectionState = remember { mutableStateOf<ConnectionState>(ConnectionState.Disconnected) }

    DisposableEffect(lifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                if (connectionState.value == ConnectionState.Connecting) {
                    return
                }
                if (controllerState.value != null && controllerState.value!!.isConnected.value) {
                    return
                }
                connectToService(controllerState, connectionState, lifecycleOwner)
            }

            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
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
    val currentTitle = controller?.currentTitle?.value ?: "Áudio de teste"
    val currentArtist = controller?.currentArtist?.value ?: "Listen"
    val isPlaying = controller?.isPlaying?.value == true
    val isBuffering = controller?.playbackState?.value == Player.STATE_BUFFERING
    val isConnecting = connectionState.value == ConnectionState.Connecting

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = currentArtist,
            fontSize = 18.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
        )

        androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 8.dp))

        Text(
            text = currentTitle,
            fontSize = 32.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 32.dp))

        if (isBuffering || isConnecting) {
            CircularProgressIndicator(
                modifier = Modifier.size(64.dp),
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            IconButton(
                onClick = { controller?.togglePlayPause() },
                modifier = Modifier.size(80.dp),
                colors = androidx.compose.material3.IconButtonDefaults.iconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    painter = painterResource(
                        id = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    ),
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
        }

        androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 24.dp))

        Text(
            text = when {
                isConnecting -> "Conectando..."
                connectionState.value == ConnectionState.Error -> "Erro"
                isBuffering -> "Preparando..."
                isPlaying -> "Reproduzindo"
                else -> "Pausado"
            },
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )
    }
}

private fun connectToService(
    controllerState: androidx.compose.runtime.MutableState<PlaybackController?>,
    connectionState: androidx.compose.runtime.MutableState<ConnectionState>,
    lifecycleOwner: LifecycleOwner
) {
    if (controllerState.value != null && controllerState.value!!.isConnected.value) {
        return
    }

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
    Disconnected, Connecting, Connected, Error
}