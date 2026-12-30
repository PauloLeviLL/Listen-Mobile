package com.paulolevill.listen.mobile.data.search

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RecentSearchTracksStoreTest {

    private class FakeKeyValueStore : RecentSearchKeyValueStore {
        val data = mutableMapOf<String, String>()
        override fun getString(key: String): String? = data[key]
        override fun putString(key: String, value: String) {
            data[key] = value
        }
        override fun remove(key: String) {
            data.remove(key)
        }
    }

    private fun track(
        provider: String = "youtube",
        externalId: String = "dQw4w9WgXcQ",
        title: String = "Never Gonna Give You Up",
        artist: String = "Rick Astley",
        album: String = "Whenever You Need Somebody",
        durationSeconds: Int = 213,
        artworkUrl: String = "https://img.example/cover.jpg"
    ) = YouTubeCatalogTrack(
        provider = provider,
        externalId = externalId,
        title = title,
        artist = artist,
        album = album,
        durationSeconds = durationSeconds,
        artworkUrl = artworkUrl
    )

    private fun artist(
        id: String = "artist-1",
        name: String = "Radiohead",
        avatarUrl: String = "https://img.example/rh.jpg"
    ) = ArtistCardDto(
        id = id,
        name = name,
        subtitle = "Artista",
        avatarUrl = avatarUrl
    )

    private fun album(
        id: String = "album-1",
        title: String = "In Rainbows",
        artist: String = "Radiohead",
        sourceProvider: String? = "deezer",
        sourceAlbumId: String? = "100",
        artworkUrl: String = "https://img.example/ir.jpg"
    ) = RecommendedAlbumResponse(
        id = id,
        title = title,
        artist = artist,
        artworkUrl = artworkUrl,
        trackCount = 10,
        tracks = emptyList(),
        sourceProvider = sourceProvider,
        sourceAlbumId = sourceAlbumId,
        tracksLoaded = false
    )

    @Test
    fun persistsAndRestoresAllThreeTypesAcrossStoreRecreation() {
        val backing = FakeKeyValueStore()
        val store1 = RecentSearchTracksStore(backing)
        val t = track()
        val a = artist()
        val al = album()

        store1.addTrack("user-1", t)
        store1.addArtist("user-1", a)
        store1.addAlbum("user-1", al)

        val store2 = RecentSearchTracksStore(backing)
        val loaded = store2.loadItems("user-1")

        assertEquals(3, loaded.size)
        assertEquals(RecentSearchEntry.TYPE_ALBUM, loaded[0].type)
        assertEquals(al, loaded[0].album)
        assertEquals(RecentSearchEntry.TYPE_ARTIST, loaded[1].type)
        assertEquals(a, loaded[1].artist)
        assertEquals(RecentSearchEntry.TYPE_TRACK, loaded[2].type)
        assertEquals(t, loaded[2].track)
    }

    @Test
    fun deduplicatesByTypeProviderAndExternalIdAndKeepsDifferentTypesWithSameIdSeparate() {
        val store = RecentSearchTracksStore(FakeKeyValueStore())
        val a = artist(id = "shared-id", name = "Same Name")
        val al = album(id = "shared-id", title = "Same Name", sourceProvider = "listen", sourceAlbumId = "shared-id")
        val t = track(provider = "listen", externalId = "shared-id", title = "Same Name")

        store.addTrack("user-1", t)
        store.addArtist("user-1", a)
        store.addAlbum("user-1", al)
        val afterReAdd = store.addArtist("user-1", a.copy(name = "Same Name Updated"))

        assertEquals(3, afterReAdd.size)
        assertEquals(RecentSearchEntry.TYPE_ARTIST, afterReAdd[0].type)
        assertEquals("Same Name Updated", afterReAdd[0].artist?.name)
        assertEquals(RecentSearchEntry.TYPE_ALBUM, afterReAdd[1].type)
        assertEquals(RecentSearchEntry.TYPE_TRACK, afterReAdd[2].type)
    }

    @Test
    fun migratesLegacyTrackOnlyEntriesAutomatically() {
        val backing = FakeKeyValueStore()
        val legacyJson = Json.encodeToString(
            ListSerializer(YouTubeCatalogTrack.serializer()),
            listOf(track(externalId = "leg1", title = "Legacy One"), track(externalId = "leg2", title = "Legacy Two"))
        )
        backing.data["recent_tracks_user-1"] = legacyJson

        val store = RecentSearchTracksStore(backing)
        val loaded = store.loadItems("user-1")

        assertEquals(2, loaded.size)
        assertEquals("leg1", loaded[0].track?.externalId)
        assertEquals("leg2", loaded[1].track?.externalId)
        assertTrue(backing.data.containsKey("recent_items_user-1"))
        assertTrue(!backing.data.containsKey("recent_tracks_user-1"))
    }

    @Test
    fun capsCombinedEntriesAt20AndSupportsIndividualRemoveAndClear() {
        val store = RecentSearchTracksStore(FakeKeyValueStore())

        for (i in 1..10) {
            store.addTrack("user-1", track(externalId = "t-$i", title = "Track $i"))
        }
        for (i in 1..8) {
            store.addArtist("user-1", artist(id = "a-$i", name = "Artist $i"))
        }
        for (i in 1..5) {
            store.addAlbum("user-1", album(id = "al-$i", title = "Album $i", sourceAlbumId = "al-$i"))
        }

        val loaded = store.loadItems("user-1")
        assertEquals(20, loaded.size)
        assertEquals(RecentSearchEntry.TYPE_ALBUM, loaded.first().type)

        val afterRemove = store.removeItem("user-1", loaded.first())
        assertEquals(19, afterRemove.size)

        store.clear("user-1")
        assertTrue(store.loadItems("user-1").isEmpty())
    }

    @Test
    fun isolatesEntriesBetweenUsersAndGuest() {
        val store = RecentSearchTracksStore(FakeKeyValueStore())
        val keyA = store.ownerKey("user-a")
        val keyB = store.ownerKey("user-b")
        val guest = store.ownerKey(null)

        store.addArtist(keyA, artist(id = "a1", name = "Artist A"))
        store.addAlbum(keyB, album(id = "b1", title = "Album B", sourceAlbumId = "b1"))
        store.addTrack(guest, track(externalId = "g1", title = "Guest Track"))

        assertEquals(listOf("a1"), store.loadItems(keyA).map { it.externalId })
        assertEquals(listOf("b1"), store.loadItems(keyB).map { it.externalId })
        assertEquals(listOf("g1"), store.loadItems(guest).map { it.externalId })
    }

    private class DelayedKeyValueStore(
        private val readDelayMs: Long = 10L
    ) : RecentSearchKeyValueStore {
        val data = ConcurrentHashMap<String, String>()
        override fun getString(key: String): String? {
            if (readDelayMs > 0L) Thread.sleep(readDelayMs)
            return data[key]
        }
        override fun putString(key: String, value: String) {
            data[key] = value
        }
        override fun remove(key: String) {
            data.remove(key)
        }
    }

    @Test
    fun rejectsEntriesWithBlankIdentifiers() {
        val store = RecentSearchTracksStore(FakeKeyValueStore())

        store.addTrack("user-1", track(provider = "", externalId = "abc"))
        store.addArtist("user-1", artist(id = "   "))
        store.addAlbum("user-1", album(id = "", sourceAlbumId = "  "))

        assertTrue(store.loadItems("user-1").isEmpty())
    }

    @Test
    fun concurrentInsertsOfDifferentItemsPreserveBothPersisted() = runBlocking {
        val backing = DelayedKeyValueStore(readDelayMs = 20L)
        val store = RecentSearchTracksStore(backing)
        val start = CountDownLatch(1)

        val jobs = listOf("t-1", "t-2").map { id ->
            async(Dispatchers.IO) {
                start.await(2, TimeUnit.SECONDS)
                store.addTrack("user-1", track(externalId = id, title = "Track $id"))
            }
        }
        start.countDown()
        jobs.awaitAll()

        val persisted = RecentSearchTracksStore(backing).loadItems("user-1").map { it.externalId }.toSet()
        assertEquals(setOf("t-1", "t-2"), persisted)
    }

    @Test
    fun concurrentInsertsOfDuplicateItemsKeepSinglePersistedEntry() = runBlocking {
        val backing = DelayedKeyValueStore(readDelayMs = 15L)
        val store = RecentSearchTracksStore(backing)
        val start = CountDownLatch(1)

        val jobs = (1..6).map { idx ->
            async(Dispatchers.IO) {
                start.await(2, TimeUnit.SECONDS)
                store.addTrack("user-1", track(externalId = "dup-1", title = "Dup $idx"))
            }
        }
        start.countDown()
        jobs.awaitAll()

        val persisted = RecentSearchTracksStore(backing).loadItems("user-1")
        assertEquals(1, persisted.size)
        assertEquals("dup-1", persisted.first().externalId)
    }

    @Test
    fun concurrentRemoveAndInsertProduceConsistentPersistedState() = runBlocking {
        val backing = DelayedKeyValueStore(readDelayMs = 10L)
        val store = RecentSearchTracksStore(backing)
        val initial = RecentSearchEntry.fromTrack(track(externalId = "keep-or-remove", title = "Initial"))!!
        store.addItem("user-1", initial)

        val start = CountDownLatch(1)
        val insertJob = async(Dispatchers.IO) {
            start.await(2, TimeUnit.SECONDS)
            store.addTrack("user-1", track(externalId = "new-item", title = "New"))
        }
        val removeJob = async(Dispatchers.IO) {
            start.await(2, TimeUnit.SECONDS)
            store.removeItem("user-1", initial)
        }
        start.countDown()
        insertJob.await()
        removeJob.await()

        val persistedIds = RecentSearchTracksStore(backing).loadItems("user-1").map { it.externalId }
        assertTrue(persistedIds.contains("new-item"))
        assertTrue(!persistedIds.contains("keep-or-remove"))
    }

    @Test
    fun concurrentClearAndInsertLeaveConsistentPersistedState() = runBlocking {
        val backing = DelayedKeyValueStore(readDelayMs = 10L)
        val store = RecentSearchTracksStore(backing)
        store.addTrack("user-1", track(externalId = "old-1", title = "Old"))

        val start = CountDownLatch(1)
        val clearJob = async(Dispatchers.IO) {
            start.await(2, TimeUnit.SECONDS)
            store.clear("user-1")
        }
        val insertJob = async(Dispatchers.IO) {
            start.await(2, TimeUnit.SECONDS)
            store.addTrack("user-1", track(externalId = "fresh-1", title = "Fresh"))
        }
        start.countDown()
        clearJob.await()
        insertJob.await()

        val persistedIds = RecentSearchTracksStore(backing).loadItems("user-1").map { it.externalId }
        assertTrue(persistedIds == emptyList<String>() || persistedIds == listOf("fresh-1"))
    }

    @Test
    fun concurrentWritesAcrossTwoOwnersStayIsolated() = runBlocking {
        val backing = DelayedKeyValueStore(readDelayMs = 5L)
        val store = RecentSearchTracksStore(backing)
        val start = CountDownLatch(1)

        val ownerAJobs = (1..10).map { i ->
            async(Dispatchers.IO) {
                start.await(2, TimeUnit.SECONDS)
                store.addTrack("owner-a", track(externalId = "a-$i", title = "A $i"))
            }
        }
        val ownerBJobs = (1..10).map { i ->
            async(Dispatchers.IO) {
                start.await(2, TimeUnit.SECONDS)
                store.addTrack("owner-b", track(externalId = "b-$i", title = "B $i"))
            }
        }
        start.countDown()
        (ownerAJobs + ownerBJobs).awaitAll()

        val verifier = RecentSearchTracksStore(backing)
        val persistedA = verifier.loadItems("owner-a").map { it.externalId }.toSet()
        val persistedB = verifier.loadItems("owner-b").map { it.externalId }.toSet()

        assertEquals((1..10).map { "a-$it" }.toSet(), persistedA)
        assertEquals((1..10).map { "b-$it" }.toSet(), persistedB)
    }

    @Test
    fun concurrentInsertsRespectMaxLimitAndKeepUniqueEntries() = runBlocking {
        val backing = DelayedKeyValueStore(readDelayMs = 5L)
        val store = RecentSearchTracksStore(backing)
        val start = CountDownLatch(1)

        val jobs = (1..30).map { i ->
            async(Dispatchers.IO) {
                start.await(2, TimeUnit.SECONDS)
                store.addTrack("user-1", track(externalId = "t-$i", title = "Track $i"))
            }
        }
        start.countDown()
        jobs.awaitAll()

        val persisted = RecentSearchTracksStore(backing).loadItems("user-1")
        assertEquals(MAX_RECENT_SEARCH_TRACKS, persisted.size)
        assertEquals(MAX_RECENT_SEARCH_TRACKS, persisted.mapNotNull { it.canonicalKey() }.toSet().size)
    }
}
