package com.paulolevill.listen.mobile.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.net.URI

/** Modalidades aceitas pelo contrato interno de entrada do serviço. */
enum class PlaybackModality {
    LOCAL,
    LICENSED_STREAM,
    YOUTUBE_EMBED,
    UNAVAILABLE
}

/**
 * Dados de uma faixa já resolvida para uma fonte reproduzível pelo ExoPlayer.
 *
 * `LICENSED_STREAM` precisa ser informado explicitamente pelo chamador depois
 * de uma resolução confiável. A presença de uma URL, sozinha, nunca a classifica
 * como licenciada. O contrato não faz resolução de catálogo ou autorização.
 */
data class PlaybackMediaItem(
    val mediaId: String,
    val modality: PlaybackModality,
    val sourceUri: String?,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val artworkUri: String? = null,
    val durationMs: Long? = null,
    val unavailableReason: String? = null
) {

    fun toMedia3Item(): MediaItem {
        require(mediaId.isNotBlank()) { "A identidade da mídia é obrigatória." }

        val uri = validateSourceUri()

        val extras = Bundle().apply {
            durationMs?.takeIf { it > 0L }?.let { putLong(EXTRA_DURATION_MS, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artworkUri?.let(Uri::parse))
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metadata)
            .build()
    }

    internal fun validateSourceUri(): String = when (modality) {
            PlaybackModality.LOCAL -> requireLocalUri(sourceUri)
            PlaybackModality.LICENSED_STREAM -> requireHttpsUri(sourceUri)
            PlaybackModality.YOUTUBE_EMBED -> throw IllegalArgumentException(
                "YouTube Embed não é uma fonte de áudio do ExoPlayer."
            )
            PlaybackModality.UNAVAILABLE -> throw IllegalArgumentException(
                unavailableReason ?: "A faixa não possui fonte reproduzível."
            )
        }

    private fun requireLocalUri(value: String?): String {
        val uri = parseUri(value)
        require(uri.scheme.equals("android.resource", ignoreCase = true) && !uri.authority.isNullOrBlank()) {
            "Uma fonte local precisa ser um URI android.resource válido."
        }
        return uri.toString()
    }

    private fun requireHttpsUri(value: String?): String {
        val uri = parseUri(value)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "Uma fonte remota precisa ser um URI HTTPS explícito."
        }
        return uri.toString()
    }

    private fun parseUri(value: String?): URI {
        require(!value.isNullOrBlank()) { "O URI da fonte reproduzível é obrigatório." }
        return try {
            URI(value).also { require(it.isAbsolute) { "O URI da fonte precisa ser absoluto." } }
        } catch (error: Exception) {
            throw IllegalArgumentException("URI da fonte inválido.", error)
        }
    }

    companion object {
        const val EXTRA_DURATION_MS = "com.paulolevill.listen.mobile.playback.DURATION_MS"
    }
}
