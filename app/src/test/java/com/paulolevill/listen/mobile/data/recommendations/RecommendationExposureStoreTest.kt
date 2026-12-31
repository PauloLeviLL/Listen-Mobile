package com.paulolevill.listen.mobile.data.recommendations

import com.paulolevill.listen.mobile.data.remote.dto.MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationExposureItemRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class RecommendationExposureStoreTest {

    private class InMemoryStore : RecommendationExposureKeyValueStore {
        private val map = ConcurrentHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private fun batch(
        batchId: String,
        shelfId: String = "daily-mix",
        externalId: String = "track-1",
        createdAt: Long = 1_000L
    ) = PendingExposureBatch(
        batchId = batchId,
        shelfId = shelfId,
        items = listOf(RecommendationExposureItemRequest("youtube", externalId, "shown")),
        createdAtUtc = createdAt
    )

    @Test
    fun persistsAndRecoversBatchAcrossStoreInstances() {
        val backing = InMemoryStore()
        val store1 = RecommendationExposureStore(backing)
        val original = batch("batch-1", "discovery-weekly", "vid-99", createdAt = 42_000L)

        assertTrue(store1.enqueueBatch("user-a", original))

        // Simula reinicialização do app com nova instância do store sobre o mesmo storage.
        val store2 = RecommendationExposureStore(backing)
        val loaded = store2.loadPending("user-a")
        assertEquals(listOf(original), loaded)
    }

    @Test
    fun isolatesBatchesBetweenUsers() {
        val store = RecommendationExposureStore(InMemoryStore())
        val bA = batch("batch-a", externalId = "song-a")
        val bB = batch("batch-b", externalId = "song-b")

        assertTrue(store.enqueueBatch("user-a", bA))
        assertTrue(store.enqueueBatch("user-b", bB))

        assertEquals(listOf(bA), store.loadPending("user-a"))
        assertEquals(listOf(bB), store.loadPending("user-b"))
        assertTrue(store.loadPending(" ").isEmpty())
        assertFalse(store.enqueueBatch("", bA))
    }

    @Test
    fun preventsDuplicateBatchIdAndNeverOverwritesExistingPayload() {
        val store = RecommendationExposureStore(InMemoryStore())
        val original = batch("same-id", externalId = "original-song")
        val modified = batch("same-id", externalId = "different-song")

        assertTrue(store.enqueueBatch("user-a", original))
        assertFalse(store.enqueueBatch("user-a", modified))

        val loaded = store.loadPending("user-a")
        assertEquals(1, loaded.size)
        assertEquals("original-song", loaded.single().items.single().externalId)
    }

    @Test
    fun rejectsBatchesExceedingMaxSize() {
        val store = RecommendationExposureStore(InMemoryStore())
        val tooLarge = PendingExposureBatch(
            batchId = "too-large",
            shelfId = "daily-mix",
            items = (1..(MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE + 1)).map {
                RecommendationExposureItemRequest("youtube", "id-$it", "shown")
            },
            createdAtUtc = 1L
        )
        assertFalse(store.enqueueBatch("user-a", tooLarge))
        assertTrue(store.loadPending("user-a").isEmpty())
    }

    @Test
    fun removeAndQuarantinePreserveIntegrity() {
        val store = RecommendationExposureStore(InMemoryStore())
        val b1 = batch("batch-1")
        val b2 = batch("batch-2")

        assertTrue(store.enqueueBatch("user-a", b1))
        assertTrue(store.enqueueBatch("user-a", b2))

        // Record attempt keeps batchId and items unchanged.
        val attempted = store.recordAttempt("user-a", "batch-1")!!
        assertEquals(1, attempted.attempts)
        assertEquals(b1.batchId, attempted.batchId)
        assertEquals(b1.items, attempted.items)

        // Quarantine moves b1 out of pending into quarantined and blocks re-enqueue.
        assertTrue(store.quarantineBatch("user-a", "batch-1", 409, "conflict", 9_999L))
        assertEquals(listOf(b2), store.loadPending("user-a"))
        val quarantined = store.loadQuarantined("user-a")
        assertEquals(1, quarantined.size)
        assertEquals(409, quarantined.single().httpStatus)
        assertEquals("batch-1", quarantined.single().batch.batchId)
        assertFalse(store.enqueueBatch("user-a", b1))

        // Remove only removes confirmed batch.
        assertTrue(store.removePending("user-a", "batch-2"))
        assertTrue(store.loadPending("user-a").isEmpty())
        assertEquals(1, store.loadQuarantined("user-a").size)
    }

    @Test
    fun concurrentEnqueuesDoNotLoseBatches() = runBlocking {
        val store = RecommendationExposureStore(InMemoryStore())
        val total = 40
        (1..total).map { idx ->
            async(Dispatchers.IO) {
                store.enqueueBatch("user-a", batch("batch-$idx", externalId = "song-$idx"))
            }
        }.awaitAll()

        val loaded = store.loadPending("user-a")
        assertEquals(total, loaded.size)
        assertEquals((1..total).map { "batch-$it" }.toSet(), loaded.map { it.batchId }.toSet())
    }
}
