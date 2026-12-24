package com.paulolevill.listen.mobile.data.lyrics

import com.paulolevill.listen.mobile.playback.PlaybackModality

/**
 * Dados de uma faixa usados para solicitar letras.
 *
 * A identidade de conteúdo é [mediaId] combinada com os parâmetros da
 * consulta (título, artista e duração). Não há identidade de ocorrência na
 * fila: a mesma música deve resultar na mesma consulta.
 */
data class LyricsRequest(
    val mediaId: String,
    val modality: PlaybackModality,
    val title: String? = null,
    val artist: String? = null,
    val durationMs: Long? = null
)
