package com.paulolevill.listen.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueTest {

    @Test
    fun queueRejectsYoutubeEmbedAndInvalidSourcesInMedia3Items() {
        assertThrows(IllegalArgumentException::class.java) {
            PlaybackQueueItem.Media3(
                PlaybackMediaItem(
                    mediaId = "yt",
                    modality = PlaybackModality.YOUTUBE_EMBED,
                    sourceUri = null
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PlaybackQueueItem.Media3(
                PlaybackMediaItem(
                    mediaId = "local-invalid",
                    modality = PlaybackModality.LOCAL,
                    sourceUri = "https://example.test/audio.mp3"
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PlaybackQueueItem.Media3(
                PlaybackMediaItem(
                    mediaId = "unavailable",
                    modality = PlaybackModality.UNAVAILABLE,
                    sourceUri = null,
                    unavailableReason = "Indisponível"
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PlaybackQueueItem.YouTube(
                YouTubeEmbedTrack(
                    videoId = "curto",
                    provider = "youtube",
                    externalId = "track-1",
                    title = "Título",
                    artist = null,
                    album = null,
                    artworkUrl = null,
                    durationMs = null
                )
            )
        }
    }

    @Test
    fun queueKeepsStableUniqueIdentityForDuplicateContentAtMultiplePositions() {
        val first = media3Item("same", occurrence = "a")
        val duplicate = media3Item("same", occurrence = "a")
        val middle = youtubeItem("middle")

        val queue = PlaybackQueue()
        assertTrue(queue.replace(listOf(first, middle, duplicate), startIndex = 0))
        val ids = queue.items.map { it.itemId }
        assertEquals(3, ids.toSet().size)
        assertEquals("a", ids[0])
        assertEquals("a#2", ids[2])
        assertEquals(listOf("same", "same"), listOf(queue.items[0].mediaId, queue.items[2].mediaId))

        val keptId = queue.items[2].itemId
        val removal = queue.removeAt(0)
        assertTrue(removal?.wasCurrent == true)
        assertEquals(keptId, queue.items.last().itemId)
        assertEquals("same", queue.items.last().mediaId)
        assertEquals(listOf("youtube:middle", "same"), queue.items.map { it.mediaId })
    }

    @Test
    fun insertBeforeCurrentPreservesCurrentItemAndIndexShift() {
        val queue = PlaybackQueue()
        val first = media3Item("first")
        val second = youtubeItem("second")
        val inserted = youtubeItem("inserted")
        assertTrue(queue.replace(listOf(first, second), startIndex = 1))
        val currentBefore = queue.currentItem?.itemId

        assertTrue(queue.insert(0, inserted))

        assertEquals(currentBefore, queue.currentItem?.itemId)
        assertEquals(2, queue.currentIndex)
        assertEquals(
            listOf("youtube:inserted", "first", "youtube:second"),
            queue.items.map { it.mediaId }
        )
        assertFalse(queue.insert(10, media3Item("invalid-position")))
    }

    @Test
    fun removeAtAdjustsIndexAndClearsCurrentWhenEmpty() {
        val queue = PlaybackQueue()
        assertTrue(
            queue.replace(
                listOf(media3Item("one"), media3Item("two"), media3Item("three")),
                startIndex = 2
            )
        )
        assertEquals("three", queue.currentItem?.mediaId)

        val nonCurrent = queue.removeAt(0)
        assertFalse(nonCurrent?.wasCurrent == true)
        assertEquals("three", queue.currentItem?.mediaId)
        assertEquals(1, queue.currentIndex)

        val current = queue.removeAt(1)
        assertTrue(current?.wasCurrent == true)
        assertEquals("two", queue.currentItem?.mediaId)
        assertEquals(0, queue.currentIndex)

        val last = queue.removeAt(0)
        assertTrue(last?.wasCurrent == true)
        assertTrue(queue.items.isEmpty())
        assertEquals(PlaybackQueue.INDEX_NONE, queue.currentIndex)
        assertNull(queue.currentItem)
        assertNull(queue.removeAt(0))
    }

    private fun media3Item(mediaId: String, occurrence: String = mediaId) = PlaybackQueueItem.Media3(
        media = PlaybackMediaItem(
            mediaId = mediaId,
            modality = PlaybackModality.LOCAL,
            sourceUri = "android.resource://com.paulolevill.listen.mobile/1",
            title = "Título $mediaId",
            artist = "Artista",
            artworkUri = "https://image.example/$mediaId.jpg",
            durationMs = 120_000L
        ),
        itemId = occurrence
    )

    private fun youtubeItem(externalId: String) = PlaybackQueueItem.YouTube(
        track = YouTubeEmbedTrack(
            videoId = "dQw4w9WgXcQ",
            provider = "youtube",
            externalId = externalId,
            title = "Título $externalId",
            artist = "Artista",
            album = null,
            artworkUrl = "https://image.example/$externalId.jpg",
            durationMs = 90_000L
        )
    )
}
