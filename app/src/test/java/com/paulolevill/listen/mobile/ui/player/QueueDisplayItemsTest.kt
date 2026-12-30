package com.paulolevill.listen.mobile.ui.player

import com.paulolevill.listen.mobile.playback.PlaybackQueue
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueDisplayItemsTest {

    private fun ytItem(
        id: String,
        title: String,
        artist: String = "Artist",
        sourcePlaylistId: String? = null
    ) = PlaybackQueueItem.YouTube(
        track = YouTubeEmbedTrack(
            provider = "youtube",
            externalId = id,
            videoId = id,
            title = title,
            artist = artist,
            album = "",
            artworkUrl = "https://img.example/$id.jpg",
            durationMs = 180_000L
        ),
        sourcePlaylistId = sourcePlaylistId
    )

    @Test
    fun emptyQueueReturnsEmptyDisplayList() {
        val result = buildQueueDisplayItemsFromGlobal(emptyList(), PlaybackQueue.INDEX_NONE)
        assertTrue(result.isEmpty())
    }

    @Test
    fun marksCurrentTrackAndPreservesOrderAndIndices() {
        val items = listOf(
            ytItem("dQw4w9WgXcQ", "First", sourcePlaylistId = "pl-1"),
            ytItem("9bZkp7q19f0", "Second", sourcePlaylistId = "pl-1"),
            ytItem("3JZ_D3ELwOQ", "Third", sourcePlaylistId = null)
        )

        val display = buildQueueDisplayItemsFromGlobal(items, activeIndex = 1)
        assertEquals(listOf("First", "Second", "Third"), display.map { it.title })
        assertEquals(listOf(0, 1, 2), display.map { it.queueIndex })
        assertEquals(listOf(false, true, false), display.map { it.isCurrent })
    }

    @Test
    fun queueReplacementRemovesOldItemsAndUpdatesActiveTrack() {
        val queue = PlaybackQueue()
        val oldList = listOf(ytItem("dQw4w9WgXcQ", "Old Track"))
        val newList = listOf(ytItem("9bZkp7q19f0", "New One"), ytItem("3JZ_D3ELwOQ", "New Two"))

        assertTrue(queue.replace(oldList, 0))
        assertTrue(queue.replace(newList, 0))

        val display = buildQueueDisplayItemsFromGlobal(queue.items, queue.currentIndex)
        assertEquals(listOf("New One", "New Two"), display.map { it.title })
        assertTrue(display[0].isCurrent)
        assertTrue(display.none { it.title == "Old Track" })
    }
}
