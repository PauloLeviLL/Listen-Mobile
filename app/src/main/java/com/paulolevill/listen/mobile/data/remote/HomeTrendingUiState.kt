package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi

sealed interface HomeTrendingUiState {
    data object Idle : HomeTrendingUiState
    data object Loading : HomeTrendingUiState
    data class Success(val tracks: List<RecommendedTrackUi>) : HomeTrendingUiState
    data object Empty : HomeTrendingUiState
    data class Error(val message: String) : HomeTrendingUiState
}

object HomeTrendingLoadResult {
    fun errorMessage(result: ApiResult<*>): String {
        return when (result) {
            is ApiResult.Success -> "Não foi possível carregar as tendências."
            is ApiResult.HttpError -> "Não foi possível carregar as tendências."
            is ApiResult.NetworkError -> "Sem conexão com a internet."
            is ApiResult.Timeout -> "O carregamento das tendências demorou demais. Tente novamente."
            is ApiResult.InvalidResponse -> "Resposta inválida do servidor."
        }
    }

    fun state(result: ApiResult<List<YouTubeCatalogTrack>>): HomeTrendingUiState {
        return when (result) {
            is ApiResult.Success -> {
                val tracks = result.data
                if (tracks.isEmpty()) {
                    HomeTrendingUiState.Empty
                } else {
                    HomeTrendingUiState.Success(tracks.toRecommendedTracksUi())
                }
            }

            else -> HomeTrendingUiState.Error(errorMessage(result))
        }
    }
}

internal fun YouTubeCatalogTrack.toRecommendedTrackUi(): RecommendedTrackUi {
    return RecommendedTrackUi(
        id = externalId,
        title = title,
        artist = artist,
        cover = null,
        provider = provider,
        externalId = externalId,
        album = album,
        durationSeconds = durationSeconds,
        artworkUrl = artworkUrl
    )
}

internal fun RecommendedTrackUi.toCatalogTrack(): YouTubeCatalogTrack = YouTubeCatalogTrack(
    provider = provider.orEmpty(),
    externalId = externalId,
    title = title,
    artist = artist,
    album = album,
    durationSeconds = durationSeconds,
    artworkUrl = artworkUrl
)

internal fun List<YouTubeCatalogTrack>.toRecommendedTracksUi(): List<RecommendedTrackUi> {
    return map { it.toRecommendedTrackUi() }
}

suspend fun CatalogHomeRepository.loadHomeTrendingUiState(): HomeTrendingUiState {
    return HomeTrendingLoadResult.state(getTrending())
}
