package com.paulolevill.listen.mobile.data.recommendations

import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.AuthSessionSnapshot
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.dto.ALLOWED_RECOMMENDATION_EXPOSURE_EVENT_TYPES
import com.paulolevill.listen.mobile.data.remote.dto.ALLOWED_RECOMMENDATION_EXPOSURE_SHELF_IDS
import com.paulolevill.listen.mobile.data.remote.dto.MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationExposureItemRequest
import com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlin.math.min

private const val DEFAULT_BASE_BACKOFF_MS = 5_000L
private const val MAX_BACKOFF_MS = 300_000L

data class ExposureFlushSummary(
    val sentSucceeded: Int = 0,
    val quarantined: Int = 0,
    val stoppedForRetry: Boolean = false,
    val stoppedForAuth: Boolean = false,
    val stoppedForUserChange: Boolean = false,
    val skippedAlreadyRunning: Boolean = false,
    val skippedBackoff: Boolean = false,
    val nextRetryDelayMs: Long = 0L
)

/**
 * Coordenador de persistência e envio de lotes de exposição de recomendações.
 *
 * Responsável apenas pela infraestrutura de lotes (Etapa 4C):
 * - Divide novos lotes com mais de 50 itens em lotes independentes com UUID próprio.
 * - Persiste os lotes isolados por usuário antes do envio.
 * - Garante que duas chamadas simultâneas não enviem o mesmo lote ao mesmo tempo.
 * - Preserva `batchId` e payload exatamente iguais em qualquer retry.
 * - Interrompe imediatamente se o usuário autenticado mudar ou sair da conta.
 */
class RecommendationExposureTracker(
    private val store: RecommendationExposureStore,
    private val sendRequest: (suspend (RecordRecommendationExposuresRequest) -> Response<Unit>)? = null,
    private val currentUserIdProvider: () -> String? = {
        AuthSession.captureSnapshot()?.userId
    },
    private val sendAuthorizedRequest: (suspend (RecordRecommendationExposuresRequest, String) -> Response<Unit>)? = null,
    private val authSnapshotProvider: () -> AuthSessionSnapshot? = {
        AuthSession.captureSnapshot()
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val uuidProvider: () -> String = { UUID.randomUUID().toString() },
    private val baseBackoffMs: Long = DEFAULT_BASE_BACKOFF_MS,
    private val maxBackoffMs: Long = MAX_BACKOFF_MS,
    private val onLog: (String) -> Unit = {}
) {
    private data class BufferedExposureEvent(
        val eventId: Long,
        val item: RecommendationExposureItemRequest
    )

    private val flushMutex = Mutex()
    private val persistMutex = Mutex()
    private val bufferLock = Any()
    private val backoffLock = Any()
    private var nextAllowedFlushAtMs: Long = 0L
    private var backoffOwnerUserId: String? = null
    private var activeSessionUserId: String? = null
    private var activeSessionPresentationId: String? = null
    private var nextEventId: Long = 0L
    private val shownDedupKeys = HashSet<String>()
    private val bufferedByUserAndShelf = LinkedHashMap<String, LinkedHashMap<String, MutableList<BufferedExposureEvent>>>()

    /**
     * Garante uma sessão de exposição associada a ([userId], [presentationId]).
     * Se for a mesma combinação atual (ex.: reentrada na composição da Home com o
     * mesmo carregamento), NÃO limpa `shownDedupKeys`.
     */
    fun ensureExposureSession(userId: String?, presentationId: String) {
        val normalizedUser = userId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val normalizedPresentation = presentationId.trim().takeIf { it.isNotEmpty() } ?: return
        synchronized(bufferLock) {
            if (activeSessionUserId == normalizedUser &&
                activeSessionPresentationId == normalizedPresentation
            ) {
                return
            }
            activeSessionUserId = normalizedUser
            activeSessionPresentationId = normalizedPresentation
            shownDedupKeys.clear()
        }
    }

    /**
     * Inicia uma nova sessão de exposição para o usuário informado (ou atual),
     * limpando apenas as chaves de deduplicação `shown` em memória.
     * Eventos no buffer e lotes já persistidos nunca são removidos.
     */
    fun startNewExposureSession(userId: String? = currentOwnerOrNull()) {
        val normalizedUser = userId?.trim()?.takeIf { it.isNotEmpty() }
        synchronized(bufferLock) {
            activeSessionUserId = normalizedUser
            activeSessionPresentationId = null
            shownDedupKeys.clear()
        }
    }

    /**
     * Registra uma impressão real (`shown`) em memória, com deduplicação por
     * `userId + shelfId + provider + externalId` dentro da sessão atual.
     * Não bloqueia a Main Thread e não executa I/O.
     */
    fun recordShown(shelfId: String, provider: String, externalId: String): Boolean {
        val userId = currentOwnerOrNull() ?: return false
        val normalizedShelf = normalizeShelfId(shelfId) ?: return false
        val item = normalizeItem(
            RecommendationExposureItemRequest(
                provider = provider,
                externalId = externalId,
                eventType = "shown"
            )
        ) ?: return false

        synchronized(bufferLock) {
            syncSessionOwnerLocked(userId)
            val dedupKey = "$userId|$normalizedShelf|${item.provider}|${item.externalId}"
            if (!shownDedupKeys.add(dedupKey)) return false
            val userMap = bufferedByUserAndShelf.getOrPut(userId) { LinkedHashMap() }
            userMap.getOrPut(normalizedShelf) { mutableListOf() }.add(
                BufferedExposureEvent(eventId = ++nextEventId, item = item)
            )
            return true
        }
    }

    /**
     * Registra um clique real (`clicked`) em uma faixa recomendada.
     * Não bloqueia a Main Thread e não executa I/O.
     */
    fun recordClicked(shelfId: String, provider: String, externalId: String): Boolean =
        recordEvent(shelfId = shelfId, provider = provider, externalId = externalId, eventType = "clicked")

    /**
     * Registra uma reprodução válida (`played`) derivada de `item.sourceShelfId`.
     * Não bloqueia a Main Thread e não executa I/O.
     */
    fun recordPlayed(shelfId: String, provider: String, externalId: String): Boolean =
        recordEvent(shelfId = shelfId, provider = provider, externalId = externalId, eventType = "played")

    private fun recordEvent(
        shelfId: String,
        provider: String,
        externalId: String,
        eventType: String
    ): Boolean {
        val userId = currentOwnerOrNull() ?: return false
        val normalizedShelf = normalizeShelfId(shelfId) ?: return false
        val item = normalizeItem(
            RecommendationExposureItemRequest(
                provider = provider,
                externalId = externalId,
                eventType = eventType
            )
        ) ?: return false

        synchronized(bufferLock) {
            syncSessionOwnerLocked(userId)
            val userMap = bufferedByUserAndShelf.getOrPut(userId) { LinkedHashMap() }
            userMap.getOrPut(normalizedShelf) { mutableListOf() }.add(
                BufferedExposureEvent(eventId = ++nextEventId, item = item)
            )
            return true
        }
    }

    /**
     * Persiste atomicamente os eventos acumulados em memória para o usuário atual,
     * agrupados por `shelfId` em lotes de até 50 itens.
     *
     * Um evento só é removido do buffer em memória DEPOIS que `store.enqueueBatch`
     * confirmar sucesso (`true`). Em falha, cancelamento ou troca de usuário, os
     * eventos não confirmados permanecem intactos no buffer do usuário de origem.
     */
    suspend fun persistBufferedEvents(): List<PendingExposureBatch> = persistMutex.withLock {
        val userId = currentOwnerOrNull() ?: return@withLock emptyList()

        val snapshot: Map<String, List<BufferedExposureEvent>> = synchronized(bufferLock) {
            syncSessionOwnerLocked(userId)
            val userMap = bufferedByUserAndShelf[userId] ?: return@withLock emptyList()
            if (userMap.isEmpty()) return@withLock emptyList()
            userMap.mapValues { (_, list) -> list.toList() }
        }

        val persisted = mutableListOf<PendingExposureBatch>()
        for ((shelfId, bufferedEvents) in snapshot) {
            if (bufferedEvents.isEmpty()) continue
            if (currentOwnerOrNull() != userId) {
                break
            }
            val chunks = bufferedEvents.chunked(MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE)
            for (chunk in chunks) {
                if (currentOwnerOrNull() != userId) {
                    return@withLock persisted
                }
                val batch = PendingExposureBatch(
                    batchId = uuidProvider(),
                    shelfId = shelfId,
                    items = chunk.map { it.item },
                    createdAtUtc = clockMillis(),
                    attempts = 0
                )
                val saved = withContext(ioDispatcher) {
                    store.enqueueBatch(userId, batch)
                }
                if (saved) {
                    val confirmedIds = chunk.mapTo(HashSet(chunk.size)) { it.eventId }
                    removeConfirmedEvents(userId, shelfId, confirmedIds)
                    persisted.add(batch)
                } else {
                    onLog("Exposures.PersistRejected userId=$userId shelfId=$shelfId batchId=${batch.batchId}")
                    return@withLock persisted
                }
            }
        }
        persisted
    }

    private fun removeConfirmedEvents(userId: String, shelfId: String, confirmedIds: Set<Long>) {
        synchronized(bufferLock) {
            val userMap = bufferedByUserAndShelf[userId] ?: return
            val list = userMap[shelfId] ?: return
            list.removeAll { it.eventId in confirmedIds }
            if (list.isEmpty()) {
                userMap.remove(shelfId)
            }
            if (userMap.isEmpty()) {
                bufferedByUserAndShelf.remove(userId)
            }
        }
    }

    /**
     * Valida, divide em lotes de até 50 itens e persiste para o usuário autenticado atual.
     * Nunca altera lotes já persistidos.
     */
    suspend fun enqueue(
        shelfId: String,
        items: List<RecommendationExposureItemRequest>
    ): List<PendingExposureBatch> {
        val userId = currentOwnerOrNull() ?: return emptyList()
        val normalizedShelf = shelfId.trim().lowercase(Locale.ROOT)
        if (normalizedShelf !in ALLOWED_RECOMMENDATION_EXPOSURE_SHELF_IDS) {
            onLog("Exposures.InvalidShelf shelfId=$shelfId")
            return emptyList()
        }

        val validItems = items.mapNotNull { normalizeItem(it) }
        if (validItems.isEmpty()) return emptyList()

        val createdAt = clockMillis()
        val batches = validItems
            .chunked(MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE)
            .map { chunk ->
                PendingExposureBatch(
                    batchId = uuidProvider(),
                    shelfId = normalizedShelf,
                    items = chunk,
                    createdAtUtc = createdAt,
                    attempts = 0
                )
            }

        return withContext(ioDispatcher) {
            val saved = mutableListOf<PendingExposureBatch>()
            for (batch in batches) {
                if (currentOwnerOrNull() != userId) break
                if (store.enqueueBatch(userId, batch)) {
                    saved.add(batch)
                }
            }
            saved
        }
    }

    /**
     * Envia os lotes pendentes do usuário autenticado atual em ordem FIFO.
     * Chamadas concorrentes enquanto um envio está em andamento retornam imediatamente
     * sem duplicar requisições.
     */
    suspend fun flushPending(ignoreBackoff: Boolean = false): ExposureFlushSummary {
        if (!flushMutex.tryLock()) {
            return ExposureFlushSummary(skippedAlreadyRunning = true)
        }
        try {
            val ownerUserId = currentOwnerOrNull() ?: return ExposureFlushSummary(stoppedForAuth = true)
            persistBufferedEvents()
            val now = clockMillis()
            if (!ignoreBackoff && isInBackoff(ownerUserId, now)) {
                return ExposureFlushSummary(
                    skippedBackoff = true,
                    nextRetryDelayMs = (nextAllowedFlushAtMs - now).coerceAtLeast(0L)
                )
            }

            val pending = withContext(ioDispatcher) {
                store.loadPending(ownerUserId)
            }
            if (pending.isEmpty()) {
                clearBackoff(ownerUserId)
                return ExposureFlushSummary()
            }

            var sentSucceeded = 0
            var quarantined = 0

            for (batch in pending) {
                // Revalida o usuário antes de cada envio.
                if (currentOwnerOrNull() != ownerUserId) {
                    return ExposureFlushSummary(
                        sentSucceeded = sentSucceeded,
                        quarantined = quarantined,
                        stoppedForUserChange = true
                    )
                }

                val updatedBatch = withContext(ioDispatcher) {
                    store.recordAttempt(ownerUserId, batch.batchId)
                } ?: continue

                val response = try {
                    when {
                        sendAuthorizedRequest != null -> {
                            val snapshot = authSnapshotProvider()
                            if (snapshot == null || snapshot.userId != ownerUserId) {
                                return ExposureFlushSummary(
                                    sentSucceeded = sentSucceeded,
                                    quarantined = quarantined,
                                    stoppedForUserChange = true
                                )
                            }
                            sendAuthorizedRequest.invoke(updatedBatch.toRequest(), snapshot.bearerHeaderValue())
                        }

                        sendRequest != null -> {
                            if (currentOwnerOrNull() != ownerUserId) {
                                return ExposureFlushSummary(
                                    sentSucceeded = sentSucceeded,
                                    quarantined = quarantined,
                                    stoppedForUserChange = true
                                )
                            }
                            sendRequest.invoke(updatedBatch.toRequest())
                        }

                        else -> {
                            val snapshot = authSnapshotProvider()
                            if (snapshot == null || snapshot.userId != ownerUserId) {
                                return ExposureFlushSummary(
                                    sentSucceeded = sentSucceeded,
                                    quarantined = quarantined,
                                    stoppedForUserChange = true
                                )
                            }
                            ApiClient.homeApi.recordRecommendationExposures(
                                request = updatedBatch.toRequest(),
                                authorization = snapshot.bearerHeaderValue()
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    val delayMs = computeBackoffMs(updatedBatch.attempts)
                    setBackoff(ownerUserId, clockMillis() + delayMs)
                    onLog("Exposures.NetworkError batchId=${batch.batchId} attempts=${updatedBatch.attempts} retryInMs=$delayMs error=${e.javaClass.simpleName}")
                    return ExposureFlushSummary(
                        sentSucceeded = sentSucceeded,
                        quarantined = quarantined,
                        stoppedForRetry = true,
                        nextRetryDelayMs = delayMs
                    )
                } catch (e: Exception) {
                    val delayMs = computeBackoffMs(updatedBatch.attempts)
                    setBackoff(ownerUserId, clockMillis() + delayMs)
                    onLog("Exposures.UnexpectedError batchId=${batch.batchId} attempts=${updatedBatch.attempts} retryInMs=$delayMs error=${e.javaClass.simpleName}")
                    return ExposureFlushSummary(
                        sentSucceeded = sentSucceeded,
                        quarantined = quarantined,
                        stoppedForRetry = true,
                        nextRetryDelayMs = delayMs
                    )
                }

                // Revalida o usuário após receber a resposta antes de alterar o armazenamento.
                if (currentOwnerOrNull() != ownerUserId) {
                    onLog("Exposures.UserChangedAfterResponse batchId=${batch.batchId}")
                    return ExposureFlushSummary(
                        sentSucceeded = sentSucceeded,
                        quarantined = quarantined,
                        stoppedForUserChange = true
                    )
                }

                when (val code = response.code()) {
                    204 -> {
                        withContext(ioDispatcher) {
                            store.removePending(ownerUserId, batch.batchId)
                        }
                        sentSucceeded += 1
                        clearBackoff(ownerUserId)
                    }

                    409 -> {
                        withContext(ioDispatcher) {
                            store.quarantineBatch(
                                userId = ownerUserId,
                                batchId = batch.batchId,
                                httpStatus = 409,
                                reason = "conflict_payload_mismatch",
                                quarantinedAtUtc = clockMillis()
                            )
                        }
                        quarantined += 1
                        onLog("Exposures.Quarantined batchId=${batch.batchId} status=409")
                    }

                    400 -> {
                        withContext(ioDispatcher) {
                            store.quarantineBatch(
                                userId = ownerUserId,
                                batchId = batch.batchId,
                                httpStatus = 400,
                                reason = "invalid_request",
                                quarantinedAtUtc = clockMillis()
                            )
                        }
                        quarantined += 1
                        onLog("Exposures.Quarantined batchId=${batch.batchId} status=400")
                    }

                    401, 403 -> {
                        onLog("Exposures.AuthStopped batchId=${batch.batchId} status=$code")
                        return ExposureFlushSummary(
                            sentSucceeded = sentSucceeded,
                            quarantined = quarantined,
                            stoppedForAuth = true
                        )
                    }

                    429 -> {
                        val retryAfterMs = parseRetryAfterMs(response.headers()["Retry-After"])
                            ?: computeBackoffMs(updatedBatch.attempts)
                        setBackoff(ownerUserId, clockMillis() + retryAfterMs)
                        onLog("Exposures.RateLimited batchId=${batch.batchId} retryInMs=$retryAfterMs")
                        return ExposureFlushSummary(
                            sentSucceeded = sentSucceeded,
                            quarantined = quarantined,
                            stoppedForRetry = true,
                            nextRetryDelayMs = retryAfterMs
                        )
                    }

                    else -> {
                        val delayMs = computeBackoffMs(updatedBatch.attempts)
                        setBackoff(ownerUserId, clockMillis() + delayMs)
                        onLog("Exposures.HttpRetry batchId=${batch.batchId} status=$code attempts=${updatedBatch.attempts} retryInMs=$delayMs")
                        return ExposureFlushSummary(
                            sentSucceeded = sentSucceeded,
                            quarantined = quarantined,
                            stoppedForRetry = true,
                            nextRetryDelayMs = delayMs
                        )
                    }
                }
            }

            return ExposureFlushSummary(
                sentSucceeded = sentSucceeded,
                quarantined = quarantined
            )
        } finally {
            flushMutex.unlock()
        }
    }

    private fun currentOwnerOrNull(): String? =
        currentUserIdProvider()?.trim()?.takeIf { it.isNotEmpty() }

    private fun normalizeShelfId(shelfId: String): String? =
        shelfId.trim().lowercase(Locale.ROOT).takeIf { it in ALLOWED_RECOMMENDATION_EXPOSURE_SHELF_IDS }

    private fun syncSessionOwnerLocked(userId: String) {
        if (activeSessionUserId != userId) {
            activeSessionUserId = userId
            activeSessionPresentationId = null
            shownDedupKeys.clear()
        }
    }

    private fun normalizeItem(item: RecommendationExposureItemRequest): RecommendationExposureItemRequest? {
        val provider = item.provider.trim().lowercase(Locale.ROOT)
        val externalId = item.externalId.trim()
        val eventType = item.eventType.trim().lowercase(Locale.ROOT)
        if (provider.isEmpty() || externalId.isEmpty()) return null
        if (eventType !in ALLOWED_RECOMMENDATION_EXPOSURE_EVENT_TYPES) return null
        return RecommendationExposureItemRequest(
            provider = provider,
            externalId = externalId,
            eventType = eventType
        )
    }

    private fun computeBackoffMs(attempts: Int): Long {
        val shift = (attempts - 1).coerceIn(0, 6)
        val computed = baseBackoffMs * (1L shl shift)
        return min(computed, maxBackoffMs)
    }

    private fun parseRetryAfterMs(headerValue: String?): Long? {
        val seconds = headerValue?.trim()?.toLongOrNull() ?: return null
        if (seconds <= 0L) return null
        return min(seconds * 1_000L, maxBackoffMs)
    }

    private fun isInBackoff(userId: String, nowMs: Long): Boolean = synchronized(backoffLock) {
        backoffOwnerUserId == userId && nowMs < nextAllowedFlushAtMs
    }

    private fun setBackoff(userId: String, untilMs: Long) {
        synchronized(backoffLock) {
            backoffOwnerUserId = userId
            nextAllowedFlushAtMs = untilMs
        }
    }

    private fun clearBackoff(userId: String) {
        synchronized(backoffLock) {
            if (backoffOwnerUserId == userId) {
                nextAllowedFlushAtMs = 0L
                backoffOwnerUserId = null
            }
        }
    }
}

/**
 * Retorna true somente quando a interseção real entre os limites da faixa
 * e a área útil do viewport cobre pelo menos [minVisibleFraction] tanto na
 * horizontal quanto na vertical.
 */
internal fun hasMeaningfulViewportIntersection(
    itemLeft: Float,
    itemTop: Float,
    itemRight: Float,
    itemBottom: Float,
    viewportLeft: Float,
    viewportTop: Float,
    viewportRight: Float,
    viewportBottom: Float,
    minVisibleFraction: Float = 0.25f
): Boolean {
    val itemWidth = itemRight - itemLeft
    val itemHeight = itemBottom - itemTop
    if (itemWidth <= 0f || itemHeight <= 0f) return false

    val intersectWidth = (minOf(itemRight, viewportRight) - maxOf(itemLeft, viewportLeft)).coerceAtLeast(0f)
    val intersectHeight = (minOf(itemBottom, viewportBottom) - maxOf(itemTop, viewportTop)).coerceAtLeast(0f)
    if (intersectWidth <= 0f || intersectHeight <= 0f) return false

    val horizontalFraction = intersectWidth / itemWidth
    val verticalFraction = intersectHeight / itemHeight
    return horizontalFraction >= minVisibleFraction && verticalFraction >= minVisibleFraction
}
