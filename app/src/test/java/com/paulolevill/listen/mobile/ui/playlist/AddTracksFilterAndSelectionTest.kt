package com.paulolevill.listen.mobile.ui.playlist

import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AddTracksFilterAndSelectionTest {

    private val tracks = listOf(
        YouTubeCatalogTrack(provider = "youtube", externalId = "1", title = "Weird Fishes", artist = "Radiohead"),
        YouTubeCatalogTrack(provider = "youtube", externalId = "2", title = "Jigsaw Falling Into Place", artist = "Radiohead"),
        YouTubeCatalogTrack(provider = "deezer", externalId = "1", title = "Weird Fishes", artist = "Cover Band")
    )

    @Test
    fun `filterAddTrackCandidates retorna tudo quando consulta esta vazia`() {
        assertEquals(tracks, filterAddTrackCandidates(tracks, ""))
        assertEquals(tracks, filterAddTrackCandidates(tracks, "   "))
    }

    @Test
    fun `filterAddTrackCandidates filtra por titulo e artista ignorando maiusculas e espacos`() {
        assertEquals(
            listOf("youtube:2"),
            filterAddTrackCandidates(tracks, "  jigsaw  ").map { addTrackCandidateKey(it) }
        )
        assertEquals(
            listOf("youtube:1", "youtube:2"),
            filterAddTrackCandidates(tracks, "RADIOHEAD").map { addTrackCandidateKey(it) }
        )
        assertTrue(filterAddTrackCandidates(tracks, "inexistente").isEmpty())
    }

    @Test
    fun `addTrackCandidateKey separa provedores diferentes com mesmo externalId`() {
        assertNotEquals(
            addTrackCandidateKey(tracks[0]),
            addTrackCandidateKey(tracks[2])
        )
        assertEquals("youtube:1", addTrackCandidateKey(tracks[0].copy(provider = " YouTube ", externalId = " 1 ")))
    }

    @Test
    fun `AddTracksSubmitResult preserva contagens e chaves que falharam`() {
        val result = AddTracksSubmitResult(
            addedCount = 2,
            duplicateCount = 1,
            failedKeys = setOf("youtube:9"),
            errorMessage = "Sem conexão"
        )
        assertEquals(2, result.addedCount)
        assertEquals(1, result.duplicateCount)
        assertEquals(setOf("youtube:9"), result.failedKeys)
        assertEquals("Sem conexão", result.errorMessage)
    }

    @Test
    fun `toggleOrderedTrackSelection preserva ordem e move item remarcado para o final`() {
        var selection = emptyList<YouTubeCatalogTrack>()
        selection = toggleOrderedTrackSelection(selection, tracks[0])
        selection = toggleOrderedTrackSelection(selection, tracks[1])
        selection = toggleOrderedTrackSelection(selection, tracks[2])
        assertEquals(
            listOf("youtube:1", "youtube:2", "deezer:1"),
            selection.map { addTrackCandidateKey(it) }
        )

        // Desmarcar o primeiro e selecionar novamente deve coloca-lo no final.
        selection = toggleOrderedTrackSelection(selection, tracks[0])
        assertEquals(
            listOf("youtube:2", "deezer:1"),
            selection.map { addTrackCandidateKey(it) }
        )

        selection = toggleOrderedTrackSelection(selection, tracks[0])
        assertEquals(
            listOf("youtube:2", "deezer:1", "youtube:1"),
            selection.map { addTrackCandidateKey(it) }
        )
    }
}
