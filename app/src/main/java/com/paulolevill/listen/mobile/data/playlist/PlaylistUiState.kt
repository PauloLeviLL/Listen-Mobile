package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack

/**
 * Estado da lista de playlists (padrão do projeto: HomeTrendingUiState).
 *
 * Idle é o estado transitório antes da resolução de autenticação;
 * Loading cobre Idle na interface.
 */
sealed interface PlaylistListUiState {

    data object Idle : PlaylistListUiState

    data object Loading : PlaylistListUiState

    data class Success(val playlists: List<Playlist>) : PlaylistListUiState

    data object Empty : PlaylistListUiState

    data class Error(val message: String) : PlaylistListUiState
}

/**
 * Estado do detalhe de uma playlist remota (faixas verdadeiras).
 * Playlists locais não têm detalhe remoto: permanecem em Idle.
 */
sealed interface PlaylistDetailUiState {

    data object Idle : PlaylistDetailUiState

    data object Loading : PlaylistDetailUiState

    data class Success(val tracks: List<YouTubeCatalogTrack>) : PlaylistDetailUiState

    data class Error(val message: String) : PlaylistDetailUiState
}