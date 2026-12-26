package com.paulolevill.listen.mobile.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeEmbedPlaybackProtocolTest {

    @Test
    fun eventsAreIgnoredBeforePlayerReadyAndAcceptedAfterReady() {
        val gate = YouTubeEmbedEventGate()
        gate.beginInitialization()
        val track = track()

        assertFalse(gate.canSendCommand())
        assertFalse(gate.accepts(event(track, gate.generation)))
        assertTrue(gate.markReady())
        val generation = gate.beginTrack(track)
        assertTrue(gate.canSendCommand())
        assertTrue(gate.accepts(event(track, generation)))
    }

    @Test
    fun eventsForOlderTrackAreIgnoredAfterReplacement() {
        val gate = YouTubeEmbedEventGate()
        gate.beginInitialization()
        gate.markReady()
        val first = track("first")
        val firstGeneration = gate.beginTrack(first)
        val second = track("second")
        val secondGeneration = gate.beginTrack(second)

        assertFalse(gate.accepts(event(first, firstGeneration)))
        assertFalse(gate.accepts(event(second, firstGeneration)))
        assertTrue(gate.accepts(event(second, secondGeneration)))
    }

    @Test
    fun releaseInvalidatesPendingEventsAndCommands() {
        val gate = YouTubeEmbedEventGate()
        gate.beginInitialization()
        gate.markReady()
        val track = track()
        val generation = gate.beginTrack(track)
        gate.release()

        assertFalse(gate.canSendCommand())
        assertFalse(gate.accepts(event(track, generation)))
        assertFalse(gate.markReady())
    }

    @Test
    fun initializationTimeoutAndFailureAreDistinguished() = runTest {
        val state = MutableStateFlow(YouTubeEmbedPlaybackState(
            status = YouTubeEmbedPlaybackStatus.INITIALIZING
        ))
        val timedOut = async { awaitYouTubeEmbedInitialization(state, timeoutMs = 100L) }
        advanceTimeBy(100L)
        runCurrent()
        assertEquals(YouTubeEmbedInitializationResult.TimedOut, timedOut.await())

        val failedState = MutableStateFlow(
            YouTubeEmbedPlaybackState(
                status = YouTubeEmbedPlaybackStatus.ERROR,
                error = YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.PAGE_LOAD_FAILED)
            )
        )
        assertEquals(
            YouTubeEmbedInitializationResult.Failed(failedState.value.error!!),
            awaitYouTubeEmbedInitialization(failedState, timeoutMs = 100L)
        )
    }

    @Test
    fun readyCompletesInitializationWait() = runTest {
        val state = MutableStateFlow(YouTubeEmbedPlaybackState(
            status = YouTubeEmbedPlaybackStatus.INITIALIZING
        ))
        val waiting = async { awaitYouTubeEmbedInitialization(state, timeoutMs = 500L) }
        runCurrent()
        state.value = YouTubeEmbedPlaybackState(status = YouTubeEmbedPlaybackStatus.READY)

        assertEquals(YouTubeEmbedInitializationResult.Ready, waiting.await())
    }

    @Test
    fun snapshotIdentityRejectsOldGenerationAndVideoIdsBeforeEvents() {
        val gate = YouTubeEmbedEventGate()
        gate.beginInitialization()
        assertTrue(gate.acceptsSnapshot(0L, null, null))
        assertFalse(gate.acceptsSnapshot(7L, null, null))
        assertFalse(gate.acceptsSnapshot(0L, "youtube:old", "dQw4w9WgXcQ"))

        assertTrue(gate.markReady())
        assertFalse(gate.acceptsSnapshot(0L, null, null))

        val current = track("current")
        val generation = gate.beginTrack(current)
        assertTrue(gate.acceptsSnapshot(generation, current.mediaId, current.videoId))
        assertFalse(gate.acceptsSnapshot(generation - 1L, current.mediaId, current.videoId))
        assertFalse(gate.acceptsSnapshot(generation, "youtube:old", current.videoId))
        assertFalse(gate.acceptsSnapshot(generation, current.mediaId, "M7lc1UVf-VE"))

        gate.release()
        assertFalse(gate.acceptsSnapshot(generation, current.mediaId, current.videoId))
    }

    @Test
    fun eventGateRejectsStaleMediaAndVideoIdsForCurrentGeneration() {
        val gate = YouTubeEmbedEventGate()
        gate.beginInitialization()
        gate.markReady()
        val current = track("current")
        val generation = gate.beginTrack(current)

        assertFalse(
            gate.accepts(
                event(current, generation).copy(mediaId = "youtube:old")
            )
        )
        assertFalse(
            gate.accepts(
                event(current, generation).copy(videoId = "M7lc1UVf-VE")
            )
        )
        assertTrue(gate.accepts(event(current, generation)))
    }

    @Test
    fun commandsDuringInitializationAreCoalescedAndBoundToStartedTrack() {
        val pending = YouTubeEmbedPendingCommands()
        pending.setPlayWhenReady(true)
        pending.setSeek(12_000L)
        pending.setSeek(25_000L)

        val bound = pending.bindTrack(4L, "youtube:first", "dQw4w9WgXcQ")
        assertEquals(true, bound.playWhenReady)
        assertEquals(25_000L, bound.seekPositionMs)
        assertEquals(4L, bound.generation)
        assertEquals("youtube:first", bound.mediaId)
        assertEquals("dQw4w9WgXcQ", bound.videoId)

        val taken = pending.take(4L, "youtube:first", "dQw4w9WgXcQ")
        assertEquals(bound, taken)
        assertNull(pending.take(4L, "youtube:first", "dQw4w9WgXcQ"))

        pending.setPlayWhenReady(false)
        pending.setPlayWhenReady(true)
        assertEquals(
            true,
            pending.bindTrack(4L, "youtube:first", "dQw4w9WgXcQ").playWhenReady
        )
    }

    @Test
    fun pendingCommandsFromPreviousTrackAreInvalidatedOnTrackSwitch() {
        val pending = YouTubeEmbedPendingCommands()
        pending.setPlayWhenReady(true, generation = 1L, mediaId = "youtube:first", videoId = "dQw4w9WgXcQ")
        pending.setSeek(9_000L, generation = 1L, mediaId = "youtube:first", videoId = "dQw4w9WgXcQ")

        val switched = pending.bindTrack(2L, "youtube:second", "M7lc1UVf-VE")
        assertNull(switched.playWhenReady)
        assertNull(switched.seekPositionMs)
        assertNull(pending.take(2L, "youtube:second", "M7lc1UVf-VE"))

        pending.setPlayWhenReady(true)
        assertEquals(
            true,
            pending.bindTrack(3L, "youtube:third", "dQw4w9WgXcQ").playWhenReady
        )
        pending.invalidateBound()
        assertNull(pending.take(3L, "youtube:third", "dQw4w9WgXcQ"))
    }

    @Test
    fun mediaSessionPlayWhenReadyRequiresRealPlaybackOrActiveLoading() {
        val activeTrack = track()
        assertTrue(
            isYouTubeSessionPlayWhenReady(
                YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.PLAYING),
                playWhenReadyIntent = false
            )
        )
        assertTrue(
            isYouTubeSessionPlayWhenReady(
                YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.BUFFERING),
                playWhenReadyIntent = false
            )
        )
        assertFalse(
            isYouTubeSessionPlayWhenReady(
                YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.PAUSED),
                playWhenReadyIntent = true
            )
        )
        assertFalse(
            isYouTubeSessionPlayWhenReady(
                YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.READY),
                playWhenReadyIntent = true
            )
        )
        assertFalse(
            isYouTubeSessionPlayWhenReady(
                YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.ERROR),
                playWhenReadyIntent = true
            )
        )
        assertTrue(
            isYouTubeSessionPlayWhenReady(
                YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.LOADING),
                playWhenReadyIntent = true
            )
        )
        assertFalse(
            isYouTubeSessionPlayWhenReady(
                YouTubeEmbedPlaybackState(null, YouTubeEmbedPlaybackStatus.LOADING),
                playWhenReadyIntent = true
            )
        )
        assertFalse(
            isYouTubeSessionPlayWhenReady(
                YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.INITIALIZING),
                playWhenReadyIntent = true
            )
        )
    }

    @Test
    fun mediaSessionIntentSyncsWhenAdapterEntersPausedEndedOrError() {
        val activeTrack = track()
        assertEquals(
            false,
            syncYouTubePlayWhenReadyIntent(
                currentIntent = true,
                state = YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.PAUSED)
            )
        )
        assertEquals(
            false,
            syncYouTubePlayWhenReadyIntent(
                currentIntent = true,
                state = YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.ENDED)
            )
        )
        assertEquals(
            false,
            syncYouTubePlayWhenReadyIntent(
                currentIntent = true,
                state = YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.ERROR)
            )
        )
        assertEquals(
            true,
            syncYouTubePlayWhenReadyIntent(
                currentIntent = false,
                state = YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.PLAYING)
            )
        )
        assertEquals(
            true,
            syncYouTubePlayWhenReadyIntent(
                currentIntent = true,
                state = YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.LOADING)
            )
        )
        assertEquals(
            false,
            syncYouTubePlayWhenReadyIntent(
                currentIntent = true,
                state = YouTubeEmbedPlaybackState(activeTrack, YouTubeEmbedPlaybackStatus.INITIALIZING)
            )
        )
    }

    private fun track(id: String = "catalog-1") = YouTubeEmbedTrack(
        videoId = "dQw4w9WgXcQ",
        provider = "youtube",
        externalId = id,
        title = "Título",
        artist = null,
        album = null,
        artworkUrl = null,
        durationMs = null
    )

    private fun event(track: YouTubeEmbedTrack, generation: Long) = YouTubeEmbedPlayerEvent(
        kind = "state",
        generation = generation,
        mediaId = track.mediaId,
        videoId = track.videoId,
        value = 1
    )
}
