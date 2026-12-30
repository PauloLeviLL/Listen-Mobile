package com.paulolevill.listen.mobile.data.likes

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.ui.home.HomeFeedLoadState
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Chave canônica de curtida de álbum separada das chaves de faixas.
 * Prefixa explicitamente com "album:" para nunca colidir com [trackLikeKey].
 */
fun albumLikeKey(sourceProvider: String?, sourceAlbumId: String?, fallbackId: String? = null): String? {
    val provider = sourceProvider?.trim()?.lowercase(Locale.ROOT)
        ?.takeIf { it.isNotEmpty() } ?: "listen"
    val externalId = sourceAlbumId?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackId?.trim()?.takeIf { it.isNotEmpty() }
        ?: return null
    return "album:$provider:$externalId"
}

fun RecommendedAlbumResponse.likeKey(): String? = albumLikeKey(sourceProvider, sourceAlbumId, id)

internal fun normalizeAlbumForLike(album: RecommendedAlbumResponse): RecommendedAlbumResponse {
    val provider = album.sourceProvider?.trim()?.lowercase(Locale.ROOT)
        ?.takeIf { it.isNotEmpty() }
    val externalId = album.sourceAlbumId?.trim()?.takeIf { it.isNotEmpty() }
    return album.copy(
        title = album.title.trim().take(250),
        artist = album.artist.trim().take(200),
        artworkUrl = album.artworkUrl.trim().take(512),
        trackCount = album.trackCount.coerceAtLeast(0),
        sourceProvider = provider,
        sourceAlbumId = externalId
    )
}

data class LikedAlbumsState(
    val likedKeys: Set<String> = emptySet(),
    val likedAlbums: List<RecommendedAlbumResponse> = emptyList(),
    val loadState: HomeFeedLoadState = HomeFeedLoadState.Idle
) {
    fun isLiked(album: RecommendedAlbumResponse): Boolean {
        val key = album.likeKey() ?: return false
        return key in likedKeys
    }
}

/**
 * Fonte única de verdade em memória para os álbuns curtidos da conta autenticada.
 * Reutiliza [HomeFeedRepository] (/api/library/likes/albums).
 */
class LikedAlbumsController(
    private val repository: HomeFeedRepository,
    private val scope: CoroutineScope,
    private val onFeedback: (String) -> Unit = {}
) {
    private val _state = MutableStateFlow(LikedAlbumsState())
    val state: StateFlow<LikedAlbumsState> = _state.asStateFlow()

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
            _state.value = LikedAlbumsState(loadState = HomeFeedLoadState.Empty)
        } else {
            _state.value = LikedAlbumsState(loadState = HomeFeedLoadState.Loading)
            refresh()
        }
    }

    fun refresh() {
        if (currentUserId == null) {
            _state.value = LikedAlbumsState(loadState = HomeFeedLoadState.Empty)
            return
        }

        val capturedAuthGen = authGeneration
        val capturedLoadGen = ++loadGeneration
        _state.value = _state.value.copy(loadState = HomeFeedLoadState.Loading)

        scope.launch {
            when (val result = repository.loadLikedAlbums()) {
                is ApiResult.Success -> {
                    if (capturedAuthGen != authGeneration || capturedLoadGen != loadGeneration) {
                        return@launch
                    }
                    val albums = result.data
                    val keys = albums.mapNotNull { it.likeKey() }.toSet()
                    _state.value = LikedAlbumsState(
                        likedKeys = keys,
                        likedAlbums = albums,
                        loadState = if (albums.isEmpty()) {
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
                                result.apiMessage ?: "Não foi possível carregar os álbuns curtidos."
                            }
                        )
                    )
                }

                else -> {
                    if (capturedAuthGen != authGeneration || capturedLoadGen != loadGeneration) {
                        return@launch
                    }
                    _state.value = _state.value.copy(
                        loadState = HomeFeedLoadState.Error("Não foi possível carregar os álbuns curtidos.")
                    )
                }
            }
        }
    }

    fun toggleLike(album: RecommendedAlbumResponse) {
        if (currentUserId == null) {
            onFeedback("Entre na sua conta para curtir álbuns.")
            return
        }

        val key = album.likeKey()
        if (key == null) {
            onFeedback("Este álbum não pode ser curtido no momento.")
            return
        }

        val normalizedAlbum = normalizeAlbumForLike(album)
        val capturedAuthGen = authGeneration
        val version = (pendingVersionsByKey[key] ?: 0L) + 1L
        pendingVersionsByKey[key] = version

        val before = _state.value
        val wasLiked = key in before.likedKeys
        val previousIndex = before.likedAlbums.indexOfFirst { it.likeKey() == key }
        val previousAlbum = before.likedAlbums.getOrNull(previousIndex) ?: normalizedAlbum
        val optimisticLiked = !wasLiked

        applyAlbumState(key = key, album = normalizedAlbum, isLiked = optimisticLiked)

        scope.launch {
            when (val result = repository.toggleLikedAlbum(normalizedAlbum)) {
                is ApiResult.Success -> {
                    if (capturedAuthGen != authGeneration || pendingVersionsByKey[key] != version) {
                        return@launch
                    }
                    pendingVersionsByKey.remove(key)
                    applyAlbumState(
                        key = key,
                        album = previousAlbum,
                        isLiked = result.data.isLiked
                    )
                }

                else -> {
                    if (capturedAuthGen != authGeneration || pendingVersionsByKey[key] != version) {
                        return@launch
                    }
                    pendingVersionsByKey.remove(key)
                    applyAlbumState(
                        key = key,
                        album = previousAlbum,
                        isLiked = wasLiked,
                        preferredIndex = previousIndex
                    )
                    val message = when (result) {
                        is ApiResult.NetworkError -> "Sem conexão. Não foi possível atualizar a curtida do álbum."
                        is ApiResult.Timeout -> "A operação demorou demais. Tente novamente."
                        is ApiResult.InvalidResponse -> "Resposta inválida ao atualizar a curtida do álbum."
                        is ApiResult.HttpError -> if (result.code == 401) {
                            "Sua sessão expirou. Entre novamente."
                        } else {
                            result.apiMessage?.takeIf { it.isNotBlank() }
                                ?: "Não foi possível atualizar a curtida do álbum (HTTP ${result.code})."
                        }
                        else -> "Não foi possível atualizar a curtida do álbum."
                    }
                    onFeedback(message)
                }
            }
        }
    }

    private fun applyAlbumState(
        key: String,
        album: RecommendedAlbumResponse,
        isLiked: Boolean,
        preferredIndex: Int = 0
    ) {
        val current = _state.value
        val updatedKeys = if (isLiked) current.likedKeys + key else current.likedKeys - key
        val withoutAlbum = current.likedAlbums.filterNot { it.likeKey() == key }
        val updatedAlbums = if (isLiked) {
            val insertAt = preferredIndex.coerceIn(0, withoutAlbum.size)
            val mutable = withoutAlbum.toMutableList()
            mutable.add(insertAt, album)
            mutable
        } else {
            withoutAlbum
        }

        val updatedLoadState = when {
            updatedAlbums.isNotEmpty() -> HomeFeedLoadState.Success
            current.loadState is HomeFeedLoadState.Loading -> current.loadState
            current.loadState is HomeFeedLoadState.Error -> current.loadState
            else -> HomeFeedLoadState.Empty
        }

        _state.value = LikedAlbumsState(
            likedKeys = updatedKeys,
            likedAlbums = updatedAlbums,
            loadState = updatedLoadState
        )
    }
}
