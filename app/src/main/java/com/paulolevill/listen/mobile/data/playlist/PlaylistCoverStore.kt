package com.paulolevill.listen.mobile.data.playlist

/**
 * Espelho local de capas personalizadas, isolado por usuário.
 *
 * Regras (Fase C):
 * - Namespacing por userId é obrigatório: capas de contas diferentes
 *   nunca se misturam.
 * - Os dados não são apagados no login ou no logout.
 * - O coverId é a fonte prioritária; o coverUrl remoto é fallback
 *   quando não há coverId; sem ambos, a capa padrão atual da UI.
 * - Apenas o coverId é persistido (não derivável dos DTOs remotos).
 */
interface PlaylistCoverStore {

    fun getCoverId(userId: String, playlistId: String): String?

    /** null limpa a entrada individual. */
    fun setCoverId(userId: String, playlistId: String, coverId: String?)
}