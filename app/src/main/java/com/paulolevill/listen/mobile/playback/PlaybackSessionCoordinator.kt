package com.paulolevill.listen.mobile.playback

import androidx.media3.common.Player
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.TrackRecommendationsSource
import com.paulolevill.listen.mobile.data.remote.dto.TrackRadioResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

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
    val queueContext: PlaybackQueueContext = PlaybackQueueContext(),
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
    private val onQueueChanged: (List<PlaybackQueueItem>, Int) -> Unit = { _, _ -> },
    private val recommendationsSource: TrackRecommendationsSource? = null,
    private val playbackEventReporter: PlaybackEventReporter? = null,
    private val onRadioFeedback: (String) -> Unit = {}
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
    private var radioSessionId: String? = null
    private var radioSeedReference: RecommendationReference? = null
    private var radioRequestJob: Job? = null
    private var radioRequestToken: Long = -1L
    private var radioRequestItemId: String? = null
    private var radioContinuationGeneration = 0L
    private val recentPlayedKeys = LinkedHashSet<String>()
    private val recentDeliveredKeys = LinkedHashSet<String>()
    private val recentRejectedKeys = LinkedHashSet<String>()

    fun selectCatalogAlbum(
        tracks: List<YouTubeCatalogTrack>,
        startIndex: Int = 0,
        sourcePlaylistId: String? = null
    ) {
        val normalizedPlaylistId = sourcePlaylistId?.trim()?.takeIf { it.isNotEmpty() }
        val context = if (normalizedPlaylistId != null) {
            PlaybackQueueContext(
                type = PlaybackQueueContextType.PLAYLIST,
                id = normalizedPlaylistId,
                shuffleEnabled = false
            )
        } else {
            PlaybackQueueContext(
                type = PlaybackQueueContextType.ALBUM,
                shuffleEnabled = false
            )
        }
        selectCatalogContext(
            tracks = tracks,
            startIndex = startIndex,
            context = context,
            sourcePlaylistId = normalizedPlaylistId
        )
    }

    fun selectCatalogContext(
        tracks: List<YouTubeCatalogTrack>,
        startIndex: Int = 0,
        context: PlaybackQueueContext = PlaybackQueueContext(),
        sourcePlaylistId: String? = null
    ) {
        if (tracks.isEmpty()) {
            onUnavailable("Nenhuma faixa disponível nesta seleção.")
            return
        }
        val normalizedContext = context.normalized()
        val normalizedPlaylistId = sourcePlaylistId?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (normalizedContext.type == PlaybackQueueContextType.PLAYLIST) normalizedContext.id else null
        val normalizedShelfId = resolveSourceShelfId(normalizedContext)
        val validStart = startIndex.coerceIn(0, tracks.size - 1)
        val orderedTracks = if (normalizedContext.effectiveShuffleEnabled && tracks.size > 1) {
            val selected = tracks[validStart]
            val rest = tracks.filterIndexed { index, _ -> index != validStart }.shuffled()
            listOf(selected) + rest
        } else {
            tracks
        }
        val effectiveStart = if (normalizedContext.effectiveShuffleEnabled) 0 else validStart

        val previousItem = queue.currentItem
        val previousPosition = mutableUiState.value.positionMs ?: 0L
        previousItem?.let { playbackEventReporter?.reportEnded(it, previousPosition, false, mutableUiState.value.playbackSessionToken) }
        beginNewRadioSession()
        val generation = ++selectionGeneration
        activeSelectionJob?.cancel()
        activeSelectionJob = scope.launch {
            val resolvedItems = mutableListOf<Pair<Int, PlaybackQueueItem>>()

            for (i in orderedTracks.indices) {
                if (generation != selectionGeneration) return@launch
                val track = orderedTracks[i]
                var capturedMediaItem: PlaybackMediaItem? = null
                val result = try {
                    catalogCoordinator.select(track) { item ->
                        if (generation != selectionGeneration) return@select false
                        capturedMediaItem = item
                        true
                    }
                } catch (e: CancellationException) {
                    throw e
                }

                if (generation != selectionGeneration) return@launch

                when (result) {
                    is CatalogPlaybackResult.Started -> {
                        capturedMediaItem?.let { mediaItem ->
                            resolvedItems.add(
                                i to PlaybackQueueItem.Media3(
                                    media = mediaItem,
                                    sourcePlaylistId = normalizedPlaylistId,
                                    sourceShelfId = normalizedShelfId
                                )
                            )
                        }
                    }
                    is CatalogPlaybackResult.EmbedOnly -> {
                        resolvedItems.add(
                            i to PlaybackQueueItem.YouTube(
                                track = result.track,
                                sourcePlaylistId = normalizedPlaylistId,
                                sourceShelfId = normalizedShelfId
                            )
                        )
                    }
                    is CatalogPlaybackResult.Unavailable,
                    is CatalogPlaybackResult.Failed -> {
                        // Skip unavailable/failed tracks
                    }
                    is CatalogPlaybackResult.Superseded -> return@launch
                }
            }

            if (generation != selectionGeneration) return@launch

            if (resolvedItems.isEmpty()) {
                onUnavailable("Nenhuma faixa reproduzível nesta seleção.")
                return@launch
            }

            val queueItems = resolvedItems.map { it.second }
            var playIndex = resolvedItems.indexOfFirst { it.first >= effectiveStart }
            if (playIndex < 0) playIndex = 0

            if (!queue.replace(queueItems, 0, normalizedContext)) {
                onFailure(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE)
                return@launch
            }
            if (!startQueueItem(playIndex)) {
                onFailure(CatalogPlaybackResult.FailureKind.SESSION_UNAVAILABLE)
            }
        }
    }

    /**
     * Adiciona uma faixa manualmente ao final da fila atual sem interromper a reprodução
     * e sem alterar o contexto ativo.
     */
    fun enqueueTrack(
        track: YouTubeCatalogTrack,
        sourcePlaylistId: String? = null
    ) {
        val normalizedPlaylistId = sourcePlaylistId?.trim()?.takeIf { it.isNotEmpty() }
        scope.launch {
            var capturedMediaItem: PlaybackMediaItem? = null
            val result = try {
                catalogCoordinator.select(track) { item ->
                    capturedMediaItem = item
                    true
                }
            } catch (e: CancellationException) {
                throw e
            }

            val queueItem = when (result) {
                is CatalogPlaybackResult.Started -> capturedMediaItem?.let {
                    PlaybackQueueItem.Media3(
                        media = it,
                        sourcePlaylistId = normalizedPlaylistId,
                        sourceShelfId = null
                    )
                }
                is CatalogPlaybackResult.EmbedOnly -> PlaybackQueueItem.YouTube(
                    track = result.track,
                    sourcePlaylistId = normalizedPlaylistId,
                    sourceShelfId = null
                )
                is CatalogPlaybackResult.Unavailable,
                is CatalogPlaybackResult.Failed,
                is CatalogPlaybackResult.Superseded -> null
            } ?: run {
                onUnavailable("Não foi possível adicionar esta música à fila.")
                return@launch
            }

            if (queue.insert(queue.size, queueItem)) {
                publishQueueSnapshot()
            }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int): Boolean {
        if (!queue.move(fromIndex, toIndex)) return false
        publishQueueSnapshot()
        return true
    }

    fun setPlaylistShuffle(enabled: Boolean): Boolean {
        if (!queue.setPlaylistShuffle(enabled)) return false
        publishQueueSnapshot()
        return true
    }

    fun togglePlaylistShuffle(): Boolean {
        val current = queue.context
        if (current.type != PlaybackQueueContextType.PLAYLIST) return false
        return setPlaylistShuffle(!current.shuffleEnabled)
    }

    private fun publishQueueSnapshot() {
        val items = queue.items
        val currentIdx = queue.currentIndex
        onQueueChanged(items, currentIdx)
        mutableUiState.value = mutableUiState.value.copy(
            queue = items,
            queueContext = queue.context,
            currentIndex = currentIdx,
            currentItem = queue.currentItem
        )
    }

    fun selectTrackWithRadio(track: YouTubeCatalogTrack) {
        val previousItem = queue.currentItem
        val previousPosition = mutableUiState.value.positionMs ?: 0L
        previousItem?.let {
            playbackEventReporter?.reportEnded(
                it,
                previousPosition,
                false,
                mutableUiState.value.playbackSessionToken
            )
        }
        beginNewRadioSession()
        val generation = ++selectionGeneration
        activeSelectionJob?.cancel()
        val radioContext = PlaybackQueueContext(
            type = PlaybackQueueContextType.TRACK_RADIO,
            id = "${track.provider.trim().lowercase()}:${track.externalId.trim()}",
            shuffleEnabled = false
        )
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

            val queueItem = when (result) {
                is CatalogPlaybackResult.Started -> resolvedMedia3?.let {
                    runCatching { PlaybackQueueItem.Media3(it, sourceShelfId = null) }.getOrNull()
                }
                is CatalogPlaybackResult.EmbedOnly -> runCatching {
                    PlaybackQueueItem.YouTube(result.track, sourceShelfId = null)
                }.getOrNull()
                is CatalogPlaybackResult.Unavailable -> {
                    onUnavailable("Esta faixa não está disponível para reprodução no momento.")
                    return@launch
                }
                is CatalogPlaybackResult.Failed -> {
                    onFailure(result.kind)
                    return@launch
                }
                is CatalogPlaybackResult.Superseded -> return@launch
            } ?: run {
                onFailure(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE)
                return@launch
            }

            if (!queue.replace(listOf(queueItem), 0, radioContext)) {
                onFailure(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE)
                return@launch
            }
            if (!startQueueItem(0)) {
                onFailure(CatalogPlaybackResult.FailureKind.SESSION_UNAVAILABLE)
                return@launch
            }

            // Mantém a faixa inicial escolhida como seed persistente de toda a sessão TRACK_RADIO.
            radioSeedReference = queueItem.recommendationReference()

            // Preenche recomendações em segundo plano sem bloquear o início da música.
            prefillTrackRadio(seedItem = queueItem, expectedContext = radioContext)
        }
    }

    private fun prefillTrackRadio(
        seedItem: PlaybackQueueItem,
        expectedContext: PlaybackQueueContext
    ) {
        val source = recommendationsSource ?: return
        val seed = seedItem.recommendationReference() ?: return
        val sessionId = radioSessionId ?: UUID.randomUUID().toString().also { radioSessionId = it }

        cancelPendingRadio()
        val requestGeneration = radioContinuationGeneration
        val exclusions = buildRadioExclusions(seed)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = source.getTrackRecommendations(
                    provider = seed.provider,
                    externalId = seed.externalId,
                    limit = RADIO_RECOMMENDATION_LIMIT,
                    exclude = exclusions,
                    sessionId = sessionId
                )
                if (!isPrefillRadioCurrent(requestGeneration, expectedContext)) return@launch
                val response = (result as? ApiResult.Success)?.data ?: return@launch
                val existingQueueKeys = queue.items.mapNotNull { it.recommendationReference()?.key }.toSet()
                val seen = HashSet<String>()
                val toAppend = mutableListOf<PlaybackQueueItem>()

                for (candidate in response.recommendations) {
                    if (!isPrefillRadioCurrent(requestGeneration, expectedContext)) return@launch
                    if (!candidate.isUsableRecommendation()) continue
                    val key = candidate.recommendationReference()?.key ?: continue
                    if (!seen.add(key)) continue
                    if (key == seed.key || key in existingQueueKeys) continue

                    var capturedMedia: PlaybackMediaItem? = null
                    val resolution = try {
                        catalogCoordinator.select(candidate) { media ->
                            capturedMedia = media
                            true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        break
                    }
                    if (!isPrefillRadioCurrent(requestGeneration, expectedContext)) return@launch

                    val resolved = when (resolution) {
                        is CatalogPlaybackResult.Started -> capturedMedia?.let {
                            runCatching {
                                PlaybackQueueItem.Media3(
                                    media = it,
                                    origin = PlaybackQueueOrigin.RECOMMENDED,
                                    sourceShelfId = null
                                )
                            }.getOrNull()
                        }
                        is CatalogPlaybackResult.EmbedOnly -> runCatching {
                            PlaybackQueueItem.YouTube(
                                track = resolution.track,
                                origin = PlaybackQueueOrigin.RECOMMENDED,
                                sourceShelfId = null
                            )
                        }.getOrNull()
                        else -> null
                    }
                    if (resolved != null) {
                        toAppend += resolved
                    }
                }

                if (!isPrefillRadioCurrent(requestGeneration, expectedContext)) return@launch
                if (toAppend.isNotEmpty()) {
                    // Preserva músicas adicionadas manualmente durante a requisição.
                    val latestKeys = queue.items.mapNotNull { it.recommendationReference()?.key }.toSet()
                    if (response.sessionId.isNotBlank()) radioSessionId = response.sessionId
                    var appendedAny = false
                    for (item in toAppend) {
                        val itemKey = item.recommendationReference()?.key
                        if (itemKey != null && itemKey in latestKeys) continue
                        if (queue.insert(queue.size, item)) {
                            itemKey?.let { rememberRadioKey(recentDeliveredKeys, it) }
                            appendedAny = true
                        }
                    }
                    if (appendedAny) {
                        publishQueueSnapshot()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Falha no preenchimento em segundo plano nunca interrompe a reprodução atual.
            } finally {
                if (requestGeneration == radioContinuationGeneration) {
                    radioRequestJob = null
                }
            }
        }
        radioRequestJob = job
        job.start()
    }

    private fun isPrefillRadioCurrent(
        generation: Long,
        expectedContext: PlaybackQueueContext
    ): Boolean {
        if (generation != radioContinuationGeneration) return false
        return queue.context == expectedContext
    }

    fun selectCatalogTrack(
        track: YouTubeCatalogTrack,
        sourcePlaylistId: String? = null
    ) {
        val normalizedPlaylistId = sourcePlaylistId?.trim()?.takeIf { it.isNotEmpty() }
        val previousItem = queue.currentItem
        val previousPosition = mutableUiState.value.positionMs ?: 0L
        previousItem?.let { playbackEventReporter?.reportEnded(it, previousPosition, false, mutableUiState.value.playbackSessionToken) }
        beginNewRadioSession()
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
                            PlaybackQueueItem.Media3(
                                media = it,
                                sourcePlaylistId = normalizedPlaylistId,
                                sourceShelfId = null
                            )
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
                        PlaybackQueueItem.YouTube(
                            track = result.track,
                            sourcePlaylistId = normalizedPlaylistId,
                            sourceShelfId = null
                        )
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
        beginNewRadioSession()
        return startQueueItem(queue.currentIndex)
    }

    fun playAt(index: Int): Boolean {
        if (index !in queue.items.indices) return false
        cancelPendingCatalogSelection()
        if (queue.context.type == PlaybackQueueContextType.TRACK_RADIO) {
            cancelPendingRadio()
        } else {
            beginNewRadioSession()
        }
        return startQueueItem(index)
    }

    fun skipToNext(): Boolean {
        val current = queue.currentItem ?: return false
        val currentPosition = mutableUiState.value.positionMs ?: 0L
        val next = queue.currentIndex + 1
        cancelPendingCatalogSelection()
        if (next in queue.items.indices) {
            playbackEventReporter?.reportEnded(current, currentPosition, false, mutableUiState.value.playbackSessionToken)
            cancelPendingRadio()
            return startQueueItem(next)
        }
        if (isRadioRequestActiveFor(current)) {
            return true
        }
        playbackEventReporter?.reportEnded(current, currentPosition, false, mutableUiState.value.playbackSessionToken)
        return requestRadioContinuation(current)
    }

    fun skipToPrevious(): Boolean {
        val current = queue.currentIndex
        if (current !in queue.items.indices) return false
        cancelPendingCatalogSelection()
        cancelPendingRadio()
        if (current > 0) {
            val currentItem = queue.currentItem ?: return false
            val currentPosition = mutableUiState.value.positionMs ?: 0L
            playbackEventReporter?.reportEnded(currentItem, currentPosition, false, mutableUiState.value.playbackSessionToken)
            return startQueueItem(current - 1)
        }
        return restartCurrentTrack()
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
            beginNewRadioSession()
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
        cancelPendingRadio()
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
        cancelPendingRadio()
        val state = mutableUiState.value
        val currentItem = state.currentItem
        val currentPosition = state.positionMs ?: 0L
        currentItem?.let {
            playbackEventReporter?.reportEnded(it, currentPosition, false, state.playbackSessionToken)
        }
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
        cancelPendingRadio()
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
            ActivePlaybackModality.MEDIA3 -> {
                val sought = if (state.currentItem is PlaybackQueueItem.Media3) {
                    seekMedia3(positionMs)
                } else {
                    false
                }
                if (sought) cancelPendingRadio()
                sought
            }
            ActivePlaybackModality.YOUTUBE_EMBED -> {
                if (state.currentItem !is PlaybackQueueItem.YouTube) return false
                val adapter = mutableYouTubeAdapter.value ?: return false
                val token = state.playbackSessionToken
                cancelPendingRadio()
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
        cancelPendingRadio()
        radioSessionId = null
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
        item.recommendationReference()?.let { rememberRadioKey(recentPlayedKeys, it.key) }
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
                    queueContext = queue.context,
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
                    queueContext = queue.context,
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

    private fun restartCurrentTrack(): Boolean {
        val state = mutableUiState.value
        return when (state.modality) {
            ActivePlaybackModality.MEDIA3 -> {
                if (state.currentItem !is PlaybackQueueItem.Media3) return false
                val sought = seekMedia3(0L)
                if (sought) {
                    mutableUiState.value = mutableUiState.value.copy(positionMs = 0L)
                }
                sought
            }
            ActivePlaybackModality.YOUTUBE_EMBED -> {
                if (state.currentItem !is PlaybackQueueItem.YouTube) return false
                val adapter = mutableYouTubeAdapter.value ?: return false
                val token = state.playbackSessionToken
                mutableUiState.value = mutableUiState.value.copy(positionMs = 0L)
                scope.launch {
                    if (mutableUiState.value.playbackSessionToken != token) return@launch
                    try {
                        adapter.seekTo(0L)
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

    private fun advanceAfterEnd(): Boolean {
        val next = queue.currentIndex + 1
        if (next !in queue.items.indices) {
            val endedItem = queue.currentItem ?: return false
            if (isRadioRequestActiveFor(endedItem)) return true
            playbackEventReporter?.reportEnded(
                endedItem,
                mutableUiState.value.positionMs ?: endedItem.durationMs ?: 0L,
                true,
                mutableUiState.value.playbackSessionToken
            )
            return requestRadioContinuation(endedItem)
        }
        cancelPendingCatalogSelection()
        cancelPendingRadio()
        return startQueueItem(next)
    }

    private fun beginNewRadioSession() {
        cancelPendingRadio()
        radioSeedReference = null
        radioSessionId = UUID.randomUUID().toString()
    }

    private fun isRadioRequestActiveFor(item: PlaybackQueueItem): Boolean {
        val job = radioRequestJob ?: return false
        if (!job.isActive) return false
        val state = mutableUiState.value
        return radioRequestToken == state.playbackSessionToken &&
            radioRequestItemId == item.itemId &&
            queue.currentItem?.itemId == item.itemId
    }

    private fun cancelPendingRadio() {
        radioContinuationGeneration += 1L
        radioRequestJob?.cancel()
        radioRequestJob = null
        radioRequestToken = -1L
        radioRequestItemId = null
    }

    private fun finishRadioAttempt(requestGeneration: Long, feedbackMessage: String? = null) {
        if (requestGeneration != radioContinuationGeneration) return
        radioRequestJob = null
        radioRequestToken = -1L
        radioRequestItemId = null
        radioContinuationGeneration += 1L
        if (!feedbackMessage.isNullOrBlank()) {
            onRadioFeedback(feedbackMessage)
        }
    }

    private fun requestRadioContinuation(endedItem: PlaybackQueueItem): Boolean {
        // Continuação automática permitida apenas em MANUAL e TRACK_RADIO.
        if (!queue.context.type.allowsRadioContinuation()) return false
        val source = recommendationsSource ?: return false
        val seed = if (queue.context.type == PlaybackQueueContextType.TRACK_RADIO) {
            radioSeedReference ?: endedItem.recommendationReference()
        } else {
            endedItem.recommendationReference()
        } ?: return false
        val state = mutableUiState.value
        val endedToken = state.playbackSessionToken
        val endedItemId = endedItem.itemId
        val sessionId = radioSessionId ?: UUID.randomUUID().toString().also { radioSessionId = it }

        cancelPendingRadio()
        val requestGeneration = radioContinuationGeneration
        val exclusions = buildRadioExclusions(seed)
        radioRequestToken = endedToken
        radioRequestItemId = endedItemId
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = source.getTrackRecommendations(
                    provider = seed.provider,
                    externalId = seed.externalId,
                    limit = RADIO_RECOMMENDATION_LIMIT,
                    exclude = exclusions,
                    sessionId = sessionId
                )
                if (!isRadioRequestCurrent(requestGeneration, endedToken, endedItemId)) {
                    return@launch
                }
                if (continueWithManualNextIfPresent(requestGeneration, endedToken, endedItemId)) {
                    return@launch
                }
                when (result) {
                    is ApiResult.Success -> {
                        handleRadioRecommendations(
                            response = result.data,
                            seed = seed,
                            requestGeneration = requestGeneration,
                            endedToken = endedToken,
                            endedItemId = endedItemId
                        )
                    }
                    is ApiResult.HttpError -> {
                        val message = when (result.code) {
                            401 -> "Entre na sua conta para usar as recomendações automáticas."
                            403 -> "Solicitação de recomendações não autorizada."
                            503 -> "As fontes de recomendação estão temporariamente indisponíveis."
                            else -> result.apiMessage?.takeIf { it.isNotBlank() }
                                ?: "Não foi possível carregar as recomendações."
                        }
                        finishRadioAttempt(requestGeneration, message)
                    }
                    is ApiResult.Timeout -> {
                        finishRadioAttempt(
                            requestGeneration,
                            "Tempo limite excedido ao buscar recomendações."
                        )
                    }
                    is ApiResult.NetworkError -> {
                        finishRadioAttempt(
                            requestGeneration,
                            "Sem conexão para buscar recomendações."
                        )
                    }
                    is ApiResult.InvalidResponse -> {
                        finishRadioAttempt(
                            requestGeneration,
                            "Não foi possível interpretar as recomendações."
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Falha de rede ou de resolução não trava nem dispara novas tentativas automáticas.
                if (isRadioRequestCurrent(requestGeneration, endedToken, endedItemId)) {
                    if (!continueWithManualNextIfPresent(requestGeneration, endedToken, endedItemId)) {
                        finishRadioAttempt(
                            requestGeneration,
                            "Não foi possível buscar recomendações no momento."
                        )
                    }
                }
            }
        }
        radioRequestJob = job
        job.start()
        return true
    }

    private fun isRadioRequestCurrent(
        generation: Long,
        endedToken: Long,
        endedItemId: String
    ): Boolean {
        if (generation != radioContinuationGeneration) return false
        val state = mutableUiState.value
        if (state.playbackSessionToken != endedToken) return false
        if (state.currentItem?.itemId != endedItemId) return false
        if (queue.currentItem?.itemId != endedItemId) return false
        return true
    }

    private suspend fun handleRadioRecommendations(
        response: TrackRadioResponse,
        seed: RecommendationReference,
        requestGeneration: Long,
        endedToken: Long,
        endedItemId: String
    ) {
        if (!isRadioRequestCurrent(requestGeneration, endedToken, endedItemId)) return
        if (continueWithManualNextIfPresent(requestGeneration, endedToken, endedItemId)) return
        if (response.temporarilyUnavailable && response.recommendations.isEmpty()) {
            finishRadioAttempt(
                requestGeneration,
                "As fontes de recomendação estão temporariamente indisponíveis."
            )
            return
        }

        val seedKey = seed.key
        val existingQueueKeys = queue.items.mapNotNull { it.recommendationReference()?.key }.toSet()
        val seenInResponse = HashSet<String>()
        val resolvedItems = mutableListOf<PlaybackQueueItem>()
        val deliveredKeys = mutableListOf<String>()
        val rejectedKeys = mutableListOf<String>()
        var stopResolution = false

        for (candidate in response.recommendations) {
            if (!isRadioRequestCurrent(requestGeneration, endedToken, endedItemId)) return
            if (!candidate.isUsableRecommendation()) continue
            val key = candidate.recommendationReference()?.key ?: continue
            if (!seenInResponse.add(key)) continue
            if (key == seedKey) continue
            if (key in existingQueueKeys) continue
            if (recentPlayedKeys.contains(key) ||
                recentDeliveredKeys.contains(key) ||
                recentRejectedKeys.contains(key)
            ) {
                continue
            }

            var capturedMedia: PlaybackMediaItem? = null
            val resolution = try {
                catalogCoordinator.select(candidate) { media ->
                    capturedMedia = media
                    true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stopResolution = true
                break
            }
            if (!isRadioRequestCurrent(requestGeneration, endedToken, endedItemId)) return

            when (resolution) {
                is CatalogPlaybackResult.Started -> {
                    val media = capturedMedia
                    val item = if (media == null) {
                        null
                    } else {
                        runCatching {
                            PlaybackQueueItem.Media3(
                                media = media,
                                origin = PlaybackQueueOrigin.RECOMMENDED
                            )
                        }.getOrNull()
                    }
                    if (item == null) {
                        rejectedKeys += key
                    } else {
                        resolvedItems += item
                        deliveredKeys += key
                    }
                }
                is CatalogPlaybackResult.EmbedOnly -> {
                    val item = runCatching {
                        PlaybackQueueItem.YouTube(
                            track = resolution.track,
                            origin = PlaybackQueueOrigin.RECOMMENDED
                        )
                    }.getOrNull()
                    if (item == null) {
                        rejectedKeys += key
                    } else {
                        resolvedItems += item
                        deliveredKeys += key
                    }
                }
                is CatalogPlaybackResult.Unavailable -> rejectedKeys += key
                is CatalogPlaybackResult.Failed -> when (resolution.kind) {
                    CatalogPlaybackResult.FailureKind.INVALID_RESPONSE,
                    CatalogPlaybackResult.FailureKind.INVALID_TRACK -> rejectedKeys += key
                    else -> stopResolution = true
                }
                CatalogPlaybackResult.Superseded -> return
            }
            if (stopResolution) break
        }

        if (!isRadioRequestCurrent(requestGeneration, endedToken, endedItemId)) return
        if (continueWithManualNextIfPresent(requestGeneration, endedToken, endedItemId)) return
        if (response.sessionId.isNotBlank()) radioSessionId = response.sessionId
        deliveredKeys.forEach { rememberRadioKey(recentDeliveredKeys, it) }
        rejectedKeys.forEach { rememberRadioKey(recentRejectedKeys, it) }
        if (resolvedItems.isEmpty()) {
            finishRadioAttempt(requestGeneration)
            return
        }

        val firstNewIndex = queue.size
        resolvedItems.forEach { queue.insert(queue.size, it) }
        finishRadioAttempt(requestGeneration)
        cancelPendingCatalogSelection()
        startQueueItem(firstNewIndex)
    }

    private fun continueWithManualNextIfPresent(
        requestGeneration: Long,
        endedToken: Long,
        endedItemId: String
    ): Boolean {
        if (!isRadioRequestCurrent(requestGeneration, endedToken, endedItemId)) return false
        val nextIndex = queue.currentIndex + 1
        if (nextIndex !in queue.items.indices) return false
        finishRadioAttempt(requestGeneration)
        cancelPendingCatalogSelection()
        startQueueItem(nextIndex)
        return true
    }

    private fun buildRadioExclusions(seed: RecommendationReference): List<String> {
        val keys = LinkedHashSet<String>()
        keys += seed.key
        queue.items.forEach { item ->
            item.recommendationReference()?.let { keys += it.key }
        }
        val recentKeys = buildList {
            addAll(recentPlayedKeys)
            addAll(recentDeliveredKeys)
            addAll(recentRejectedKeys)
        }
        for (key in recentKeys) {
            if (keys.size >= RADIO_MAX_EXCLUSIONS) break
            keys += key
        }
        return keys.toList()
    }

    private fun rememberRadioKey(set: LinkedHashSet<String>, key: String) {
        set.remove(key)
        set.add(key)
        while (set.size > RADIO_RECENT_KEY_LIMIT) {
            val iterator = set.iterator()
            if (!iterator.hasNext()) break
            iterator.next()
            iterator.remove()
        }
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
        cancelPendingRadio()
        radioSessionId = null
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

    private companion object {
        const val RADIO_RECOMMENDATION_LIMIT = 20
        const val RADIO_RECENT_KEY_LIMIT = 100
        const val RADIO_MAX_EXCLUSIONS = 150
    }
}
