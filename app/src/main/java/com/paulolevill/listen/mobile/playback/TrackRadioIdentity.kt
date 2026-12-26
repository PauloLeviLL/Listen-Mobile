package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import java.util.Locale

/** Identidade musical da faixa de referência usada pelo Track Radio. */
data class RecommendationReference(
    val provider: String,
    val externalId: String
) {
    val key: String
        get() = "${provider.trim().lowercase(Locale.ROOT)}::${externalId.trim()}"
}

private fun referenceOf(provider: String, externalId: String): RecommendationReference? {
    val normalizedProvider = provider.trim()
    val normalizedExternalId = externalId.trim()
    if (normalizedProvider.isEmpty() || normalizedExternalId.isEmpty()) return null
    return RecommendationReference(normalizedProvider, normalizedExternalId)
}

/**
 * Extrai a referência da faixa reproduzida a partir dos identificadores já
 * presentes no item da fila. Itens sem `provider`/`externalId` não consultam o rádio.
 */
fun PlaybackQueueItem.recommendationReference(): RecommendationReference? = when (this) {
    is PlaybackQueueItem.YouTube -> referenceOf(track.provider, track.externalId)
    is PlaybackQueueItem.Media3 -> {
        val mediaId = media.mediaId.trim()
        val separator = mediaId.indexOf(':')
        if (separator <= 0 || separator == mediaId.lastIndex) {
            null
        } else {
            referenceOf(
                provider = mediaId.substring(0, separator),
                externalId = mediaId.substring(separator + 1)
            )
        }
    }
}

fun YouTubeCatalogTrack.recommendationReference(): RecommendationReference? =
    referenceOf(provider, externalId)

/** Valida apenas a forma dos dados; disponibilidade é decidida pela resolução de reprodução. */
fun YouTubeCatalogTrack.isUsableRecommendation(): Boolean =
    provider.trim().isNotEmpty() &&
        externalId.trim().isNotEmpty() &&
        title.trim().isNotEmpty() &&
        artist.trim().isNotEmpty() &&
        durationSeconds >= 0
