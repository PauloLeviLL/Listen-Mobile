package com.paulolevill.listen.mobile.ui.album

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse

class AlbumSelectionState {
    var selectedAlbum by mutableStateOf<RecommendedAlbumResponse?>(null)
        private set

    fun open(album: RecommendedAlbumResponse) {
        selectedAlbum = album
    }

    fun close() {
        selectedAlbum = null
    }
}
