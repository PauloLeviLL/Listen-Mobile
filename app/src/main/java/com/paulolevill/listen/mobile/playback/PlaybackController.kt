
package com.paulolevill.listen.mobile.playback

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

@UnstableApi
class PlaybackController private constructor(
    private val mediaController: MediaController
) {

    val playbackState: MutableState<Int> =
        mutableStateOf(Player.STATE_IDLE)

    val isPlaying: MutableState<Boolean> =
        mutableStateOf(mediaController.isPlaying)

    val isConnected: MutableState<Boolean> =
        mutableStateOf(false)

    val currentTitle: MutableState<String> =
        mutableStateOf("Áudio de teste")

    val currentArtist: MutableState<String> =
        mutableStateOf("Listen")

    val currentPosition: MutableState<Long> =
        mutableStateOf(0L)

    val duration: MutableState<Long> =
        mutableStateOf(0L)

    private val playbackStateListener = object : Player.Listener {

        override fun onPlaybackStateChanged(state: Int) {
            playbackState.value = state
            updateProgress()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            this@PlaybackController.isPlaying.value = isPlaying
            updateProgress()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            currentTitle.value = mediaMetadata.title.toString()
            currentArtist.value = mediaMetadata.artist.toString()
        }

        override fun onMediaItemTransition(
            mediaItem: androidx.media3.common.MediaItem?,
            reason: Int
        ) {
            updateProgress()
        }
    }

    init {
        mediaController.addListener(playbackStateListener)
        isConnected.value = true
        updateProgress()
    }

    fun updateProgress() {
        currentPosition.value =
            mediaController.currentPosition.coerceAtLeast(0L)

        duration.value =
            mediaController.duration.takeIf { it > 0L } ?: 0L
    }

    fun play() {
        mediaController.play()
    }

    fun pause() {
        mediaController.pause()
    }

    fun togglePlayPause() {
        if (mediaController.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    fun setVolume(volume: Float) {
        mediaController.volume = volume.coerceIn(0f, 1f)
    }

    fun disconnect() {
        if (isConnected.value) {
            mediaController.removeListener(playbackStateListener)
            mediaController.release()
            isConnected.value = false
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: PlaybackController? = null

        @Volatile
        private var PENDING_FUTURE: ListenableFuture<MediaController>? = null

        private val PENDING_CALLBACKS =
            mutableMapOf<
                    LifecycleOwner,
                    Pair<(PlaybackController) -> Unit, (Throwable) -> Unit>
                    >()

        fun connect(
            context: Context,
            lifecycleOwner: LifecycleOwner,
            onConnected: (PlaybackController) -> Unit,
            onError: (Throwable) -> Unit
        ) {
            val currentInstance = INSTANCE

            if (currentInstance != null && currentInstance.isConnected.value) {
                onConnected(currentInstance)
                return
            }

            val existingFuture = PENDING_FUTURE

            if (existingFuture != null) {
                PENDING_CALLBACKS[lifecycleOwner] =
                    Pair(onConnected, onError)
                return
            }

            val token = SessionToken(
                context,
                ComponentName(
                    context,
                    "com.paulolevill.listen.mobile.playback.PlaybackService"
                )
            )

            val controllerFuture: ListenableFuture<MediaController> =
                MediaController.Builder(context, token).buildAsync()

            PENDING_FUTURE = controllerFuture

            var isLifecycleActive = true

            lifecycleOwner.lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onDestroy(owner: LifecycleOwner) {
                        isLifecycleActive = false
                        PENDING_CALLBACKS.remove(lifecycleOwner)
                        INSTANCE?.disconnect()
                        INSTANCE = null
                    }
                }
            )

            controllerFuture.addListener(
                Runnable {
                    val wasLifecycleActive = isLifecycleActive

                    try {
                        val controller = controllerFuture.get()

                        if (!wasLifecycleActive) {
                            try {
                                controller.release()
                            } catch (e: Exception) {
                                // Ignore release errors after lifecycle destruction.
                            }

                            PENDING_FUTURE = null
                            PENDING_CALLBACKS.remove(lifecycleOwner)
                            return@Runnable
                        }

                        val playbackController =
                            PlaybackController(controller)

                        INSTANCE = playbackController
                        PENDING_FUTURE = null

                        val callbackPairs =
                            PENDING_CALLBACKS.values.toMutableList()

                        PENDING_CALLBACKS.clear()

                        onConnected(playbackController)

                        for ((callback, _) in callbackPairs) {
                            callback(playbackController)
                        }
                    } catch (e: Exception) {
                        if (!wasLifecycleActive) {
                            PENDING_FUTURE = null
                            PENDING_CALLBACKS.remove(lifecycleOwner)
                            return@Runnable
                        }

                        PENDING_FUTURE = null

                        val callbackPairs =
                            PENDING_CALLBACKS.values.toMutableList()

                        PENDING_CALLBACKS.clear()

                        onError(e)

                        for ((_, errorCallback) in callbackPairs) {
                            errorCallback(e)
                        }
                    }
                },
                Dispatchers.Main.asExecutor()
            )
        }

        fun getInstance(): PlaybackController? = INSTANCE
    }
}
