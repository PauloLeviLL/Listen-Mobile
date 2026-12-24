
package com.paulolevill.listen.mobile.playback

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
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

    val currentAlbum: MutableState<String> =
        mutableStateOf("")

    val currentArtworkUri: MutableState<String?> =
        mutableStateOf(null)

    /** Código estável do Media3; não publica a mensagem bruta que pode conter uma URL. */
    val playbackErrorCode: MutableState<Int?> =
        mutableStateOf(null)

    val currentPosition: MutableState<Long> =
        mutableStateOf(0L)

    val duration: MutableState<Long> =
        mutableStateOf(0L)

    /** Revisão para notificar leitores; os itens continuam sendo consultados da timeline. */
    val queueRevision = mutableIntStateOf(0)

    val currentQueueIndex = mutableIntStateOf(C.INDEX_UNSET)

    val queueItemCount = mutableIntStateOf(0)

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
            updateMetadata(mediaMetadata)
        }

        override fun onMediaItemTransition(
            mediaItem: androidx.media3.common.MediaItem?,
            reason: Int
        ) {
            playbackErrorCode.value = null
            updateCurrentQueueIndex()
            updateMetadata(mediaController.mediaMetadata)
            updateProgress()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            publishQueueChange()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            updateCurrentQueueIndex()
        }

        override fun onPlayerError(error: PlaybackException) {
            playbackErrorCode.value = error.errorCode
            playbackState.value = mediaController.playbackState
            updateProgress()
        }
    }

    init {
        mediaController.addListener(playbackStateListener)
        isConnected.value = true
        updateMetadata(mediaController.mediaMetadata)
        playbackState.value = mediaController.playbackState
        publishQueueChange()
        updateProgress()
    }

    private fun publishQueueChange() {
        if (!isConnected.value) return
        queueItemCount.intValue = mediaController.mediaItemCount
        updateCurrentQueueIndex()
        queueRevision.intValue += 1
    }

    private fun updateCurrentQueueIndex() {
        currentQueueIndex.intValue = if (isConnected.value) {
            mediaController.currentMediaItemIndex
        } else {
            C.INDEX_UNSET
        }
    }

    private fun updateMetadata(metadata: MediaMetadata) {
        currentTitle.value = metadata.title?.toString().orEmpty()
        currentArtist.value = metadata.artist?.toString().orEmpty()
        currentAlbum.value = metadata.albumTitle?.toString().orEmpty()
        currentArtworkUri.value = metadata.artworkUri?.toString()
    }

    fun updateProgress() {
        currentPosition.value =
            mediaController.currentPosition.coerceAtLeast(0L)

        duration.value =
            mediaController.duration.takeIf { it > 0L } ?: 0L
    }

    /** Delegates a seek to the MediaController when the current duration is known. */
    fun seekTo(positionMs: Long): Boolean {
        if (!isConnected.value) return false
        val currentDuration = mediaController.duration
        if (currentDuration <= 0L || positionMs !in 0L..currentDuration) return false
        mediaController.seekTo(positionMs)
        updateProgress()
        return true
    }

    fun play() {
        mediaController.play()
    }

    /** Prepara um item; a reprodução continua dependendo de uma chamada explícita a [play]. */
    internal fun prepare(item: PlaybackMediaItem) {
        val mediaItem = item.toMedia3Item()
        playbackErrorCode.value = null
        mediaController.pause()
        mediaController.setMediaItem(mediaItem)
        mediaController.prepare()
        publishQueueChange()
    }

    /** Substitui a timeline. Uma fila vazia a limpa; nenhum item inicia sozinho. */
    fun setQueue(items: List<PlaybackMediaItem>, startIndex: Int = 0): Boolean {
        if (!isConnected.value) return false
        if (items.isEmpty()) {
            if (startIndex != 0) return false
            playbackErrorCode.value = null
            mediaController.pause()
            mediaController.clearMediaItems()
            publishQueueChange()
            return true
        }
        if (startIndex !in items.indices) return false

        val mediaItems = try {
            items.map(PlaybackMediaItem::toMedia3Item)
        } catch (_: IllegalArgumentException) {
            return false
        }

        playbackErrorCode.value = null
        mediaController.pause()
        mediaController.setMediaItems(mediaItems, startIndex, C.TIME_UNSET)
        mediaController.prepare()
        publishQueueChange()
        return true
    }

    /** Acrescenta um item ao final; ao preencher uma fila vazia, prepara sem autoplay. */
    fun addToQueue(item: PlaybackMediaItem): Boolean {
        if (!isConnected.value) return false
        val mediaItem = try {
            item.toMedia3Item()
        } catch (_: IllegalArgumentException) {
            return false
        }

        val wasEmpty = mediaController.mediaItemCount == 0
        if (wasEmpty) mediaController.pause()
        mediaController.addMediaItem(mediaItem)
        if (wasEmpty) mediaController.prepare()
        publishQueueChange()
        return true
    }

    /** Seleciona e toca o item indicado. Índices inválidos não alteram a sessão. */
    fun playAt(index: Int): Boolean {
        if (!isConnected.value || index !in 0 until mediaController.mediaItemCount) return false
        mediaController.seekToDefaultPosition(index)
        mediaController.play()
        updateCurrentQueueIndex()
        return true
    }

    /** Avança uma posição; retorna false quando não há próxima faixa. */
    fun skipToNext(): Boolean {
        if (!isConnected.value) return false
        val index = mediaController.currentMediaItemIndex
        if (index == C.INDEX_UNSET || index >= mediaController.mediaItemCount - 1) return false
        mediaController.seekToNextMediaItem()
        updateCurrentQueueIndex()
        return true
    }

    /** Volta uma posição; retorna false quando não há faixa anterior. */
    fun skipToPrevious(): Boolean {
        if (!isConnected.value) return false
        val index = mediaController.currentMediaItemIndex
        if (index <= 0) return false
        mediaController.seekToPreviousMediaItem()
        updateCurrentQueueIndex()
        return true
    }

    /** Snapshot efêmero derivado da timeline atual; não é armazenado no controller. */
    fun queueItems(): List<MediaItem> {
        if (!isConnected.value) return emptyList()
        return List(mediaController.mediaItemCount) { index ->
            mediaController.getMediaItemAt(index)
        }
    }

    fun currentQueueItem(): MediaItem? =
        if (isConnected.value) mediaController.currentMediaItem else null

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
            queueItemCount.intValue = 0
            currentQueueIndex.intValue = C.INDEX_UNSET
            queueRevision.intValue += 1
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
