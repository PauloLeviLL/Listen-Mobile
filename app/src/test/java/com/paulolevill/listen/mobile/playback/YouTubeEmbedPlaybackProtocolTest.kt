package com.paulolevill.listen.mobile.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
