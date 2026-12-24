package com.paulolevill.listen.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PlaybackMediaItemTest {

    @Test
    fun youtubeEmbedCannotBeConvertedToExoPlayerMediaItem() {
        val item = playbackItem(
            modality = PlaybackModality.YOUTUBE_EMBED,
            sourceUri = null
        )

        assertThrows(IllegalArgumentException::class.java) { item.toMedia3Item() }
    }

    @Test
    fun unavailableSourceCannotBeConvertedToExoPlayerMediaItem() {
        val item = playbackItem(
            modality = PlaybackModality.UNAVAILABLE,
            sourceUri = null,
            unavailableReason = "Fonte indisponível"
        )

        val error = assertThrows(IllegalArgumentException::class.java) { item.toMedia3Item() }
        assertEquals("Fonte indisponível", error.message)
    }

    @Test
    fun localSourceRequiresAndroidResourceUri() {
        val item = playbackItem(
            modality = PlaybackModality.LOCAL,
            sourceUri = "https://example.test/audio.mp3"
        )

        assertThrows(IllegalArgumentException::class.java) { item.toMedia3Item() }
    }

    @Test
    fun explicitStreamSourceRequiresHttps() {
        val item = playbackItem(
            modality = PlaybackModality.LICENSED_STREAM,
            sourceUri = "http://example.test/audio.mp3"
        )

        assertThrows(IllegalArgumentException::class.java) { item.toMedia3Item() }
    }

    @Test
    fun mediaIdentityIsRequired() {
        val item = playbackItem(
            mediaId = " ",
            modality = PlaybackModality.LOCAL,
            sourceUri = "android.resource://com.paulolevill.listen.mobile/1"
        )

        assertThrows(IllegalArgumentException::class.java) { item.toMedia3Item() }
    }

    private fun playbackItem(
        mediaId: String = "track-1",
        modality: PlaybackModality,
        sourceUri: String?,
        unavailableReason: String? = null
    ) = PlaybackMediaItem(
        mediaId = mediaId,
        modality = modality,
        sourceUri = sourceUri,
        unavailableReason = unavailableReason
    )
}
