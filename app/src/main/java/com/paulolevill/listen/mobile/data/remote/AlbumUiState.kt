package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse

sealed interface AlbumUiState {
    data object Idle : AlbumUiState
    data object Loading : AlbumUiState
    data class Loaded(val tracklist: AlbumTracklistResponse) : AlbumUiState
    data object Empty : AlbumUiState
    data class Error(val message: String) : AlbumUiState
}
