package com.paulolevill.listen.mobile.data.lyrics

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.TrackLyricsRepository
import com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse
import com.paulolevill.listen.mobile.playback.PlaybackModality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Coordena o carregamento de letras de uma única faixa por vez.
 *
 * Mantém apenas uma solicitação ativa; trocar de faixa cancela a anterior e
 * invalida respostas atrasadas por geração. A coordenação é independente da
 * UI e do playback: recebe [LyricsRequest] já extraído da faixa atual.
 *
 * A identidade de conteúdo não inclui a duração: a chegada tardia desse dado
 * não cancela nem repete uma consulta. A duração originalmente enviada fica
 * preservada para uma eventual nova tentativa explícita via [retry].
 */
class LyricsCoordinator(
    private val repository: TrackLyricsRepository,
    private val scope: CoroutineScope
) {

    private val _state = MutableStateFlow<LyricsUiState>(LyricsUiState.Idle)
    val state: StateFlow<LyricsUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var currentIdentity: RequestIdentity? = null
    private var lastQuery: QueryParams? = null
    private var requestGeneration = 0L

    fun requestLyrics(request: LyricsRequest) {
        if (!isEligible(request) || request.mediaId.isBlank()) {
            clear()
            return
        }

        val identity = request.identity()

        // Mesma identidade de conteúdo em qualquer estado não-Idle: não
        // duplicar. A duração não participa da identidade.
        if (isDuplicate(identity)) {
            return
        }

        val query = QueryParams(
            title = identity.title,
            artist = identity.artist,
            durationSeconds = durationSecondsOrNull(request.durationMs)
        )
        startRequest(identity, query)
    }

    /**
     * Repete explicitamente a última consulta elegível quando o estado atual é
     * [LyricsUiState.Error] ou [LyricsUiState.Unavailable], preservando a
     * identidade e os parâmetros originais da consulta.
     */
    fun retry() {
        when (_state.value) {
            is LyricsUiState.Error,
            LyricsUiState.Unavailable -> Unit
            else -> return
        }

        val identity = currentIdentity ?: return
        val query = lastQuery ?: return
        startRequest(identity, query)
    }

    fun clear() {
        requestGeneration++
        activeJob?.cancel()
        activeJob = null
        currentIdentity = null
        lastQuery = null
        _state.value = LyricsUiState.Idle
    }

    private fun startRequest(identity: RequestIdentity, query: QueryParams) {
        val generation = ++requestGeneration
        activeJob?.cancel()
        activeJob = null
        currentIdentity = identity
        lastQuery = query
        _state.value = LyricsUiState.Loading

        activeJob = scope.launch {
            val result = try {
                repository.getLyrics(
                    title = query.title,
                    artist = query.artist,
                    durationSeconds = query.durationSeconds
                )
            } catch (e: CancellationException) {
                if (generation == requestGeneration && currentIdentity == identity) {
                    activeJob = null
                    _state.value = LyricsUiState.Idle
                }
                throw e
            }

            if (generation != requestGeneration || currentIdentity != identity) {
                return@launch
            }

            activeJob = null
            _state.value = toUiState(result)
        }
    }

    private fun isDuplicate(identity: RequestIdentity): Boolean {
        if (identity != currentIdentity) return false
        return when (_state.value) {
            LyricsUiState.Idle -> false
            LyricsUiState.Loading,
            is LyricsUiState.Loaded,
            LyricsUiState.Unavailable,
            is LyricsUiState.Error -> true
        }
    }

    private fun isEligible(request: LyricsRequest): Boolean = when (request.modality) {
        PlaybackModality.YOUTUBE_EMBED,
        PlaybackModality.LICENSED_STREAM -> true
        PlaybackModality.LOCAL,
        PlaybackModality.UNAVAILABLE -> false
    }

    private fun LyricsRequest.identity(): RequestIdentity = RequestIdentity(
        mediaId = mediaId,
        title = title.orEmpty(),
        artist = artist.orEmpty()
    )

    private fun durationSecondsOrNull(durationMs: Long?): Int? {
        if (durationMs == null || durationMs <= 0L) return null
        val seconds = (durationMs / 1000.0).roundToInt()
        return seconds.takeIf { it > 0 }
    }

    private fun toUiState(result: ApiResult<TrackLyricsResponse>): LyricsUiState =
        when (result) {
            is ApiResult.Success -> {
                val lyrics = result.data
                if (!lyrics.found || lyrics.lines.isEmpty()) {
                    LyricsUiState.Unavailable
                } else {
                    LyricsUiState.Loaded(
                        found = lyrics.found,
                        synced = lyrics.synced,
                        lines = lyrics.lines
                    )
                }
            }

            is ApiResult.HttpError -> LyricsUiState.Error(
                result.apiMessage ?: "Não foi possível carregar a letra desta faixa."
            )

            is ApiResult.NetworkError -> LyricsUiState.Error(
                "Sem conexão com a internet. Verifique sua conexão e tente novamente."
            )

            is ApiResult.Timeout -> LyricsUiState.Error(
                "A conexão demorou demais. Tente novamente."
            )

            is ApiResult.InvalidResponse -> LyricsUiState.Error(
                "Resposta inválida do servidor."
            )
        }

    private data class RequestIdentity(
        val mediaId: String,
        val title: String,
        val artist: String
    )

    private data class QueryParams(
        val title: String,
        val artist: String,
        val durationSeconds: Int?
    )
}
