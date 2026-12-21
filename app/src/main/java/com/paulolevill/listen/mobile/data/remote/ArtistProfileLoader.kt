package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

object ArtistProfileLoadResult {
    fun profileErrorMessage(result: ApiResult<*>): String {
        return when (result) {
            is ApiResult.Success -> "Não foi possível carregar o artista."
            is ApiResult.HttpError -> "Não foi possível carregar o perfil do artista."
            is ApiResult.NetworkError -> "Sem conexão com a internet."
            is ApiResult.Timeout -> "O carregamento do perfil demorou demais. Tente novamente."
            is ApiResult.InvalidResponse -> "Resposta inválida do servidor."
        }
    }

    fun discographyErrorMessage(result: ApiResult<*>): String {
        return when (result) {
            is ApiResult.Success -> "Não foi possível carregar a discografia."
            is ApiResult.HttpError -> "Não foi possível carregar a discografia."
            is ApiResult.NetworkError -> "Sem conexão com a internet."
            is ApiResult.Timeout -> "O carregamento da discografia demorou demais. Tente novamente."
            is ApiResult.InvalidResponse -> "Resposta inválida do servidor."
        }
    }

    fun discographyState(result: ApiResult<List<RecommendedAlbumResponse>>): DiscographyUiState {
        return when (result) {
            is ApiResult.Success -> DiscographyUiState.Success(result.data)
            else -> DiscographyUiState.Error(discographyErrorMessage(result))
        }
    }
}

suspend fun CatalogArtistRepository.loadArtistProfileUiState(name: String): ArtistProfileUiState {
    return coroutineScope {
        val profileDeferred = async { getArtistProfile(name) }
        val albumsDeferred = async { getArtistAlbums(name) }

        val profileResult = profileDeferred.await()
        val albumsResult = albumsDeferred.await()

        when (profileResult) {
            is ApiResult.Success -> ArtistProfileUiState.ProfileLoaded(
                profile = profileResult.data,
                discography = ArtistProfileLoadResult.discographyState(albumsResult)
            )

            else -> ArtistProfileUiState.Error(ArtistProfileLoadResult.profileErrorMessage(profileResult))
        }
    }
}

suspend fun CatalogArtistRepository.loadArtistDiscographyUiState(name: String): DiscographyUiState {
    return ArtistProfileLoadResult.discographyState(getArtistAlbums(name))
}
