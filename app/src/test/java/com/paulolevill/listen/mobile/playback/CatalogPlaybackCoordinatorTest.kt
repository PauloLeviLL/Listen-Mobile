package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import java.time.Instant
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CatalogPlaybackCoordinatorTest {

    private val now = Instant.parse("2026-01-01T00:00:00Z")

    @Test
    fun licensedStreamStartsWithValidatedSourceAndOriginalMetadata() = runTest {
        var request: PlaybackResolveRequest? = null
        var submitted: PlaybackMediaItem? = null
        val coordinator = CatalogPlaybackCoordinator(
            resolve = { value ->
                request = value
                success(
                    modality = "LICENSED STREAM",
                    streamUrl = "https://audio.example/track.m4a",
                    expiresAtUtc = "2026-01-01T01:00:00Z"
                )
            },
            now = { now }
        )

        val result = coordinator.select(track()) {
            submitted = it
            it.validateSourceUri().isNotBlank()
        }

        assertTrue(result is CatalogPlaybackResult.Started)
        assertEquals("youtube", request?.provider)
        assertEquals("track-1", request?.externalId)
        assertNull("Legacy catalog URL must not be sent as source evidence", request?.streamUrl)
        assertEquals("Track title", request?.title)
        assertEquals("Artist", request?.artist)
        assertEquals("Album", request?.album)
        assertEquals(215.0, request?.durationSeconds ?: -1.0, 0.0)
        assertEquals("youtube:track-1", submitted?.mediaId)
        assertEquals(PlaybackModality.LICENSED_STREAM, submitted?.modality)
        assertEquals("https://audio.example/track.m4a", submitted?.sourceUri)
        assertEquals("Track title", submitted?.title)
        assertEquals("Artist", submitted?.artist)
        assertEquals("Album", submitted?.album)
        assertEquals("https://image.example/cover.jpg", submitted?.artworkUri)
        assertEquals(215_000L, submitted?.durationMs)
    }

    @Test
    fun localResolutionRequiresAndPreservesCompatibleLocalSource() = runTest {
        var submitted: PlaybackMediaItem? = null
        val coordinator = coordinatorFor(
            success(
                modality = "LOCAL",
                streamUrl = "android.resource://com.paulolevill.listen.mobile/123"
            )
        )

        val result = coordinator.select(track()) {
            submitted = it
            true
        }

        assertTrue(result is CatalogPlaybackResult.Started)
        assertEquals(PlaybackModality.LOCAL, submitted?.modality)
        assertEquals("android.resource://com.paulolevill.listen.mobile/123", submitted?.sourceUri)
    }

    @Test
    fun youtubeEmbedIsReturnedAsEmbedOnlyAndNeverSubmittedToQueue() = runTest {
        var submitted = false
        val result = coordinatorFor(
            success(modality = "YOUTUBE EMBED", embedVideoId = "dQw4w9WgXcQ")
        ).select(track()) {
            submitted = true
            true
        }

        assertTrue(result is CatalogPlaybackResult.EmbedOnly)
        val embed = result as CatalogPlaybackResult.EmbedOnly
        assertEquals("dQw4w9WgXcQ", embed.videoId)
        assertEquals("youtube", embed.track.provider)
        assertEquals("track-1", embed.track.externalId)
        assertEquals("youtube:track-1", embed.mediaId)
        assertEquals("Track title", embed.track.title)
        assertEquals("Artist", embed.track.artist)
        assertEquals("Album", embed.track.album)
        assertEquals("https://image.example/cover.jpg", embed.track.artworkUrl)
        assertEquals(215_000L, embed.track.durationMs)
        assertFalse(submitted)
    }

    @Test
    fun embedOnlyLeavesUnavailableCatalogMetadataOptional() = runTest {
        val sparseTrack = YouTubeCatalogTrack(
            provider = " youtube ",
            externalId = " track-2 ",
            title = "",
            artist = " ",
            album = "",
            durationSeconds = 0,
            artworkUrl = "",
            streamUrl = "https://legacy.example/catalog-stream/track-2"
        )
        val result = coordinatorFor(
            success(
                modality = "YOUTUBE EMBED",
                externalId = "track-2",
                embedVideoId = "dQw4w9WgXcQ"
            )
        ).select(sparseTrack) {
            fail("EmbedOnly must not be submitted to the ExoPlayer queue")
            false
        }

        val embed = result as CatalogPlaybackResult.EmbedOnly
        assertEquals("youtube", embed.track.provider)
        assertEquals("track-2", embed.track.externalId)
        assertEquals("youtube:track-2", embed.mediaId)
        assertNull(embed.track.title)
        assertNull(embed.track.artist)
        assertNull(embed.track.album)
        assertNull(embed.track.artworkUrl)
        assertNull(embed.track.durationMs)
    }

    @Test
    fun unavailablePreservesReasonAndDoesNotReplaceExistingQueue() = runTest {
        val existingQueue = mutableListOf("current-playing-item")
        val result = coordinatorFor(
            success(
                available = false,
                modality = "UNAVAILABLE",
                reason = "Nenhuma fonte autorizada."
            )
        ).select(track()) {
            existingQueue.clear()
            existingQueue += it.mediaId
            true
        }

        assertEquals(CatalogPlaybackResult.Unavailable("Nenhuma fonte autorizada."), result)
        assertEquals(listOf("current-playing-item"), existingQueue)
    }

    @Test
    fun missingUrlAndIncompatibleOrExpiredSourcesAreRejected() = runTest {
        val cases = listOf(
            success(modality = "LICENSED STREAM", streamUrl = null),
            success(modality = "LICENSED STREAM", streamUrl = "ftp://audio.example/file"),
            success(modality = "LICENSED STREAM", streamUrl = "https://audio.example/file", expiresAtUtc = "not-a-date"),
            success(modality = "LICENSED STREAM", streamUrl = "https://audio.example/file", expiresAtUtc = "2025-12-31T23:59:59Z"),
            success(modality = "LOCAL", streamUrl = "https://audio.example/file")
        )

        for (response in cases) {
            var submitted = false
            val result = coordinatorFor(response).select(track()) {
                submitted = true
                true
            }
            assertEquals(CatalogPlaybackResult.Failed(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE), result)
            assertFalse(submitted)
        }
    }

    @Test
    fun invalidIdentityAndUnknownModalityAreRejected() = runTest {
        val responses = listOf(
            success(modality = "LICENSED STREAM", streamUrl = "https://audio.example/file", externalId = "other-id"),
            success(modality = "LICENSED STREAM", streamUrl = "https://audio.example/file", provider = "deezer"),
            success(modality = "UNRECOGNIZED")
        )

        for (response in responses) {
            val result = coordinatorFor(response).select(track()) { true }
            assertEquals(CatalogPlaybackResult.Failed(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE), result)
        }
    }

    @Test
    fun responseAvailabilityMustMatchItsModality() = runTest {
        val result = coordinatorFor(success(available = false, modality = "YOUTUBE EMBED", embedVideoId = "dQw4w9WgXcQ"))
            .select(track()) { true }

        assertEquals(CatalogPlaybackResult.Failed(CatalogPlaybackResult.FailureKind.INVALID_RESPONSE), result)
    }

    @Test
    fun httpNetworkTimeoutAndInvalidResponseFailuresDoNotTouchQueue() = runTest {
        val failures = listOf(
            ApiResult.HttpError(503, "HTTP error"),
            ApiResult.NetworkError("network"),
            ApiResult.Timeout("timeout"),
            ApiResult.InvalidResponse("invalid")
        )
        val expected = listOf(
            CatalogPlaybackResult.FailureKind.HTTP,
            CatalogPlaybackResult.FailureKind.NETWORK,
            CatalogPlaybackResult.FailureKind.TIMEOUT,
            CatalogPlaybackResult.FailureKind.INVALID_RESPONSE
        )
        val existingQueue = mutableListOf("playing")

        failures.forEachIndexed { index, failure ->
            val result = CatalogPlaybackCoordinator(
                resolve = { failure },
                now = { now }
            ).select(track()) {
                existingQueue.clear()
                existingQueue += it.mediaId
                true
            }
            assertEquals(CatalogPlaybackResult.Failed(expected[index], (failure as? ApiResult.HttpError)?.code), result)
            assertEquals(listOf("playing"), existingQueue)
        }
    }

    @Test
    fun cancellationIsPropagated() = runTest {
        val coordinator = CatalogPlaybackCoordinator(
            resolve = { throw CancellationException("cancelled") },
            now = { now }
        )
        val error = runCatching { coordinator.select(track()) { true } }.exceptionOrNull()

        assertTrue(error is CancellationException)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun lateResolutionAfterNewerSelectionDoesNotStartOldTrack() = runTest {
        val oldResponse = CompletableDeferred<ApiResult<PlaybackResolutionResponse>>()
        val coordinator = CatalogPlaybackCoordinator(
            resolve = { request ->
                if (request.externalId == "old") oldResponse.await()
                else success(
                    modality = "LICENSED STREAM",
                    externalId = request.externalId,
                    streamUrl = "https://audio.example/new"
                )
            },
            now = { now }
        )
        val submitted = mutableListOf<String>()
        val oldTrack = track("old")
        val oldSelection = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.select(oldTrack) { submitted += it.mediaId; true }
        }

        val newResult = coordinator.select(track("new")) { submitted += it.mediaId; true }
        oldResponse.complete(success(
            modality = "LICENSED STREAM",
            externalId = "old",
            streamUrl = "https://audio.example/old"
        ))
        runCurrent()

        assertTrue(newResult is CatalogPlaybackResult.Started)
        assertEquals(CatalogPlaybackResult.Superseded, oldSelection.await())
        assertEquals(listOf("youtube:new"), submitted)
    }

    @Test
    fun invalidTrackIsNotSentToResolver() = runTest {
        var requests = 0
        val coordinator = CatalogPlaybackCoordinator(
            resolve = { requests++; success(modality = "YOUTUBE EMBED", embedVideoId = "dQw4w9WgXcQ") },
            now = { now }
        )

        val result = coordinator.select(track(provider = " ")) { true }

        assertEquals(CatalogPlaybackResult.Failed(CatalogPlaybackResult.FailureKind.INVALID_TRACK), result)
        assertEquals(0, requests)
    }

    private fun coordinatorFor(
        response: ApiResult.Success<PlaybackResolutionResponse>
    ) = CatalogPlaybackCoordinator(
        resolve = { response },
        now = { now }
    )

    private fun track(externalId: String = "track-1", provider: String = "youtube") = YouTubeCatalogTrack(
        provider = provider,
        externalId = externalId,
        title = "Track title",
        artist = "Artist",
        album = "Album",
        durationSeconds = 215,
        artworkUrl = "https://image.example/cover.jpg",
        streamUrl = "https://legacy.example/catalog-stream/track-1"
    )

    private fun success(
        available: Boolean = true,
        modality: String,
        provider: String = "youtube",
        externalId: String = "track-1",
        streamUrl: String? = null,
        embedVideoId: String? = null,
        expiresAtUtc: String? = null,
        reason: String? = null
    ) = ApiResult.Success(
        PlaybackResolutionResponse(
            provider = provider,
            externalId = externalId,
            available = available,
            modality = modality,
            streamUrl = streamUrl,
            embedVideoId = embedVideoId,
            expiresAtUtc = expiresAtUtc,
            reason = reason
        )
    )
}
