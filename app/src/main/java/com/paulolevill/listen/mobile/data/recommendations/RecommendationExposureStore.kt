package com.paulolevill.listen.mobile.data.recommendations

import android.content.Context
import com.paulolevill.listen.mobile.data.remote.dto.MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationExposureItemRequest
import com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private const val LOCK_STRIPE_COUNT = 16
private const val PREFS_NAME = "listen_recommendation_exposures"
private const val PENDING_KEY_PREFIX = "pending_batches_"
private const val QUARANTINED_KEY_PREFIX = "quarantined_batches_"

@Serializable
data class PendingExposureBatch(
    val batchId: String,
    val shelfId: String,
    val items: List<RecommendationExposureItemRequest>,
    val createdAtUtc: Long,
    val attempts: Int = 0
) {
    fun toRequest(): RecordRecommendationExposuresRequest =
        RecordRecommendationExposuresRequest(
            shelfId = shelfId,
            items = items,
            batchId = batchId
        )
}

@Serializable
data class QuarantinedExposureBatch(
    val batch: PendingExposureBatch,
    val httpStatus: Int,
    val reason: String,
    val quarantinedAtUtc: Long
)

interface RecommendationExposureKeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class SharedPreferencesRecommendationExposureKeyValueStore(
    context: Context
) : RecommendationExposureKeyValueStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun putString(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        preferences.edit().remove(key).apply()
    }
}

/**
 * Persistência local de lotes de exposição isolada por usuário autenticado.
 *
 * Nunca mistura ou remove lotes entre usuários diferentes, nunca sobrescreve um
 * lote pendente com o mesmo `batchId` e preserva o payload e UUID exatamente
 * como foram criados para garantir idempotência nos retries.
 */
class RecommendationExposureStore(
    private val storage: RecommendationExposureKeyValueStore,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val pendingListSerializer = ListSerializer(PendingExposureBatch.serializer())
    private val quarantinedListSerializer = ListSerializer(QuarantinedExposureBatch.serializer())
    private val ownerLockStripes = Array(LOCK_STRIPE_COUNT) { Any() }

    private inline fun <T> withOwnerLock(owner: String, block: () -> T): T {
        val stripeIndex = (owner.hashCode() and Int.MAX_VALUE) % ownerLockStripes.size
        return synchronized(ownerLockStripes[stripeIndex]) {
            block()
        }
    }

    private fun ownerKeyOrNull(userId: String?): String? =
        userId?.trim()?.takeIf { it.isNotEmpty() }

    private fun pendingStorageKey(owner: String): String = "$PENDING_KEY_PREFIX$owner"

    private fun quarantinedStorageKey(owner: String): String = "$QUARANTINED_KEY_PREFIX$owner"

    fun loadPending(userId: String): List<PendingExposureBatch> {
        val owner = ownerKeyOrNull(userId) ?: return emptyList()
        return withOwnerLock(owner) {
            loadPendingLocked(owner)
        }
    }

    fun loadQuarantined(userId: String): List<QuarantinedExposureBatch> {
        val owner = ownerKeyOrNull(userId) ?: return emptyList()
        return withOwnerLock(owner) {
            loadQuarantinedLocked(owner)
        }
    }

    /**
     * Persiste um lote pendente para [userId].
     * Retorna `false` se o usuário for inválido, se o lote já existir (pendente ou
     * em quarentena), se `batchId` for inválido ou se exceder 50 itens.
     */
    fun enqueueBatch(userId: String, batch: PendingExposureBatch): Boolean {
        val owner = ownerKeyOrNull(userId) ?: return false
        val cleanBatchId = batch.batchId.trim()
        if (cleanBatchId.isEmpty() || cleanBatchId.length > 64) return false
        if (batch.items.isEmpty() || batch.items.size > MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE) return false

        val normalizedBatch = batch.copy(batchId = cleanBatchId)
        return withOwnerLock(owner) {
            val pending = loadPendingLocked(owner)
            if (pending.any { it.batchId == cleanBatchId }) return@withOwnerLock false
            val quarantined = loadQuarantinedLocked(owner)
            if (quarantined.any { it.batch.batchId == cleanBatchId }) return@withOwnerLock false
            savePendingLocked(owner, pending + normalizedBatch)
            true
        }
    }

    /** Remove um lote pendente somente após confirmação de sucesso (HTTP 204). */
    fun removePending(userId: String, batchId: String): Boolean {
        val owner = ownerKeyOrNull(userId) ?: return false
        val cleanBatchId = batchId.trim()
        if (cleanBatchId.isEmpty()) return false

        return withOwnerLock(owner) {
            val pending = loadPendingLocked(owner)
            val updated = pending.filterNot { it.batchId == cleanBatchId }
            if (updated.size == pending.size) return@withOwnerLock false
            savePendingLocked(owner, updated)
            true
        }
    }

    /** Incrementa o contador de tentativas preservando `batchId` e `items` intactos. */
    fun recordAttempt(userId: String, batchId: String): PendingExposureBatch? {
        val owner = ownerKeyOrNull(userId) ?: return null
        val cleanBatchId = batchId.trim()
        if (cleanBatchId.isEmpty()) return null

        return withOwnerLock(owner) {
            val pending = loadPendingLocked(owner)
            val index = pending.indexOfFirst { it.batchId == cleanBatchId }
            if (index < 0) return@withOwnerLock null
            val current = pending[index]
            val updatedBatch = current.copy(attempts = current.attempts + 1)
            val updatedList = pending.toMutableList()
            updatedList[index] = updatedBatch
            savePendingLocked(owner, updatedList)
            updatedBatch
        }
    }

    /** Move um lote pendente para quarentena em erros permanentes (400 / 409). */
    fun quarantineBatch(
        userId: String,
        batchId: String,
        httpStatus: Int,
        reason: String,
        quarantinedAtUtc: Long
    ): Boolean {
        val owner = ownerKeyOrNull(userId) ?: return false
        val cleanBatchId = batchId.trim()
        if (cleanBatchId.isEmpty()) return false

        return withOwnerLock(owner) {
            val pending = loadPendingLocked(owner)
            val target = pending.firstOrNull { it.batchId == cleanBatchId } ?: return@withOwnerLock false
            val remainingPending = pending.filterNot { it.batchId == cleanBatchId }
            val quarantined = loadQuarantinedLocked(owner)
            val entry = QuarantinedExposureBatch(
                batch = target,
                httpStatus = httpStatus,
                reason = reason,
                quarantinedAtUtc = quarantinedAtUtc
            )
            savePendingLocked(owner, remainingPending)
            saveQuarantinedLocked(owner, quarantined + entry)
            true
        }
    }

    private fun loadPendingLocked(owner: String): List<PendingExposureBatch> {
        val raw = storage.getString(pendingStorageKey(owner)) ?: return emptyList()
        return try {
            json.decodeFromString(pendingListSerializer, raw)
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun savePendingLocked(owner: String, batches: List<PendingExposureBatch>) {
        if (batches.isEmpty()) {
            storage.remove(pendingStorageKey(owner))
        } else {
            storage.putString(
                pendingStorageKey(owner),
                json.encodeToString(pendingListSerializer, batches)
            )
        }
    }

    private fun loadQuarantinedLocked(owner: String): List<QuarantinedExposureBatch> {
        val raw = storage.getString(quarantinedStorageKey(owner)) ?: return emptyList()
        return try {
            json.decodeFromString(quarantinedListSerializer, raw)
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun saveQuarantinedLocked(owner: String, batches: List<QuarantinedExposureBatch>) {
        if (batches.isEmpty()) {
            storage.remove(quarantinedStorageKey(owner))
        } else {
            storage.putString(
                quarantinedStorageKey(owner),
                json.encodeToString(quarantinedListSerializer, batches)
            )
        }
    }
}
