package com.paulolevill.listen.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeEmbedPlaybackContractTest {

    @Test
    fun mapsIFramePlayerStatesToPlaybackStatuses() {
        assertEquals(YouTubeEmbedPlaybackStatus.READY, YouTubeEmbedPlaybackMapper.playerState(-1))
        assertEquals(YouTubeEmbedPlaybackStatus.ENDED, YouTubeEmbedPlaybackMapper.playerState(0))
        assertEquals(YouTubeEmbedPlaybackStatus.PLAYING, YouTubeEmbedPlaybackMapper.playerState(1))
        assertEquals(YouTubeEmbedPlaybackStatus.PAUSED, YouTubeEmbedPlaybackMapper.playerState(2))
        assertEquals(YouTubeEmbedPlaybackStatus.BUFFERING, YouTubeEmbedPlaybackMapper.playerState(3))
        assertEquals(YouTubeEmbedPlaybackStatus.READY, YouTubeEmbedPlaybackMapper.playerState(5))
        assertNull(YouTubeEmbedPlaybackMapper.playerState(99))
    }

    @Test
    fun mapsUnavailableAndEmbeddingDisabledErrorsToDistinctStatuses() {
        val unavailable = YouTubeEmbedPlaybackMapper.playerError(100)
        assertEquals(YouTubeEmbedPlaybackErrorKind.VIDEO_UNAVAILABLE, unavailable.kind)
        assertEquals(YouTubeEmbedPlaybackStatus.UNAVAILABLE, unavailable.status)
        assertEquals(100, unavailable.playerCode ?: -1)

        for (code in listOf(101, 150)) {
            val disabled = YouTubeEmbedPlaybackMapper.playerError(code)
            assertEquals(YouTubeEmbedPlaybackErrorKind.EMBED_DISABLED, disabled.kind)
            assertEquals(YouTubeEmbedPlaybackStatus.EMBED_DISABLED, disabled.status)
            assertEquals(code, disabled.playerCode ?: -1)
        }
    }

    @Test
    fun mapsInvalidIdClientIdentityAndOtherPlayerErrors() {
        assertEquals(
            YouTubeEmbedPlaybackErrorKind.INVALID_VIDEO_ID,
            YouTubeEmbedPlaybackMapper.playerError(2).kind
        )
        assertEquals(
            YouTubeEmbedPlaybackErrorKind.CLIENT_IDENTIFICATION_MISSING,
            YouTubeEmbedPlaybackMapper.playerError(153).kind
        )
        assertEquals(
            YouTubeEmbedPlaybackErrorKind.PLAYER_ERROR,
            YouTubeEmbedPlaybackMapper.playerError(5).kind
        )
    }

    @Test
    fun programmaticPlaybackBlockIsRepresentedExplicitly() {
        val error = YouTubeEmbedPlaybackMapper.programmaticPlaybackBlocked()

        assertEquals(
            YouTubeEmbedPlaybackErrorKind.PROGRAMMATIC_PLAYBACK_BLOCKED,
            error.kind
        )
        assertEquals(YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED, error.status)
        assertNull(error.playerCode)
    }

    @Test
    fun observableStateCarriesTrackIdentityPositionDurationAndTypedError() {
        val track = YouTubeEmbedTrack(
            videoId = "dQw4w9WgXcQ",
            provider = "youtube",
            externalId = "catalog-track-9",
            title = "Título",
            artist = "Artista",
            album = null,
            artworkUrl = null,
            durationMs = 180_000L
        )
        val error = YouTubeEmbedPlaybackMapper.playerError(101)
        val state = YouTubeEmbedPlaybackState(
            track = track,
            status = error.status,
            positionMs = 42_000L,
            durationMs = track.durationMs,
            error = error
        )

        assertEquals("youtube:catalog-track-9", state.track?.mediaId)
        assertEquals("dQw4w9WgXcQ", state.track?.videoId)
        assertEquals(YouTubeEmbedPlaybackStatus.EMBED_DISABLED, state.status)
        assertEquals(42_000L, state.positionMs)
        assertEquals(180_000L, state.durationMs)
        assertEquals(YouTubeEmbedPlaybackErrorKind.EMBED_DISABLED, state.error?.kind)
    }
}
