package com.paulolevill.listen.mobile.data.lyrics

import com.paulolevill.listen.mobile.data.remote.dto.LyricLineDto

sealed interface LyricsUiState {

    data object Idle : LyricsUiState

    data object Loading : LyricsUiState

    data class Loaded(
        val found: Boolean,
        val synced: Boolean,
        val lines: List<LyricLineDto>
    ) : LyricsUiState

    data object Unavailable : LyricsUiState

    data class Error(val message: String) : LyricsUiState
}
