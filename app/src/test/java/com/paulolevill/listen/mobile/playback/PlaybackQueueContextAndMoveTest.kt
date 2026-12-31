package com.paulolevill.listen.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueContextAndMoveTest {

    private fun ytItem(
        id: String,
        title: String = "Song $id",
        sourcePlaylistId: String? = null
    ) = PlaybackQueueItem.YouTube(
        track = YouTubeEmbedTrack(
            provider = "youtube",
            externalId = id,
            videoId = id,
            title = title,
            artist = "Artist",
            album = "",
            artworkUrl = "",
            durationMs = 180_000L
        ),
        sourcePlaylistId = sourcePlaylistId
    )

    @Test
    fun resolveShelfContextTypeUsesStableIdNotTitle() {
        assertEquals(
            PlaybackQueueContextType.DISCOVERY_RADAR,
            resolveShelfContextType(RECOMMENDATION_SHELF_ID_DISCOVERY_RADAR)
        )
        assertEquals(
            PlaybackQueueContextType.DISCOVERY_RADAR,
            resolveShelfContextType("  DISCOVERY-WEEKLY  ")
        )
        assertEquals(
            PlaybackQueueContextType.MIX,
            resolveShelfContextType(RECOMMENDATION_SHELF_ID_DAILY_MIX)
        )
        assertNull(resolveShelfContextType("unknown-shelf"))
        assertNull(resolveShelfContextType(""))
    }

    @Test
    fun shuffleIsOnlyAllowedForPlaylistContext() {
        val albumCtx = PlaybackQueueContext(PlaybackQueueContextType.ALBUM, shuffleEnabled = true).normalized()
        val mixCtx = PlaybackQueueContext(PlaybackQueueContextType.MIX, shuffleEnabled = true).normalized()
        val discoveryCtx = PlaybackQueueContext(PlaybackQueueContextType.DISCOVERY_RADAR, shuffleEnabled = true).normalized()
        val playlistCtx = PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = "pl-1", shuffleEnabled = true).normalized()

        assertFalse(albumCtx.shuffleEnabled)
        assertFalse(mixCtx.shuffleEnabled)
        assertFalse(discoveryCtx.shuffleEnabled)
        assertTrue(playlistCtx.shuffleEnabled)
    }

    @Test
    fun playlistShuffleKeepsCurrentTrackAndRestoresSequentialOrderWithoutDuplicates() {
        val queue = PlaybackQueue()
        val items = listOf(
            ytItem("dQw4w9WgXcQ", "A", sourcePlaylistId = "pl-1"),
            ytItem("9bZkp7q19f0", "B", sourcePlaylistId = "pl-1"),
            ytItem("3JZ_D3ELwOQ", "C", sourcePlaylistId = "pl-1"),
            ytItem("kJQP7kiw5Fk", "D", sourcePlaylistId = "pl-1")
        )
        val ctx = PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = "pl-1", shuffleEnabled = false)

        assertTrue(queue.replace(items, startIndex = 1, context = ctx))
        assertEquals("B", queue.currentItem?.title)

        // Activate shuffle with deterministic reversal of remaining tracks.
        assertTrue(queue.setPlaylistShuffle(true) { it.reversed() })
        assertTrue(queue.context.effectiveShuffleEnabled)
        assertEquals(0, queue.currentIndex)
        assertEquals("B", queue.currentItem?.title)
        assertEquals(listOf("B", "D", "C", "A"), queue.items.map { it.title })
        assertEquals(4, queue.items.map { it.itemId }.toSet().size)

        // Deactivate shuffle restores original sequential order and keeps B as current.
        assertTrue(queue.setPlaylistShuffle(false))
        assertFalse(queue.context.effectiveShuffleEnabled)
        assertEquals(listOf("A", "B", "C", "D"), queue.items.map { it.title })
        assertEquals(1, queue.currentIndex)
        assertEquals("B", queue.currentItem?.title)
    }

    @Test
    fun playlistShuffleRejectsNonPlaylistContexts() {
        val queue = PlaybackQueue()
        val items = listOf(ytItem("dQw4w9WgXcQ", "A"), ytItem("9bZkp7q19f0", "B"))
        assertTrue(queue.replace(items, 0, PlaybackQueueContext(PlaybackQueueContextType.ALBUM)))

        assertFalse(queue.setPlaylistShuffle(true))
        assertFalse(queue.context.effectiveShuffleEnabled)
    }

    @Test
    fun moveItemUpAndDownUpdatesOrderAndPreservesCurrentIndexAndMetadata() {
        val queue = PlaybackQueue()
        val a = ytItem("dQw4w9WgXcQ", "A", sourcePlaylistId = "pl-1")
        val b = ytItem("9bZkp7q19f0", "B", sourcePlaylistId = "pl-1")
        val c = ytItem("3JZ_D3ELwOQ", "C", sourcePlaylistId = "pl-2")
        val ctx = PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = "pl-1", shuffleEnabled = false)

        assertTrue(queue.replace(listOf(a, b, c), startIndex = 1, context = ctx))
        assertEquals("B", queue.currentItem?.title)

        assertTrue(queue.move(fromIndex = 2, toIndex = 1))
        assertEquals(listOf("A", "C", "B"), queue.items.map { it.title })
        assertEquals(2, queue.currentIndex)
        assertEquals("B", queue.currentItem?.title)
        assertEquals("pl-2", queue.items[1].sourcePlaylistId)
        assertEquals(ctx, queue.context)

        assertTrue(queue.move(fromIndex = 2, toIndex = 0))
        assertEquals(listOf("B", "A", "C"), queue.items.map { it.title })
        assertEquals(0, queue.currentIndex)
        assertEquals("B", queue.currentItem?.title)
    }

    @Test
    fun manualAppendPreservesActiveContextAndCurrentTrackAndAllowsDuplicates() {
        val queue = PlaybackQueue()
        val a = ytItem("dQw4w9WgXcQ", "A", sourcePlaylistId = "pl-1")
        val b = ytItem("9bZkp7q19f0", "B", sourcePlaylistId = "pl-1")
        val ctx = PlaybackQueueContext(PlaybackQueueContextType.MIX, id = "mix-1")

        assertTrue(queue.replace(listOf(a, b), startIndex = 0, context = ctx))
        assertTrue(queue.insert(queue.size, ytItem("dQw4w9WgXcQ", "A", sourcePlaylistId = null)))

        assertEquals(3, queue.size)
        assertEquals(0, queue.currentIndex)
        assertEquals(ctx, queue.context)
        assertEquals("pl-1", queue.items[0].sourcePlaylistId)
        assertEquals(null, queue.items[2].sourcePlaylistId)
        assertTrue(queue.items[0].itemId != queue.items[2].itemId)
    }

    @Test
    fun replaceClearsOldContextAndItems() {
        val queue = PlaybackQueue()
        val oldItem = ytItem("dQw4w9WgXcQ", "Old Mix Song")
        val newItem = ytItem("9bZkp7q19f0", "Album Song")

        assertTrue(queue.replace(listOf(oldItem), 0, PlaybackQueueContext(PlaybackQueueContextType.MIX, id = "mix-1")))
        assertTrue(queue.replace(listOf(newItem), 0, PlaybackQueueContext(PlaybackQueueContextType.ALBUM, shuffleEnabled = true)))

        assertEquals(listOf("Album Song"), queue.items.map { it.title })
        assertEquals(PlaybackQueueContextType.ALBUM, queue.context.type)
        assertFalse(queue.context.shuffleEnabled)
    }

    @Test
    fun shuffleWithManualDuplicatesAndReorderRestoresOriginalAndKeepsAppendedAtEnd() {
        val queue = PlaybackQueue()
        val a = ytItem("dQw4w9WgXcQ", "A", sourcePlaylistId = "pl-1")
        val b = ytItem("9bZkp7q19f0", "B", sourcePlaylistId = "pl-1")
        val c = ytItem("3JZ_D3ELwOQ", "C", sourcePlaylistId = "pl-1")
        val ctx = PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = "pl-1", shuffleEnabled = false)

        // Start sequential at B.
        assertTrue(queue.replace(listOf(a, b, c), startIndex = 1, context = ctx))
        // Activate shuffle -> B stays at 0, others reversed: [B, C, A].
        assertTrue(queue.setPlaylistShuffle(true) { it.reversed() })
        assertEquals("B", queue.currentItem?.title)
        assertEquals(0, queue.currentIndex)

        // Append manual duplicate of A and a new track D.
        assertTrue(queue.insert(queue.size, ytItem("dQw4w9WgXcQ", "A (Manual)", sourcePlaylistId = null)))
        assertTrue(queue.insert(queue.size, ytItem("kJQP7kiw5Fk", "D (Manual)", sourcePlaylistId = null)))
        assertEquals(5, queue.size)
        assertEquals(5, queue.items.map { it.itemId }.toSet().size)

        // Reorder while shuffle is ON: move D (index 4) to index 1.
        assertTrue(queue.move(fromIndex = 4, toIndex = 1))
        assertEquals("B", queue.currentItem?.title)
        assertEquals(0, queue.currentIndex)

        // Turn shuffle OFF -> original [A, B, C] restored, manual items preserved at end, B still current.
        assertTrue(queue.setPlaylistShuffle(false))
        assertEquals(listOf("A", "B", "C", "A (Manual)", "D (Manual)"), queue.items.map { it.title })
        assertEquals(1, queue.currentIndex)
        assertEquals("B", queue.currentItem?.title)
        assertEquals("pl-1", queue.items[0].sourcePlaylistId)
        assertNull(queue.items[3].sourcePlaylistId)

        // Re-enable shuffle -> B still current, zero items lost or duplicated.
        assertTrue(queue.setPlaylistShuffle(true) { it })
        assertEquals(5, queue.size)
        assertEquals("B", queue.currentItem?.title)
        assertEquals(0, queue.currentIndex)
        assertEquals(5, queue.items.map { it.itemId }.toSet().size)
    }

    @Test
    fun manualReorderWhileSequentialBecomesNewSequentialOrder() {
        val queue = PlaybackQueue()
        val a = ytItem("dQw4w9WgXcQ", "A", sourcePlaylistId = "pl-1")
        val b = ytItem("9bZkp7q19f0", "B", sourcePlaylistId = "pl-1")
        val c = ytItem("3JZ_D3ELwOQ", "C", sourcePlaylistId = "pl-1")
        val ctx = PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = "pl-1", shuffleEnabled = false)

        assertTrue(queue.replace(listOf(a, b, c), startIndex = 0, context = ctx))
        assertTrue(queue.move(fromIndex = 2, toIndex = 1))
        assertEquals(listOf("A", "C", "B"), queue.items.map { it.title })

        assertTrue(queue.setPlaylistShuffle(true) { it.reversed() })
        assertTrue(queue.setPlaylistShuffle(false))
        assertEquals(listOf("A", "C", "B"), queue.items.map { it.title })
        assertEquals("A", queue.currentItem?.title)
        assertEquals(0, queue.currentIndex)
    }

    @Test
    fun playAfterShuffleReplacesWithSequentialAndShuffleAfterPlayEnablesShuffle() {
        val queue = PlaybackQueue()
        val a = ytItem("dQw4w9WgXcQ", "A", sourcePlaylistId = "pl-1")
        val b = ytItem("9bZkp7q19f0", "B", sourcePlaylistId = "pl-1")
        val c = ytItem("3JZ_D3ELwOQ", "C", sourcePlaylistId = "pl-1")

        // Shuffle start.
        assertTrue(
            queue.replace(
                listOf(c, a, b),
                startIndex = 0,
                context = PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = "pl-1", shuffleEnabled = true)
            )
        )
        assertTrue(queue.context.effectiveShuffleEnabled)
        assertEquals("pl-1", queue.items.first().sourcePlaylistId)

        // Play sequentially after Shuffle.
        assertTrue(
            queue.replace(
                listOf(a, b, c),
                startIndex = 0,
                context = PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = "pl-1", shuffleEnabled = false)
            )
        )
        assertFalse(queue.context.effectiveShuffleEnabled)
        assertEquals(listOf("A", "B", "C"), queue.items.map { it.title })
        assertTrue(queue.items.all { it.sourcePlaylistId == "pl-1" })
    }

    @Test
    fun trackRadioAllowsContinuationOnlyForTrackRadioAndManualAndDisablesShuffle() {
        assertTrue(PlaybackQueueContextType.TRACK_RADIO.allowsRadioContinuation())
        assertTrue(PlaybackQueueContextType.MANUAL.allowsRadioContinuation())
        assertFalse(PlaybackQueueContextType.MIX.allowsRadioContinuation())
        assertFalse(PlaybackQueueContextType.DISCOVERY_RADAR.allowsRadioContinuation())
        assertFalse(PlaybackQueueContextType.ALBUM.allowsRadioContinuation())
        assertFalse(PlaybackQueueContextType.PLAYLIST.allowsRadioContinuation())

        val radioCtx = PlaybackQueueContext(
            type = PlaybackQueueContextType.TRACK_RADIO,
            id = "youtube:dQw4w9WgXcQ",
            shuffleEnabled = true
        ).normalized()
        assertEquals(PlaybackQueueContextType.TRACK_RADIO, radioCtx.type)
        assertFalse(radioCtx.effectiveShuffleEnabled)
    }
}
