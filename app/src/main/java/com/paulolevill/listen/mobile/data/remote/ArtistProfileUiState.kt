package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse

sealed interface ArtistProfileUiState {
    data object Idle : ArtistProfileUiState
    data object LoadingProfile : ArtistProfileUiState
    data class Error(val message: String) : ArtistProfileUiState
    data class ProfileLoaded(
        val profile: ArtistProfileResponse,
        val discography: DiscographyUiState
    ) : ArtistProfileUiState
}

sealed interface DiscographyUiState {
    data object Loading : DiscographyUiState
    data class Success(val albums: List<RecommendedAlbumResponse>) : DiscographyUiState
    data class Error(val message: String) : DiscographyUiState
}
