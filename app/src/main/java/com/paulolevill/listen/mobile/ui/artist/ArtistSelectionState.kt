package com.paulolevill.listen.mobile.ui.artist

import androidx.compose.runtime.mutableStateOf
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto

class ArtistSelectionState {
    private val _backStack = mutableStateOf(emptyList<ArtistCardDto>())
    val backStack: List<ArtistCardDto> get() = _backStack.value
    val selectedArtist: ArtistCardDto? get() = _backStack.value.lastOrNull()

    fun open(artist: ArtistCardDto) {
        if (_backStack.value.lastOrNull() != artist) {
            _backStack.value = _backStack.value + artist
        }
    }

    fun back() {
        if (_backStack.value.size > 1) {
            _backStack.value = _backStack.value.dropLast(1)
        } else {
            _backStack.value = emptyList()
        }
    }

    fun close() {
        _backStack.value = emptyList()
    }
}
