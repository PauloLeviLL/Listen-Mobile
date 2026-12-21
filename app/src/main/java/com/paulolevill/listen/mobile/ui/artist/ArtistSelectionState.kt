package com.paulolevill.listen.mobile.ui.artist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto

class ArtistSelectionState {
    var selectedArtist by mutableStateOf<ArtistCardDto?>(null)
        private set

    fun open(artist: ArtistCardDto) {
        selectedArtist = artist
    }

    fun close() {
        selectedArtist = null
    }
}
