package com.paulolevill.listen.mobile.ui.search

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.CatalogSearchRepository
import com.paulolevill.listen.mobile.data.remote.CatalogSearchStreamEvent
import com.paulolevill.listen.mobile.data.remote.CatalogSearchUiState
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.remote.reduceCatalogSearchStreamEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets

class SearchStreamIntegrationTest {

    private fun track(id: String, title: String = id) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = id,
        title = title,
        artist = "Artist",
        album = "Album",
        durationSeconds = 180,
        artworkUrl = "",
        streamUrl = ""
    )

    private fun album(id: String) = RecommendedAlbumResponse(
        id = id,
        title = "Album $id",
        artist = "Artist",
        artworkUrl = "",
        trackCount = 10,
        tracks = emptyList()
    )

    private fun artist(id: String) = ArtistCardDto(
        id = id,
        name = "Artist $id",
        subtitle = "Artista",
        avatarUrl = ""
    )

    @Test
    fun reducerUpdatesCategoriesIndependentlyAndDeduplicatesTracks() {
        var state = CatalogSearchOverviewResponse(query = "radiohead")

        state = reduceCatalogSearchStreamEvent(
            state,
            CatalogSearchStreamEvent.Tracks(listOf(track("aaa0000001A"), track("aaa0000001A")))
        )
        assertEquals(1, state.tracks.size)
        assertTrue(state.albums.isEmpty())
        assertTrue(state.artists.isEmpty())

        state = reduceCatalogSearchStreamEvent(
            state,
            CatalogSearchStreamEvent.Albums(listOf(album("al1")))
        )
        assertEquals(1, state.tracks.size)
        assertEquals(1, state.albums.size)

        state = reduceCatalogSearchStreamEvent(
            state,
            CatalogSearchStreamEvent.Artists(listOf(artist("ar1")))
        )
        assertEquals(1, state.tracks.size)
        assertEquals(1, state.albums.size)
        assertEquals(1, state.artists.size)

        // Progressive artists update preserves tracks & albums.
        state = reduceCatalogSearchStreamEvent(
            state,
            CatalogSearchStreamEvent.Artists(listOf(artist("ar1"), artist("ar2")))
        )
        assertEquals(1, state.tracks.size)
        assertEquals(1, state.albums.size)
        assertEquals(2, state.artists.size)
    }

    @Test
    fun searchStreamDoesNotCloseBeforeEofAfterDoneAndIgnoresPostDoneCategoryEvents() = runBlocking {
        val ssePayload = buildString {
            append("event: tracks\n")
            append("data: [{\"provider\":\"youtube\",\"externalId\":\"aaa0000001A\",\"title\":\"T1\",\"artist\":\"A\",\"album\":\"\",\"durationSeconds\":100,\"artworkUrl\":\"\",\"streamUrl\":\"\"}]\n\n")
            append("event: done\n")
            append("data: {\"query\":\"q\"}\n\n")
            append("event: tracks\n")
            append("data: [{\"provider\":\"youtube\",\"externalId\":\"bbb0000002A\",\"title\":\"Late\",\"artist\":\"A\",\"album\":\"\",\"durationSeconds\":100,\"artworkUrl\":\"\",\"streamUrl\":\"\"}]\n\n")
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/event-stream; charset=utf-8")
                    .body(ssePayload.toResponseBody("text/event-stream".toMediaType()))
                    .build()
            })
            .build()

        val repo = CatalogSearchRepository(httpClient = client, baseUrl = "https://api.test/")
        val events = repo.searchStream("q").toList()

        assertEquals(2, events.size)
        assertTrue(events[0] is CatalogSearchStreamEvent.Tracks)
        assertEquals(CatalogSearchStreamEvent.Done("q"), events[1])
    }

    @Test
    fun cancellingStreamCollectorCancelsOkHttpCall() = runBlocking {
        val pipedIn = PipedInputStream()
        val pipedOut = PipedOutputStream(pipedIn)
        val firstEventReceived = CompletableDeferred<Unit>()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/event-stream; charset=utf-8")
                    .body(
                        object : okhttp3.ResponseBody() {
                            override fun contentType() = "text/event-stream".toMediaType()
                            override fun contentLength() = -1L
                            override fun source(): okio.BufferedSource =
                                pipedIn.source().buffer()
                        }
                    )
                    .build()
            })
            .build()

        val repo = CatalogSearchRepository(httpClient = client, baseUrl = "https://api.test/")
        val job = launch {
            repo.searchStream("q").collect { event ->
                if (event is CatalogSearchStreamEvent.Tracks) {
                    firstEventReceived.complete(Unit)
                }
            }
        }

        val chunk = "event: tracks\ndata: []\n\n".toByteArray(StandardCharsets.UTF_8)
        pipedOut.write(chunk)
        pipedOut.flush()
        firstEventReceived.await()

        job.cancel()
        pipedOut.close()
        job.join()

        assertTrue(job.isCancelled)
    }

    @Test
    fun executeParallelSearchPreservesUsersWhileProgressiveCatalogEmits() = runBlocking {
        val emittedCatalog = mutableListOf<CatalogSearchUiState>()
        var emittedUsers: List<PublicUserResponse>? = null

        executeParallelSearch(
            query = "radiohead",
            currentUsername = "me",
            searchUsers = {
                ApiResult.Success(
                    UserSearchResponse(
                        listOf(
                            PublicUserResponse("alice", "Alice", null, 0, 0),
                            PublicUserResponse("me", "Me", null, 0, 0)
                        )
                    )
                )
            },
            performCatalogSearch = { CatalogSearchUiState.Empty },
            onUsersResult = { emittedUsers = it },
            onCatalogResult = { emittedCatalog.add(it) },
            performCatalogSearchProgressively = { q, emit ->
                emit(CatalogSearchUiState.Success(CatalogSearchOverviewResponse(q, tracks = listOf(track("aaa0000001A")))))
                emit(CatalogSearchUiState.Success(CatalogSearchOverviewResponse(q, tracks = listOf(track("aaa0000001A")), albums = listOf(album("al1")))))
            }
        )

        assertEquals(listOf("alice"), emittedUsers?.map { it.username })
        assertEquals(2, emittedCatalog.size)
        assertEquals(1, (emittedCatalog[0] as CatalogSearchUiState.Success).data.tracks.size)
        assertEquals(1, (emittedCatalog[1] as CatalogSearchUiState.Success).data.albums.size)
    }
}
