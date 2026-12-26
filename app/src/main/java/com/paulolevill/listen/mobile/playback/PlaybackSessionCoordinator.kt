package com.paulolevill.listen.mobile.playback

import androidx.media3.common.Player
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ActivePlaybackModality {
    NONE,
    MEDIA3,
    YOUTUBE_EMBED
}

enum class PlaybackStatus {
    IDLE,
    LOADING,
    READY,
    PLAYING,
    PAUSED,
    BUFFERING,
    ENDED,
    ERROR,
    UNAVAILABLE
}

data class PlaybackSessionUiState(
    val modality: ActivePlaybackModality = ActivePlaybackModality.NONE,
    val activeYouTubeTrack: YouTubeEmbedTrack? = null,
    val fullPlayerVisible: Boolean = false,
    val queue: List<PlaybackQueueItem> = emptyList(),
    val currentIndex: Int = PlaybackQueue.INDEX_NONE,
    val currentItem: PlaybackQueueItem? = null,
    val playbackStatus: PlaybackStatus = PlaybackStatus.IDLE,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val errorMessage: String? = null,
    val playbackSessionToken: Long = 0L
)

private val YOUTUBE_TERMINAL_STATUSES = setOf(
    YouTubeEmbedPlaybackStatus.ENDED,
    YouTubeEmbedPlaybackStatus.ERROR,
    YouTubeEmbedPlaybackStatus.UNAVAILABLE,
    YouTubeEmbedPlaybackStatus.EMBED_DISABLED,
    YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED
)

/**
 * Coordena a fila global do Listen e encaminha cada item ao mecanismo correto:
 * Media3 (ExoPlayer) para LOCAL/LICENSED_STREAM e o adaptador independente de
 * YouTube Embed para YOUTUBE_EMBED.
 *
 * A ordem global pertence exclusivamente à [PlaybackQueue]; a timeline Media3
 * recebe apenas o item Media3 atual.
 */
class PlaybackSessionCoordinator(
    private val catalogCoordinator: CatalogPlaybackCoordinator,
    private val scope: CoroutineScope,
    private val createYouTubeAdapter: () -> YouTubeEmbedPlaybackAdapter,
    private val enqueueAndPlayMedia3: (PlaybackMediaItem) -> Boolean,
    private val stopMedia3: () -> Unit,
    private val onUnavailable: (String) -> Unit = {},
    private val onFailure: (CatalogPlaybackResult.FailureKind) -> Unit = {},
    private val playMedia3: () -> Unit = {},
    private val pauseMedia3: () -> Unit = {},
    private val seekMedia3: (Long) -> Boolean = { false },
    private val onYouTubeAdapterChanged: (YouTubeEmbedPlaybackAdapter?) -> Unit = {},
    private val onQueueChanged: (List<PlaybackQueueItem>, Int) -> Unit = { _, _ -> }
) {
    private val mutableUiState = MutableStateFlow(PlaybackSessionUiState())
    val uiState: StateFlow<PlaybackSessionUiState> = mutableUiState.asStateFlow()

    private val mutableYouTubeAdapter = MutableStateFlow<YouTubeEmbedPlaybackAdapter?>(null)
    val youTubeAdapter: StateFlow<YouTubeEmbedPlaybackAdapter?> = mutableYouTubeAdapter.asStateFlow()

    private val queue = PlaybackQueue()
    private val observerScope = CoroutineScope(scope.coroutineContext + SupervisorJob())

    private var selectionGeneration = 0L
    private var playbackSequence = 0L
    private var activeSelectionJob: Job? = null
    private var activeYouTubeLoadJob: Job? = null
    private var youTubeObserverJob: Job? = null
    private var lastYouTubeEndedToken = -1L
    private var lastMedia3EndedToken = -1L
    private var youTubeEndedArmed = false
    private var media3EndedArmed = false
    private var youTubePlayIntent: Boolean? = null
    private var youTubeAwaitingPlayConfirmation = false
    private var youTubeLastDispatchedPlay: Boolean? = null
    private var youTubeLastCommandToken = -1L

    fun selectCatalogTrack(track: YouTubeCatalogTrack) {
        val generation = ++selectionGeneration
        activeSelectionJob?.cancel()
        activeSelectionJob = scope.launch {
            var resolvedMedia3: PlaybackMediaItem? = null
            val result = try {
                catalogCoordinator.select(track) { item ->
                    if (generation != selectionGeneration) return@select false
                    resolvedMedia3 = item
                    true
                }
            } catch (e: CancellationException) {
                throw e
            }

            if (generation != selectionGeneration) return@launch

            when (result) {
                is CatalogPlaybackResult.Started -> {
                    val mediaItem = resolvedMedia3
                    val queueItem = mediaItem?.let {
                        try {
                            PlaybackQueueItem.Media3(it)
                        } catch (_: IllegalArgumentException) {
                            null
                        }
                    }
                    if (queueItem == null) {
                        onFailure(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE)
                        return@launch
                    }
                    if (!queue.replace(listOf(queueItem), 0)) {
                        onFailure(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE)
                        return@launch
                    }
                    if (!startQueueItem(0)) {
                        onFailure(CatalogPlaybackResult.FailureKind.SESSION_UNAVAILABLE)
                    }
                }

                is CatalogPlaybackResult.EmbedOnly -> {
                    val queueItem = try {
                        PlaybackQueueItem.YouTube(result.track)
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                    if (queueItem == null) {
                        onFailure(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE)
                        return@launch
                    }
                    if (!queue.replace(listOf(queueItem), 0)) {
                        onFailure(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE)
                        return@launch
                    }
                    if (!startQueueItem(0)) {
                        onFailure(CatalogPlaybackResult.FailureKind.SESSION_UNAVAILABLE)
                    }
                }

                is CatalogPlaybackResult.Unavailable -> onUnavailable(result.reason)
                is CatalogPlaybackResult.Failed -> onFailure(result.kind)
                CatalogPlaybackResult.Superseded -> Unit
            }
        }
    }

    /** Substitui a fila global e inicia o item selecionado. Fila vazia limpa a reprodução. */
    fun setQueue(items: List<PlaybackQueueItem>, startIndex: Int = 0): Boolean {
        cancelPendingCatalogSelection()
        if (!queue.replace(items, startIndex)) return false
        if (queue.items.isEmpty()) {
            stopAllPlaybackAndReset(clearFullPlayer = false)
            return true
        }
        return startQueueItem(queue.currentIndex)
    }

    fun playAt(index: Int): Boolean {
        if (index !in queue.items.indices) return false
        cancelPendingCatalogSelection()
        return startQueueItem(index)
    }

    fun skipToNext(): Boolean {
        val next = queue.currentIndex + 1
        if (queue.currentIndex == PlaybackQueue.INDEX_NONE || next !in queue.items.indices) return false
        cancelPendingCatalogSelection()
        return startQueueItem(next)
    }

    fun skipToPrevious(): Boolean {
        val current = queue.currentIndex
        if (current <= 0 || current !in queue.items.indices) return false
        cancelPendingCatalogSelection()
        return startQueueItem(current - 1)
    }

    fun insert(index: Int, item: PlaybackQueueItem): Boolean {
        cancelPendingCatalogSelection()
        if (!queue.insert(index, item)) return false
        publishQueueState()
        return true
    }

    fun addToQueue(item: PlaybackQueueItem): Boolean = insert(queue.size, item)

    fun onHostForeground() {
        (mutableYouTubeAdapter.value as? WebViewYouTubeEmbedPlaybackAdapter)?.onHostForeground()
    }

    fun onHostBackground() {
        (mutableYouTubeAdapter.value as? WebViewYouTubeEmbedPlaybackAdapter)?.onHostBackground()
    }

    fun removeAt(index: Int): Boolean {
        cancelPendingCatalogSelection()
        val removal = queue.removeAt(index) ?: return false
        if (queue.items.isEmpty()) {
            stopAllPlaybackAndReset(clearFullPlayer = false)
            return true
        }
        if (removal.wasCurrent) {
            startQueueItem(queue.currentIndex)
        } else {
            publishQueueState()
        }
        return true
    }

    fun removeItem(itemId: String): Boolean {
        val index = queue.indexOfItemId(itemId)
        if (index < 0) return false
        return removeAt(index)
    }

    fun clearQueue() {
        cancelPendingCatalogSelection()
        queue.clear()
        stopAllPlaybackAndReset(clearFullPlayer = true)
    }

    fun queueItems(): List<PlaybackQueueItem> = queue.items

    fun currentItem(): PlaybackQueueItem? = queue.currentItem

    /** Chamado pela interface para alimentar o estado real observado do Media3. */
    fun updateMedia3Playback(
        mediaId: String,
        playbackState: Int,
        isPlaying: Boolean,
        errorCode: Int? = null,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        playbackSessionToken: Long? = null
    ) {
        val current = mutableUiState.value
        if (current.modality != ActivePlaybackModality.MEDIA3) return
        if (playbackSessionToken != null && current.playbackSessionToken != playbackSessionToken) return
        val currentItem = current.currentItem as? PlaybackQueueItem.Media3 ?: return
        if (currentItem.mediaId != mediaId) return
        if (queue.currentItem?.itemId != currentItem.itemId) return

        val effectivePosition = positionMs.takeIf { it >= 0L } ?: current.positionMs
        val effectiveDuration = durationMs.takeIf { it > 0L }
            ?: currentItem.durationMs?.takeIf { it > 0L }
            ?: current.durationMs

        if (errorCode != null) {
            mutableUiState.value = current.copy(
                playbackStatus = PlaybackStatus.ERROR,
                isPlaying = false,
                isLoading = false,
                positionMs = effectivePosition,
                durationMs = effectiveDuration,
                errorMessage = "Não foi possível reproduzir esta faixa"
            )
            return
        }

        if (playbackState == Player.STATE_ENDED) {
            // Ignora um STATE_ENDED pertencente à faixa anterior antes de o novo
            // item Media3 produzir seus próprios eventos reais.
            if (!media3EndedArmed) return
            mutableUiState.value = current.copy(
                playbackStatus = PlaybackStatus.ENDED,
                isPlaying = false,
                isLoading = false,
                positionMs = effectivePosition,
                durationMs = effectiveDuration,
                errorMessage = null
            )
            val token = current.playbackSessionToken
            if (lastMedia3EndedToken != token) {
                lastMedia3EndedToken = token
                advanceAfterEnd()
            }
            return
        }
        media3EndedArmed = true

        val status = when (playbackState) {
            Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
            Player.STATE_READY -> when {
                isPlaying -> PlaybackStatus.PLAYING
                current.playbackStatus == PlaybackStatus.PLAYING ||
                    current.playbackStatus == PlaybackStatus.PAUSED -> PlaybackStatus.PAUSED
                else -> PlaybackStatus.READY
            }
            Player.STATE_ENDED -> PlaybackStatus.ENDED
            else -> if (isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.IDLE
        }

        mutableUiState.value = current.copy(
            playbackStatus = status,
            isPlaying = isPlaying,
            isLoading = playbackState == Player.STATE_BUFFERING,
            positionMs = effectivePosition,
            durationMs = effectiveDuration,
            errorMessage = null
        )
    }

    fun play() {
        val state = mutableUiState.value
        when (state.modality) {
            ActivePlaybackModality.MEDIA3 -> playMedia3()
            ActivePlaybackModality.YOUTUBE_EMBED -> {
                val item = state.currentItem as? PlaybackQueueItem.YouTube ?: return
                val adapter = mutableYouTubeAdapter.value ?: return
                requestYouTubePlayWhenReady(
                    adapter = adapter,
                    token = state.playbackSessionToken,
                    itemId = item.itemId,
                    playWhenReady = true
                )
            }
            ActivePlaybackModality.NONE -> Unit
        }
    }

    fun pause() {
        val state = mutableUiState.value
        when (state.modality) {
            ActivePlaybackModality.MEDIA3 -> pauseMedia3()
            ActivePlaybackModality.YOUTUBE_EMBED -> {
                val item = state.currentItem as? PlaybackQueueItem.YouTube ?: return
                val adapter = mutableYouTubeAdapter.value ?: return
                requestYouTubePlayWhenReady(
                    adapter = adapter,
                    token = state.playbackSessionToken,
                    itemId = item.itemId,
                    playWhenReady = false
                )
            }
            ActivePlaybackModality.NONE -> Unit
        }
    }

    fun togglePlayPause() {
        val state = mutableUiState.value
        if (state.modality == ActivePlaybackModality.YOUTUBE_EMBED) {
            val item = state.currentItem as? PlaybackQueueItem.YouTube ?: return
            val adapter = mutableYouTubeAdapter.value ?: return
            // Usa a intenção da sessão, não o último estado observado do iframe,
            // para que toques durante inicialização/buffering não se percam nem
            // repitam o mesmo comando.
            val currentIntent = youTubePlayIntent ?: state.isPlaying
            requestYouTubePlayWhenReady(
                adapter = adapter,
                token = state.playbackSessionToken,
                itemId = item.itemId,
                playWhenReady = !currentIntent
            )
            return
        }
        if (state.isPlaying) pause() else play()
    }

    fun seekTo(positionMs: Long): Boolean {
        if (positionMs < 0L) return false
        val state = mutableUiState.value
        return when (state.modality) {
            ActivePlaybackModality.MEDIA3 ->
                if (state.currentItem is PlaybackQueueItem.Media3) seekMedia3(positionMs) else false
            ActivePlaybackModality.YOUTUBE_EMBED -> {
                if (state.currentItem !is PlaybackQueueItem.YouTube) return false
                val adapter = mutableYouTubeAdapter.value ?: return false
                val token = state.playbackSessionToken
                scope.launch {
                    if (mutableUiState.value.playbackSessionToken != token) return@launch
                    try {
                        adapter.seekTo(positionMs)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Unit
                    }
                }
                true
            }
            ActivePlaybackModality.NONE -> false
        }
    }

    /** Chamado antes de retomar ou iniciar reprodução Media3 fora da seleção de catálogo. */
    fun prepareForMedia3Playback() {
        cancelPendingCatalogSelection()
        playbackSequence += 1L
        youTubeEndedArmed = false
        media3EndedArmed = false
        resetYouTubeControlState(playWhenReady = false)
        releaseYouTubeInternal()
        queue.clear()
        publishBridgeQueue()
        mutableUiState.value = PlaybackSessionUiState(
            modality = ActivePlaybackModality.MEDIA3,
            activeYouTubeTrack = null,
            fullPlayerVisible = mutableUiState.value.fullPlayerVisible,
            playbackSessionToken = playbackSequence
        )
    }

    fun openFullPlayer() {
        mutableUiState.value = mutableUiState.value.copy(fullPlayerVisible = true)
    }

    fun closeFullPlayer() {
        mutableUiState.value = mutableUiState.value.copy(fullPlayerVisible = false)
    }

    fun endYouTubeSession() {
        cancelPendingCatalogSelection()
        queue.clear()
        stopAllPlaybackAndReset(clearFullPlayer = true)
    }

    fun release() {
        cancelPendingCatalogSelection()
        queue.clear()
        stopAllPlaybackAndReset(clearFullPlayer = true)
        observerScope.cancel()
    }

    private fun startQueueItem(index: Int): Boolean {
        if (index !in queue.items.indices) return false
        if (!queue.select(index)) return false
        publishBridgeQueue()

        val item = queue.items[index]
        val token = ++playbackSequence
        val previousState = mutableUiState.value
        val previousModality = previousState.modality
        youTubeEndedArmed = false
        media3EndedArmed = false
        cancelYouTubeWork()

        return when (item) {
            is PlaybackQueueItem.Media3 -> {
                resetYouTubeControlState(playWhenReady = false)
                releaseYouTubeInternal()
                val started = try {
                    enqueueAndPlayMedia3(item.media)
                } catch (_: IllegalStateException) {
                    false
                }
                mutableUiState.value = PlaybackSessionUiState(
                    modality = if (started) ActivePlaybackModality.MEDIA3 else ActivePlaybackModality.NONE,
                    activeYouTubeTrack = null,
                    fullPlayerVisible = previousState.fullPlayerVisible,
                    queue = queue.items,
                    currentIndex = queue.currentIndex,
                    currentItem = item,
                    playbackStatus = if (started) PlaybackStatus.LOADING else PlaybackStatus.ERROR,
                    isPlaying = false,
                    isLoading = started,
                    positionMs = if (started) 0L else null,
                    durationMs = item.durationMs?.takeIf { it > 0L },
                    errorMessage = if (started) null else "Sessão de reprodução indisponível",
                    playbackSessionToken = token
                )
                started
            }

            is PlaybackQueueItem.YouTube -> {
                resetYouTubeControlState(playWhenReady = null)
                if (previousModality != ActivePlaybackModality.YOUTUBE_EMBED) {
                    releaseYouTubeInternal()
                    // Troca do Media3 (ou sessão ociosa) para o embed: limpa o ExoPlayer
                    // enquanto ele ainda é o player ativo da sessão, antes de ativar o YouTube.
                    stopMedia3()
                }
                val adapter = mutableYouTubeAdapter.value ?: createYouTubeAdapter().also {
                    mutableYouTubeAdapter.value = it
                }
                adapter.invalidatePendingCommands()
                onYouTubeAdapterChanged(adapter)
                val track = item.track
                mutableUiState.value = PlaybackSessionUiState(
                    modality = ActivePlaybackModality.YOUTUBE_EMBED,
                    activeYouTubeTrack = track,
                    fullPlayerVisible = true,
                    queue = queue.items,
                    currentIndex = queue.currentIndex,
                    currentItem = item,
                    playbackStatus = PlaybackStatus.LOADING,
                    isPlaying = false,
                    isLoading = true,
                    positionMs = 0L,
                    durationMs = track.durationMs?.takeIf { it > 0L },
                    errorMessage = null,
                    playbackSessionToken = token
                )
                observeYouTube(token, item.itemId, adapter)
                activeYouTubeLoadJob = scope.launch {
                    if (mutableUiState.value.playbackSessionToken != token) return@launch
                    try {
                        adapter.loadTrack(track)
                        if (mutableUiState.value.playbackSessionToken == token &&
                            mutableUiState.value.currentItem?.itemId == item.itemId
                        ) {
                            requestYouTubePlayWhenReady(
                                adapter = adapter,
                                token = token,
                                itemId = item.itemId,
                                playWhenReady = youTubePlayIntent ?: true
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        updateYouTubeError(token, item.itemId, "Não foi possível reproduzir este vídeo")
                    }
                }
                true
            }
        }
    }

    private fun resetYouTubeControlState(playWhenReady: Boolean?) {
        youTubePlayIntent = playWhenReady
        youTubeAwaitingPlayConfirmation = false
        youTubeLastDispatchedPlay = null
        youTubeLastCommandToken = -1L
    }

    private fun requestYouTubePlayWhenReady(
        adapter: YouTubeEmbedPlaybackAdapter,
        token: Long,
        itemId: String,
        playWhenReady: Boolean
    ) {
        val current = mutableUiState.value
        if (current.playbackSessionToken != token || current.currentItem?.itemId != itemId) return
        youTubePlayIntent = playWhenReady
        if (youTubeLastDispatchedPlay == playWhenReady && youTubeLastCommandToken == token) return
        youTubeLastDispatchedPlay = playWhenReady
        youTubeLastCommandToken = token
        youTubeAwaitingPlayConfirmation = true
        scope.launch {
            val state = mutableUiState.value
            if (state.playbackSessionToken != token || state.currentItem?.itemId != itemId) return@launch
            try {
                if (playWhenReady) adapter.play() else adapter.pause()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (youTubeLastCommandToken == token &&
                    youTubeLastDispatchedPlay == playWhenReady
                ) {
                    youTubeLastDispatchedPlay = null
                    youTubeAwaitingPlayConfirmation = false
                }
            }
        }
    }

    private fun syncYouTubePlayIntentWithState(state: YouTubeEmbedPlaybackState) {
        val observedPlayWhenReady = when (state.status) {
            YouTubeEmbedPlaybackStatus.PLAYING,
            YouTubeEmbedPlaybackStatus.BUFFERING -> true

            YouTubeEmbedPlaybackStatus.PAUSED -> false
            else -> null
        }
        if (state.status in YOUTUBE_TERMINAL_STATUSES) {
            youTubePlayIntent = false
            youTubeAwaitingPlayConfirmation = false
            youTubeLastDispatchedPlay = null
            return
        }
        if (observedPlayWhenReady == null) return
        val intent = youTubePlayIntent
        if (intent == null) {
            youTubePlayIntent = observedPlayWhenReady
            return
        }
        if (youTubeAwaitingPlayConfirmation) {
            if (observedPlayWhenReady == intent) {
                youTubeAwaitingPlayConfirmation = false
            } else if (!observedPlayWhenReady && intent) {
                // O iframe confirmou pausa enquanto um play ainda era esperado:
                // o estado real prevalece para não manter intenção presa em play.
                youTubePlayIntent = false
                youTubeAwaitingPlayConfirmation = false
                youTubeLastDispatchedPlay = null
            }
            return
        }
        if (observedPlayWhenReady != intent) {
            // Mudança feita pelo próprio iframe ou pela MediaSession sem passar
            // pelo toggle local: adota o estado real e libera novo comando.
            youTubePlayIntent = observedPlayWhenReady
            youTubeLastDispatchedPlay = null
        }
    }

    private fun observeYouTube(
        token: Long,
        itemId: String,
        adapter: YouTubeEmbedPlaybackAdapter
    ) {
        youTubeObserverJob?.cancel()
        youTubeObserverJob = observerScope.launch {
            adapter.state.collect { state ->
                handleYouTubeState(token, itemId, state)
            }
        }
    }

    private fun handleYouTubeState(
        token: Long,
        itemId: String,
        state: YouTubeEmbedPlaybackState
    ) {
        val current = mutableUiState.value
        if (current.playbackSessionToken != token) return
        val currentItem = current.currentItem as? PlaybackQueueItem.YouTube ?: return
        if (currentItem.itemId != itemId) return

        val stateTrack = state.track
        if (stateTrack != null && stateTrack.mediaId != currentItem.mediaId) return
        if (stateTrack == null && state.status == YouTubeEmbedPlaybackStatus.UNINITIALIZED) return

        syncYouTubePlayIntentWithState(state)

        val effectivePosition = state.positionMs.takeIf { it >= 0L } ?: current.positionMs
        val effectiveDuration = state.durationMs?.takeIf { it > 0L }
            ?: currentItem.durationMs?.takeIf { it > 0L }
            ?: current.durationMs

        when (state.status) {
            YouTubeEmbedPlaybackStatus.INITIALIZING,
            YouTubeEmbedPlaybackStatus.LOADING,
            YouTubeEmbedPlaybackStatus.READY,
            YouTubeEmbedPlaybackStatus.PLAYING,
            YouTubeEmbedPlaybackStatus.PAUSED,
            YouTubeEmbedPlaybackStatus.BUFFERING -> youTubeEndedArmed = true
            YouTubeEmbedPlaybackStatus.ENDED -> if (!youTubeEndedArmed) return
            else -> Unit
        }

        when (state.status) {
            YouTubeEmbedPlaybackStatus.UNINITIALIZED -> Unit
            YouTubeEmbedPlaybackStatus.INITIALIZING,
            YouTubeEmbedPlaybackStatus.LOADING -> {
                mutableUiState.value = current.copy(
                    playbackStatus = PlaybackStatus.LOADING,
                    isPlaying = false,
                    isLoading = true,
                    positionMs = effectivePosition,
                    durationMs = effectiveDuration,
                    errorMessage = null
                )
            }
            YouTubeEmbedPlaybackStatus.READY -> {
                mutableUiState.value = current.copy(
                    playbackStatus = PlaybackStatus.READY,
                    isPlaying = false,
                    isLoading = false,
                    positionMs = effectivePosition,
                    durationMs = effectiveDuration,
                    errorMessage = null
                )
            }
            YouTubeEmbedPlaybackStatus.PLAYING -> {
                mutableUiState.value = current.copy(
                    playbackStatus = PlaybackStatus.PLAYING,
                    isPlaying = true,
                    isLoading = false,
                    positionMs = effectivePosition,
                    durationMs = effectiveDuration,
                    errorMessage = null
                )
            }
            YouTubeEmbedPlaybackStatus.PAUSED -> {
                mutableUiState.value = current.copy(
                    playbackStatus = PlaybackStatus.PAUSED,
                    isPlaying = false,
                    isLoading = false,
                    positionMs = effectivePosition,
                    durationMs = effectiveDuration,
                    errorMessage = null
                )
            }
            YouTubeEmbedPlaybackStatus.BUFFERING -> {
                mutableUiState.value = current.copy(
                    playbackStatus = PlaybackStatus.BUFFERING,
                    isPlaying = false,
                    isLoading = true,
                    positionMs = effectivePosition,
                    durationMs = effectiveDuration,
                    errorMessage = null
                )
            }
            YouTubeEmbedPlaybackStatus.ENDED -> {
                mutableUiState.value = current.copy(
                    playbackStatus = PlaybackStatus.ENDED,
                    isPlaying = false,
                    isLoading = false,
                    positionMs = effectivePosition,
                    durationMs = effectiveDuration,
                    errorMessage = null
                )
                if (lastYouTubeEndedToken != token) {
                    lastYouTubeEndedToken = token
                    advanceAfterEnd()
                }
            }
            YouTubeEmbedPlaybackStatus.UNAVAILABLE,
            YouTubeEmbedPlaybackStatus.EMBED_DISABLED,
            YouTubeEmbedPlaybackStatus.ERROR,
            YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED -> {
                mutableUiState.value = current.copy(
                    playbackStatus = if (state.status == YouTubeEmbedPlaybackStatus.UNAVAILABLE) {
                        PlaybackStatus.UNAVAILABLE
                    } else {
                        PlaybackStatus.ERROR
                    },
                    isPlaying = false,
                    isLoading = false,
                    positionMs = effectivePosition,
                    durationMs = effectiveDuration,
                    errorMessage = youtubeErrorMessage(state)
                )
            }
        }
    }

    private fun youtubeErrorMessage(state: YouTubeEmbedPlaybackState): String = when (state.status) {
        YouTubeEmbedPlaybackStatus.UNAVAILABLE -> "Vídeo indisponível"
        YouTubeEmbedPlaybackStatus.EMBED_DISABLED -> "Este vídeo não permite reprodução incorporada"
        YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED ->
            "Reprodução automática bloqueada. Toque no player para iniciar"
        else -> when (state.error?.kind) {
            YouTubeEmbedPlaybackErrorKind.VIDEO_UNAVAILABLE -> "Vídeo indisponível"
            YouTubeEmbedPlaybackErrorKind.EMBED_DISABLED ->
                "Este vídeo não permite reprodução incorporada"
            YouTubeEmbedPlaybackErrorKind.PROGRAMMATIC_PLAYBACK_BLOCKED ->
                "Reprodução automática bloqueada. Toque no player para iniciar"
            YouTubeEmbedPlaybackErrorKind.NETWORK_UNAVAILABLE ->
                "Sem conexão para carregar o player do YouTube"
            else -> "Não foi possível reproduzir este vídeo"
        }
    }

    private fun updateYouTubeError(token: Long, itemId: String, message: String) {
        val current = mutableUiState.value
        if (current.playbackSessionToken != token) return
        if (current.currentItem?.itemId != itemId) return
        youTubePlayIntent = false
        youTubeAwaitingPlayConfirmation = false
        youTubeLastDispatchedPlay = null
        mutableUiState.value = current.copy(
            playbackStatus = PlaybackStatus.ERROR,
            isPlaying = false,
            isLoading = false,
            errorMessage = message
        )
    }

    private fun advanceAfterEnd(): Boolean {
        val next = queue.currentIndex + 1
        if (next !in queue.items.indices) return false
        cancelPendingCatalogSelection()
        return startQueueItem(next)
    }

    private fun publishQueueState() {
        val current = mutableUiState.value
        mutableUiState.value = current.copy(
            queue = queue.items,
            currentIndex = queue.currentIndex,
            currentItem = queue.currentItem
        )
        publishBridgeQueue()
    }

    private fun publishBridgeQueue() {
        onQueueChanged(queue.items, queue.currentIndex)
    }

    private fun stopAllPlaybackAndReset(clearFullPlayer: Boolean) {
        val token = ++playbackSequence
        youTubeEndedArmed = false
        media3EndedArmed = false
        resetYouTubeControlState(playWhenReady = false)
        releaseYouTubeInternal()
        try {
            stopMedia3()
        } catch (_: IllegalStateException) {
            Unit
        }
        publishBridgeQueue()
        mutableUiState.value = PlaybackSessionUiState(
            fullPlayerVisible = if (clearFullPlayer) false else mutableUiState.value.fullPlayerVisible,
            playbackSessionToken = token
        )
    }

    private fun cancelPendingCatalogSelection() {
        selectionGeneration += 1L
        activeSelectionJob?.cancel()
        activeSelectionJob = null
    }

    private fun cancelYouTubeWork() {
        activeYouTubeLoadJob?.cancel()
        activeYouTubeLoadJob = null
        youTubeObserverJob?.cancel()
        youTubeObserverJob = null
    }

    private fun releaseYouTubeInternal() {
        cancelYouTubeWork()
        val adapter = mutableYouTubeAdapter.value
        mutableYouTubeAdapter.value = null
        if (adapter != null) {
            try {
                adapter.release()
            } catch (_: Exception) {
                Unit
            } finally {
                onYouTubeAdapterChanged(null)
            }
        }
    }
}
