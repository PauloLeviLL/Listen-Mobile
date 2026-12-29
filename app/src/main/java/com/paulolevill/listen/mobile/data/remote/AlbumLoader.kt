package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse

object AlbumLoadResult {
    fun errorMessage(result: ApiResult<*>): String {
        return when (result) {
            is ApiResult.Success -> "Não foi possível carregar a tracklist do álbum."
            is ApiResult.HttpError -> "Não foi possível carregar a tracklist do álbum."
            is ApiResult.NetworkError -> "Sem conexão com a internet."
            is ApiResult.Timeout -> "O carregamento da tracklist demorou demais. Tente novamente."
            is ApiResult.InvalidResponse -> "Resposta inválida do servidor."
        }
    }

    fun albumState(result: ApiResult<AlbumTracklistResponse>): AlbumUiState {
        return when (result) {
            is ApiResult.Success -> {
                val tracklist = result.data
                if (tracklist.status == "empty" || tracklist.tracks.isEmpty()) {
                    AlbumUiState.Empty
                } else {
                    AlbumUiState.Loaded(tracklist)
                }
            }

            else -> AlbumUiState.Error(errorMessage(result))
        }
    }
}

suspend fun CatalogAlbumRepository.loadAlbumUiState(
    provider: String,
    albumId: String,
    artist: String,
    album: String
): AlbumUiState {
    return AlbumLoadResult.albumState(this.getAlbumTracks(provider, albumId, artist, album))
}
