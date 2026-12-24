package com.paulolevill.listen.mobile.data.lyrics

import com.paulolevill.listen.mobile.data.remote.dto.LyricLineDto
import kotlin.math.round

/**
 * Identifica a linha ativa de uma letra sincronizada para [positionMs].
 *
 * Retorna o último índice cujo `timeSeconds` válido é menor ou igual à
 * posição; antes do primeiro timestamp retorna 0 se existir ao menos um
 * timestamp válido; sem timestamps válidos retorna -1. A ordem recebida é
 * preservada e nenhum parsing LRC é feito aqui.
 */
fun findActiveLyricIndex(lines: List<LyricLineDto>, positionMs: Long): Int {
    var hasValidTimestamp = false
    var activeIndex = -1

    lines.forEachIndexed { index, line ->
        val seconds = line.timeSeconds ?: return@forEachIndexed
        if (!seconds.isFinite() || seconds < 0.0) return@forEachIndexed

        hasValidTimestamp = true
        val timestampMs = round(seconds * 1000.0).toLong()
        if (positionMs >= timestampMs) {
            activeIndex = index
        }
    }

    if (!hasValidTimestamp) return -1
    return if (activeIndex >= 0) activeIndex else 0
}
