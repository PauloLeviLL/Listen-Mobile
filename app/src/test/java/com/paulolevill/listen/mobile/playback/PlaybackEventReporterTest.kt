package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.HomeApi
import com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private open class FakeHomeApi : HomeApi {
    val recordedEvents = mutableListOf<RecordListeningEventRequest>()
    val recordedHistory = mutableListOf<YouTubeCatalogTrack>()
    var throwOnHistory = false
    var throwOnEvent: Exception? = null

    override suspend fun getHomeRecommendations() = com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse(
        shelves = emptyList(),
        albums = emptyList(),
        artists = emptyList()
    )

    override suspend fun getLikedTracks(): List<YouTubeCatalogTrack> = emptyList()

    override suspend fun getListeningHistory(): List<YouTubeCatalogTrack> = emptyList()

    override suspend fun recordListeningEvent(
        request: RecordListeningEventRequest
    ) {
        throwOnEvent?.let { throw it }
        recordedEvents.add(request)
    }

    override suspend fun recordRecommendationExposures(
        request: com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest,
        authorization: String?
    ): retrofit2.Response<Unit> = retrofit2.Response.success(204, Unit)

    override suspend fun recordListeningHistory(track: YouTubeCatalogTrack) {
        if (throwOnHistory) throw RuntimeException("sem rede")
        recordedHistory.add(track)
    }

    override suspend fun getPlayedPlaylists(): List<com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse> =
        emptyList()

    override suspend fun recordPlaylistPlay(playlistId: String) = Unit

    override suspend fun toggleLike(track: YouTubeCatalogTrack): com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse =
        com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse(track.externalId, true)

    override suspend fun getLikedAlbums(): List<com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse> =
        emptyList()

    override suspend fun toggleLikedAlbum(
        album: com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
    ): com.paulolevill.listen.mobile.data.remote.dto.AlbumLikeToggleResponse =
        com.paulolevill.listen.mobile.data.remote.dto.AlbumLikeToggleResponse(
            album.id,
            album.sourceProvider ?: "listen",
            album.sourceAlbumId ?: album.id,
            true
        )

    override suspend fun recordSearch(
        request: com.paulolevill.listen.mobile.data.remote.dto.SearchQueryLogRequest
    ) {
    }
}

private fun media3Item(
    mediaId: String = "local:1",
    title: String = "Faixa local",
    durationMs: Long = 200_000
): PlaybackQueueItem.Media3 {
    return PlaybackQueueItem.Media3(
        media = com.paulolevill.listen.mobile.playback.PlaybackMediaItem(
            mediaId = mediaId,
            modality = com.paulolevill.listen.mobile.playback.PlaybackModality.LOCAL,
            sourceUri = "android.resource://com.paulolevill.listen.mobile/1",
            title = title,
            durationMs = durationMs
        )
    )
}

private fun youTubeItem(
    provider: String = "youtube",
    externalId: String = "ext-1",
    videoId: String = "dQw4w9WgXcQ",
    title: String = "Faixa YouTube",
    durationMs: Long = 200_000
): PlaybackQueueItem.YouTube {
    return PlaybackQueueItem.YouTube(
        track = com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack(
            videoId = videoId,
            provider = provider,
            externalId = externalId,
            title = title,
            artist = "",
            album = "",
            artworkUrl = "",
            durationMs = durationMs
        )
    )
}

class PlaybackEventReporterTest {
    @Test
    fun reproducao_concluida_registra_historico_media3() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item()
        reporter.reportEnded(item, positionMs = 200_000, completed = true, sessionToken = 1)
        advanceUntilIdle()

        assertEquals(1, api.recordedHistory.size)
        assertEquals("local", api.recordedHistory.first().provider)
        assertEquals("1", api.recordedHistory.first().externalId)
        assertTrue(api.recordedEvents.first().completed)
    }

    @Test
    fun reproducao_concluida_registra_historico_youtube() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = youTubeItem()
        reporter.reportEnded(item, positionMs = 200_000, completed = true, sessionToken = 2)
        advanceUntilIdle()

        assertEquals(1, api.recordedHistory.size)
        assertEquals("youtube", api.recordedHistory.first().provider)
        assertEquals("ext-1", api.recordedHistory.first().externalId)
    }

    @Test
    fun reproducao_interrompida_com_progresso_suficiente_registra_historico() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item(durationMs = 200_000)
        reporter.reportEnded(item, positionMs = 35_000, completed = false, sessionToken = 3)
        advanceUntilIdle()

        assertEquals(1, api.recordedHistory.size)
        assertFalse(api.recordedEvents.first().completed)
        assertEquals(35, api.recordedEvents.first().listenedSeconds)
    }

    @Test
    fun reproducao_interrompida_sem_progresso_suficiente_nao_registra() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item(durationMs = 200_000)
        reporter.reportEnded(item, positionMs = 5_000, completed = false, sessionToken = 4)
        advanceUntilIdle()

        assertEquals(0, api.recordedHistory.size)
    }

    @Test
    fun faixa_curta_concluida_registra_mesmo_abaixo_de_30_segundos() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item(durationMs = 10_000)
        reporter.reportEnded(item, positionMs = 10_000, completed = true, sessionToken = 5)
        advanceUntilIdle()

        assertEquals(1, api.recordedHistory.size)
    }

    @Test
    fun mesmo_item_e_mesma_sessao_nao_duplica_interrupcao() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item()
        reporter.reportEnded(item, positionMs = 35_000, completed = false, sessionToken = 6)
        reporter.reportEnded(item, positionMs = 40_000, completed = false, sessionToken = 6)
        reporter.reportEnded(item, positionMs = 45_000, completed = false, sessionToken = 6)
        advanceUntilIdle()

        assertEquals(1, api.recordedHistory.size)
    }

    @Test
    fun mesmo_item_nova_sessao_pode_registrar_novamente() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item()
        reporter.reportEnded(item, positionMs = 35_000, completed = false, sessionToken = 7)
        reporter.reportEnded(item, positionMs = 200_000, completed = true, sessionToken = 8)
        advanceUntilIdle()

        assertEquals(2, api.recordedHistory.size)
        assertEquals(35, api.recordedEvents[0].listenedSeconds)
        assertFalse(api.recordedEvents[0].completed)
        assertTrue(api.recordedEvents[1].completed)
    }

    @Test
    fun falha_de_rede_nao_interrompe_fluxo_e_nao_registra() = runTest {
        val api = FakeHomeApi().apply { throwOnHistory = true }
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item()
        reporter.reportEnded(item, positionMs = 200_000, completed = true, sessionToken = 9)
        advanceUntilIdle()

        assertEquals(0, api.recordedHistory.size)
    }

    @Test
    fun falha_em_evento_de_recomendacao_nao_impede_historico() = runTest {
        val api = FakeHomeApi().apply { throwOnEvent = RuntimeException("recommendations failed") }
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item()
        reporter.reportEnded(item, positionMs = 200_000, completed = true, sessionToken = 11)
        advanceUntilIdle()

        assertEquals(0, api.recordedEvents.size)
        assertEquals(1, api.recordedHistory.size)
    }

    @Test
    fun conclusao_depois_de_pausa_registra_conclusao() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = this)
        val item = media3Item(durationMs = 200_000)
        reporter.reportEnded(item, positionMs = 35_000, completed = false, sessionToken = 10)
        reporter.reportEnded(item, positionMs = 200_000, completed = true, sessionToken = 10)
        advanceUntilIdle()

        assertEquals(2, api.recordedHistory.size)
        assertFalse(api.recordedEvents[0].completed)
        assertTrue(api.recordedEvents[1].completed)
    }
}
