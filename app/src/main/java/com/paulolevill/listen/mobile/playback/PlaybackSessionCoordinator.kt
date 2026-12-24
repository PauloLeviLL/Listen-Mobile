package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ActivePlaybackModality {
    NONE,
    MEDIA3,
    YOUTUBE_EMBED
}

data class PlaybackSessionUiState(
    val modality: ActivePlaybackModality = ActivePlaybackModality.NONE,
    val activeYouTubeTrack: YouTubeEmbedTrack? = null,
    val fullPlayerVisible: Boolean = false
)

/**
 * Coordena a seleção de faixas do catálogo e a coexistência entre Media3 (ExoPlayer)
 * e o adaptador independente de YouTube Embed, garantindo que nunca haja reprodução concorrente.
 */
class PlaybackSessionCoordinator(
    private val catalogCoordinator: CatalogPlaybackCoordinator,
    private val scope: CoroutineScope,
    private val createYouTubeAdapter: () -> YouTubeEmbedPlaybackAdapter,
    private val enqueueAndPlayMedia3: (PlaybackMediaItem) -> Boolean,
    private val stopMedia3: () -> Unit,
    private val onUnavailable: (String) -> Unit = {},
    private val onFailure: (CatalogPlaybackResult.FailureKind) -> Unit = {}
) {
    private val mutableUiState = MutableStateFlow(PlaybackSessionUiState())
    val uiState: StateFlow<PlaybackSessionUiState> = mutableUiState.asStateFlow()

    private val mutableYouTubeAdapter = MutableStateFlow<YouTubeEmbedPlaybackAdapter?>(null)
    val youTubeAdapter: StateFlow<YouTubeEmbedPlaybackAdapter?> = mutableYouTubeAdapter.asStateFlow()

    private var selectionGeneration = 0L
    private var activeSelectionJob: Job? = null
    private var activeYouTubeLoadJob: Job? = null

    fun selectCatalogTrack(track: YouTubeCatalogTrack) {
        val generation = ++selectionGeneration
        activeSelectionJob?.cancel()
        activeSelectionJob = scope.launch {
            val result = try {
                catalogCoordinator.select(track) { item ->
                    if (generation != selectionGeneration) return@select false
                    releaseYouTubeInternal()
                    val started = enqueueAndPlayMedia3(item)
                    mutableUiState.value = mutableUiState.value.copy(
                        modality = if (started) ActivePlaybackModality.MEDIA3 else ActivePlaybackModality.NONE,
                        activeYouTubeTrack = null
                    )
                    started
                }
            } catch (e: CancellationException) {
                throw e
            }

            if (generation != selectionGeneration) return@launch

            when (result) {
                is CatalogPlaybackResult.Started -> {
                    mutableUiState.value = mutableUiState.value.copy(
                        modality = ActivePlaybackModality.MEDIA3,
                        activeYouTubeTrack = null
                    )
                }

                is CatalogPlaybackResult.EmbedOnly -> {
                    startYouTubeEmbed(generation, result.track)
                }

                is CatalogPlaybackResult.Unavailable -> {
                    onUnavailable(result.reason)
                }

                is CatalogPlaybackResult.Failed -> {
                    onFailure(result.kind)
                }

                CatalogPlaybackResult.Superseded -> Unit
            }
        }
    }

    private fun startYouTubeEmbed(generation: Long, track: YouTubeEmbedTrack) {
        if (generation != selectionGeneration) return
        stopMedia3()

        val adapter = mutableYouTubeAdapter.value ?: createYouTubeAdapter().also {
            mutableYouTubeAdapter.value = it
        }

        mutableUiState.value = PlaybackSessionUiState(
            modality = ActivePlaybackModality.YOUTUBE_EMBED,
            activeYouTubeTrack = track,
            fullPlayerVisible = true
        )

        activeYouTubeLoadJob?.cancel()
        activeYouTubeLoadJob = scope.launch {
            if (generation != selectionGeneration) return@launch
            adapter.loadTrack(track)
        }
    }

    /** Chamado antes de retomar ou iniciar reprodução Media3 fora da seleção de catálogo. */
    fun prepareForMedia3Playback() {
        selectionGeneration += 1L
        activeSelectionJob?.cancel()
        activeSelectionJob = null
        releaseYouTubeInternal()
        mutableUiState.value = mutableUiState.value.copy(
            modality = ActivePlaybackModality.MEDIA3,
            activeYouTubeTrack = null
        )
    }

    fun openFullPlayer() {
        mutableUiState.value = mutableUiState.value.copy(fullPlayerVisible = true)
    }

    fun closeFullPlayer() {
        mutableUiState.value = mutableUiState.value.copy(fullPlayerVisible = false)
    }

    fun endYouTubeSession() {
        selectionGeneration += 1L
        activeSelectionJob?.cancel()
        activeSelectionJob = null
        releaseYouTubeInternal()
        mutableUiState.value = PlaybackSessionUiState(
            modality = ActivePlaybackModality.NONE,
            activeYouTubeTrack = null,
            fullPlayerVisible = false
        )
    }

    fun release() {
        selectionGeneration += 1L
        activeSelectionJob?.cancel()
        activeSelectionJob = null
        releaseYouTubeInternal()
        mutableUiState.value = PlaybackSessionUiState()
    }

    private fun releaseYouTubeInternal() {
        activeYouTubeLoadJob?.cancel()
        activeYouTubeLoadJob = null
        val adapter = mutableYouTubeAdapter.value
        mutableYouTubeAdapter.value = null
        adapter?.release()
    }
}
