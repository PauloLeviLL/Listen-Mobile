package com.paulolevill.listen.mobile.data.likes

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import com.paulolevill.listen.mobile.ui.home.HomeFeedLoadState
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Chave canônica de identificação de curtida baseada em provedor + ID externo.
 * Retorna null quando qualquer parte estiver em branco, evitando inventar IDs
 * ou colidir músicas diferentes com o mesmo título.
 */
fun trackLikeKey(provider: String?, externalId: String?): String? {
    val normalizedProvider = provider?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val normalizedExternalId = externalId?.trim().orEmpty()
    if (normalizedProvider.isEmpty() || normalizedExternalId.isEmpty()) {
        return null
    }
    return "$normalizedProvider:$normalizedExternalId"
}

fun YouTubeCatalogTrack.likeKey(): String? = trackLikeKey(provider, externalId)

internal fun normalizeTrackForLike(track: YouTubeCatalogTrack): YouTubeCatalogTrack =
    track.copy(
        provider = track.provider.trim().lowercase(Locale.ROOT),
        externalId = track.externalId.trim(),
        title = track.title.trim().take(300),
        artist = track.artist.trim().take(200),
        album = track.album.trim().take(200),
        artworkUrl = track.artworkUrl.trim().take(512)
    )

fun RecommendedTrackUi.likeKey(): String? = trackLikeKey(provider, externalId)

fun YouTubeEmbedTrack.toCatalogTrack(): YouTubeCatalogTrack = YouTubeCatalogTrack(
    provider = provider,
    externalId = externalId,
    title = title.orEmpty(),
    artist = artist.orEmpty(),
    album = album.orEmpty(),
    durationSeconds = ((durationMs ?: 0L) / 1000L).toInt().coerceAtLeast(0),
    artworkUrl = artworkUrl.orEmpty()
)

data class LikedTracksState(
    val likedKeys: Set<String> = emptySet(),
    val likedTracks: List<YouTubeCatalogTrack> = emptyList(),
    val loadState: HomeFeedLoadState = HomeFeedLoadState.Idle
) {
    fun isLiked(provider: String?, externalId: String?): Boolean {
        val key = trackLikeKey(provider, externalId) ?: return false
        return key in likedKeys
    }

    fun isLiked(track: YouTubeCatalogTrack): Boolean = isLiked(track.provider, track.externalId)

    fun isLiked(track: RecommendedTrackUi): Boolean = isLiked(track.provider, track.externalId)
}

/**
 * Fonte única de verdade em memória para as curtidas da conta autenticada.
 * Reutiliza integralmente o [HomeFeedRepository] (/api/library/likes).
 */
class LikedTracksController(
    private val repository: HomeFeedRepository,
    private val scope: CoroutineScope,
    private val onFeedback: (String) -> Unit = {}
) {
    private val _state = MutableStateFlow(LikedTracksState())
    val state: StateFlow<LikedTracksState> = _state.asStateFlow()

    private var currentUserId: String? = null
    private var authGeneration = 0L
    private var loadGeneration = 0L
    private val pendingVersionsByKey = mutableMapOf<String, Long>()

    fun setAuthenticated(userId: String?) {
        if (userId == currentUserId) return
        currentUserId = userId
        authGeneration += 1L
        loadGeneration += 1L
        pendingVersionsByKey.clear()

        if (userId == null) {
            _state.value = LikedTracksState(loadState = HomeFeedLoadState.Empty)
        } else {
            _state.value = LikedTracksState(loadState = HomeFeedLoadState.Loading)
            refresh()
        }
    }

    fun refresh() {
        if (currentUserId == null) {
            _state.value = LikedTracksState(loadState = HomeFeedLoadState.Empty)
            return
        }

        val capturedAuthGen = authGeneration
        val capturedLoadGen = ++loadGeneration
        _state.value = _state.value.copy(loadState = HomeFeedLoadState.Loading)

        scope.launch {
            when (val result = repository.loadLikedTracks()) {
                is ApiResult.Success -> {
                    if (capturedAuthGen != authGeneration || capturedLoadGen != loadGeneration) {
                        return@launch
                    }
                    val tracks = result.data
                    val keys = tracks.mapNotNull { it.likeKey() }.toSet()
                    _state.value = LikedTracksState(
                        likedKeys = keys,
                        likedTracks = tracks,
                        loadState = if (tracks.isEmpty()) {
                            HomeFeedLoadState.Empty
                        } else {
                            HomeFeedLoadState.Success
                        }
                    )
                }

                is ApiResult.HttpError -> {
                    if (capturedAuthGen != authGeneration || capturedLoadGen != loadGeneration) {
                        return@launch
                    }
                    _state.value = _state.value.copy(
                        loadState = HomeFeedLoadState.Error(
                            if (result.code == 401) {
                                "Sua sessão expirou. Entre novamente."
                            } else {
                                "Não foi possível carregar as curtidas."
                            }
                        )
                    )
                }

                else -> {
                    if (capturedAuthGen != authGeneration || capturedLoadGen != loadGeneration) {
                        return@launch
                    }
                    _state.value = _state.value.copy(
                        loadState = HomeFeedLoadState.Error("Não foi possível carregar as curtidas.")
                    )
                }
            }
        }
    }

    fun toggleLike(track: YouTubeCatalogTrack) {
        if (currentUserId == null) {
            onFeedback("Entre na sua conta para curtir músicas.")
            return
        }

        val key = track.likeKey()
        if (key == null) {
            onFeedback("Esta faixa não pode ser curtida no momento.")
            return
        }

        val normalizedTrack = normalizeTrackForLike(track)
        val capturedAuthGen = authGeneration
        val version = (pendingVersionsByKey[key] ?: 0L) + 1L
        pendingVersionsByKey[key] = version

        val before = _state.value
        val wasLiked = key in before.likedKeys
        val previousIndex = before.likedTracks.indexOfFirst { it.likeKey() == key }
        val previousTrack = before.likedTracks.getOrNull(previousIndex) ?: normalizedTrack
        val optimisticLiked = !wasLiked

        // Atualização otimista imediata.
        applyTrackState(key = key, track = normalizedTrack, isLiked = optimisticLiked)

        scope.launch {
            when (val result = repository.toggleLike(normalizedTrack)) {
                is ApiResult.Success -> {
                    if (capturedAuthGen != authGeneration ||
                        pendingVersionsByKey[key] != version
                    ) {
                        return@launch
                    }
                    pendingVersionsByKey.remove(key)
                    applyTrackState(
                        key = key,
                        track = previousTrack,
                        isLiked = result.data.isLiked
                    )
                }

                else -> {
                    if (capturedAuthGen != authGeneration ||
                        pendingVersionsByKey[key] != version
                    ) {
                        return@launch
                    }
                    pendingVersionsByKey.remove(key)
                    // Rollback apenas desta faixa preservando demais alterações concorrentes.
                    applyTrackState(
                        key = key,
                        track = previousTrack,
                        isLiked = wasLiked,
                        preferredIndex = previousIndex
                    )
                    val message = when (result) {
                        is ApiResult.NetworkError -> "Sem conexão. Não foi possível atualizar a curtida."
                        is ApiResult.Timeout -> "A operação demorou demais. Tente novamente."
                        is ApiResult.InvalidResponse -> "Resposta inválida ao atualizar a curtida."
                        is ApiResult.HttpError -> if (result.code == 401) {
                            "Sua sessão expirou. Entre novamente."
                        } else {
                            result.apiMessage?.takeIf { it.isNotBlank() }
                                ?: "Não foi possível atualizar a curtida (HTTP ${result.code})."
                        }
                        else -> "Não foi possível atualizar a curtida."
                    }
                    onFeedback(message)
                }
            }
        }
    }

    private fun applyTrackState(
        key: String,
        track: YouTubeCatalogTrack,
        isLiked: Boolean,
        preferredIndex: Int = 0
    ) {
        val current = _state.value
        val updatedKeys = if (isLiked) current.likedKeys + key else current.likedKeys - key
        val withoutTrack = current.likedTracks.filterNot { it.likeKey() == key }
        val updatedTracks = if (isLiked) {
            val insertAt = preferredIndex.coerceIn(0, withoutTrack.size)
            val mutable = withoutTrack.toMutableList()
            mutable.add(insertAt, track)
            mutable
        } else {
            withoutTrack
        }

        val updatedLoadState = when {
            updatedTracks.isNotEmpty() -> HomeFeedLoadState.Success
            current.loadState is HomeFeedLoadState.Loading -> current.loadState
            current.loadState is HomeFeedLoadState.Error -> current.loadState
            else -> HomeFeedLoadState.Empty
        }

        _state.value = LikedTracksState(
            likedKeys = updatedKeys,
            likedTracks = updatedTracks,
            loadState = updatedLoadState
        )
    }
}
