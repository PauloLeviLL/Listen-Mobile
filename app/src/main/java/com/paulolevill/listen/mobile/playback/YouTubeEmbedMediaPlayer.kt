package com.paulolevill.listen.mobile.playback

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Snapshot da fila global usado pela sessão de mídia enquanto o YouTube Embed é o
 * player ativo. A navegação (próximo/anterior) continua pertencendo ao coordenador.
 */
internal data class YouTubeMediaQueueSnapshot(
    val items: List<PlaybackQueueItem>,
    val currentIndex: Int,
    val onPlayAt: (Int) -> Unit
)

/**
 * Adapta o player oficial do YouTube Embed (WebView/IFrame API) ao contrato
 * [Player] do Media3. Assim a [androidx.media3.session.MediaSession] consegue
 * publicar metadados, estado, seek e play/pause para notificação, tela de bloqueio
 * e controles Bluetooth sem extrair ou redirecionar nenhum stream do YouTube.
 */
@UnstableApi
class YouTubeEmbedMediaPlayer(
    private val scope: CoroutineScope,
    looper: Looper = Looper.getMainLooper()
) : SimpleBasePlayer(looper) {

    private val mainHandler = Handler(looper)
    private var adapter: YouTubeEmbedPlaybackAdapter? = null
    private var adapterJob: Job? = null
    private var playWhenReadyIntent = false
    private var volume = 1f
    private var released = false

    /** Fonte opcional da fila global para habilitar próximo/anterior na sessão. */
    internal var queueProvider: (() -> YouTubeMediaQueueSnapshot?)? = null

    @MainThread
    fun attachAdapter(nextAdapter: YouTubeEmbedPlaybackAdapter?) {
        if (released) return
        if (Looper.myLooper() != mainHandler.looper) {
            mainHandler.post { attachAdapter(nextAdapter) }
            return
        }
        adapterJob?.cancel()
        adapter = nextAdapter
        playWhenReadyIntent = false
        if (nextAdapter != null) {
            adapterJob = scope.launch {
                nextAdapter.state.collect { state ->
                    if (state.status in PLAY_INTENT_CLEAR_STATUSES) {
                        playWhenReadyIntent = false
                    }
                    invalidateState()
                }
            }
        }
        invalidateState()
    }

    fun refreshState() {
        if (Looper.myLooper() != mainHandler.looper) {
            mainHandler.post { if (!released) invalidateState() }
            return
        }
        if (!released) invalidateState()
    }

    override fun getState(): State {
        val playback = adapter?.state?.value
        val queue = queueProvider?.invoke()
        val queueItems = queue?.items.orEmpty()
        val queueIndex = queue?.currentIndex ?: PlaybackQueue.INDEX_NONE
        val currentQueueItem = queueItems.getOrNull(queueIndex)
        val adapterTrack = playback?.track

        val durationMs = playback?.durationMs?.takeIf { it > 0L }
            ?: currentQueueItem?.durationMs?.takeIf { it > 0L }
            ?: adapterTrack?.durationMs?.takeIf { it > 0L }
        val positionMs = (playback?.positionMs ?: 0L).coerceAtLeast(0L)

        val playlist = when {
            queueItems.isNotEmpty() -> queueItems.mapIndexed { index, item ->
                val itemDuration = if (index == queueIndex) {
                    durationMs
                } else {
                    item.durationMs?.takeIf { it > 0L }
                }
                val metadata = mediaMetadata(
                    title = item.title,
                    artist = item.artist,
                    album = item.album,
                    artworkUri = item.artworkUri,
                    durationMs = itemDuration
                )
                mediaItemData(
                    uid = item.itemId,
                    mediaId = item.mediaId,
                    metadata = metadata,
                    durationMs = itemDuration
                )
            }

            adapterTrack != null -> {
                val metadata = mediaMetadata(
                    title = adapterTrack.title,
                    artist = adapterTrack.artist,
                    album = adapterTrack.album,
                    artworkUri = adapterTrack.artworkUrl,
                    durationMs = durationMs
                )
                listOf(
                    mediaItemData(
                        uid = adapterTrack.mediaId,
                        mediaId = adapterTrack.mediaId,
                        metadata = metadata,
                        durationMs = durationMs
                    )
                )
            }

            else -> emptyList()
        }

        val stateBuilder = State.Builder()
            .setAvailableCommands(AVAILABLE_COMMANDS)
            .setPlayWhenReady(
                isPlayWhenReady(playback?.status),
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
            )
            .setPlaybackState(mapPlaybackState(playback?.status))
            .setIsLoading(isLoading(playback?.status))
            .setVolume(volume)
            .setRepeatMode(Player.REPEAT_MODE_OFF)
            .setShuffleModeEnabled(false)
            .setPlaylist(playlist)

        if (playlist.isNotEmpty()) {
            val resolvedIndex = when {
                queueItems.isNotEmpty() && queueIndex in queueItems.indices -> queueIndex
                else -> 0
            }
            stateBuilder
                .setCurrentMediaItemIndex(resolvedIndex)
                .setContentPositionMs(positionMs)
        }
        return stateBuilder.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        playWhenReadyIntent = playWhenReady
        val currentAdapter = adapter
        if (currentAdapter != null) {
            scope.launch {
                try {
                    if (playWhenReady) currentAdapter.play() else currentAdapter.pause()
                } catch (_: Exception) {
                    Unit
                }
            }
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        val currentAdapter = adapter ?: return Futures.immediateVoidFuture()
        scope.launch {
            try {
                currentAdapter.initialize()
            } catch (_: Exception) {
                Unit
            }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int
    ): ListenableFuture<*> {
        val queue = queueProvider?.invoke()
        if (queue != null && queue.items.isNotEmpty()) {
            if (mediaItemIndex in queue.items.indices && mediaItemIndex != queue.currentIndex) {
                queue.onPlayAt(mediaItemIndex)
                return Futures.immediateVoidFuture()
            }
            if (mediaItemIndex != queue.currentIndex) return Futures.immediateVoidFuture()
        }

        val currentAdapter = adapter ?: return Futures.immediateVoidFuture()
        val targetMs = positionMs.takeIf { it >= 0L } ?: 0L
        scope.launch {
            try {
                currentAdapter.seekTo(targetMs)
            } catch (_: Exception) {
                Unit
            }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        playWhenReadyIntent = false
        val currentAdapter = adapter
        if (currentAdapter != null) {
            scope.launch {
                try {
                    currentAdapter.pause()
                } catch (_: Exception) {
                    Unit
                }
            }
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetVolume(volume: Float): ListenableFuture<*> {
        this.volume = volume.coerceIn(0f, 1f)
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        released = true
        adapterJob?.cancel()
        adapterJob = null
        adapter = null
        return Futures.immediateVoidFuture()
    }

    private fun isPlayWhenReady(status: YouTubeEmbedPlaybackStatus?): Boolean =
        playWhenReadyIntent ||
            status == YouTubeEmbedPlaybackStatus.PLAYING ||
            status == YouTubeEmbedPlaybackStatus.BUFFERING

    private fun mapPlaybackState(status: YouTubeEmbedPlaybackStatus?): Int = when (status) {
        null,
        YouTubeEmbedPlaybackStatus.UNINITIALIZED,
        YouTubeEmbedPlaybackStatus.ERROR,
        YouTubeEmbedPlaybackStatus.UNAVAILABLE,
        YouTubeEmbedPlaybackStatus.EMBED_DISABLED,
        YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED -> Player.STATE_IDLE

        YouTubeEmbedPlaybackStatus.INITIALIZING,
        YouTubeEmbedPlaybackStatus.LOADING,
        YouTubeEmbedPlaybackStatus.BUFFERING -> Player.STATE_BUFFERING

        YouTubeEmbedPlaybackStatus.READY,
        YouTubeEmbedPlaybackStatus.PLAYING,
        YouTubeEmbedPlaybackStatus.PAUSED -> Player.STATE_READY

        YouTubeEmbedPlaybackStatus.ENDED -> Player.STATE_ENDED
    }

    private fun isLoading(status: YouTubeEmbedPlaybackStatus?): Boolean =
        status == YouTubeEmbedPlaybackStatus.INITIALIZING ||
            status == YouTubeEmbedPlaybackStatus.LOADING ||
            status == YouTubeEmbedPlaybackStatus.BUFFERING

    private fun mediaMetadata(
        title: String?,
        artist: String?,
        album: String?,
        artworkUri: String?,
        durationMs: Long?
    ): MediaMetadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(album)
        .setArtworkUri(
            artworkUri?.trim()?.takeIf { it.isNotEmpty() }?.let(Uri::parse)
        )
        .setDurationMs(durationMs?.takeIf { it > 0L })
        .build()

    private fun mediaItemData(
        uid: Any,
        mediaId: String,
        metadata: MediaMetadata,
        durationMs: Long?
    ): MediaItemData {
        val mediaItem = MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
        val durationUs = durationMs?.takeIf { it > 0L }?.times(1_000L) ?: C.TIME_UNSET
        return MediaItemData.Builder(uid)
            .setMediaItem(mediaItem)
            .setMediaMetadata(metadata)
            .setDurationUs(durationUs)
            .setIsSeekable(durationUs != C.TIME_UNSET)
            .setIsDynamic(false)
            .build()
    }

    private companion object {
        val AVAILABLE_COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAllReadOnlyCommands()
            .add(Player.COMMAND_PLAY_PAUSE)
            .add(Player.COMMAND_PREPARE)
            .add(Player.COMMAND_STOP)
            .add(Player.COMMAND_RELEASE)
            .add(Player.COMMAND_SEEK_TO_DEFAULT_POSITION)
            .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_BACK)
            .add(Player.COMMAND_SEEK_FORWARD)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SET_VOLUME)
            .build()

        val PLAY_INTENT_CLEAR_STATUSES = setOf(
            YouTubeEmbedPlaybackStatus.PAUSED,
            YouTubeEmbedPlaybackStatus.ENDED,
            YouTubeEmbedPlaybackStatus.ERROR,
            YouTubeEmbedPlaybackStatus.UNAVAILABLE,
            YouTubeEmbedPlaybackStatus.EMBED_DISABLED,
            YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED
        )
    }
}
