package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

/**
 * Corpo exclusivo de criação de playlist pela migração.
 *
 * Envia apenas o nome e a visibilidade privada explícita; descrição e
 * quaisquer outros campos ficam fora do contrato de migração.
 */
@Serializable
data class MigrationCreatePlaylistRequest(
    val name: String,
    val isPublic: Boolean
)

/**
 * Resumo de playlist no contrato de migração.
 *
 * Campos obrigatórios não têm defaults para que respostas incompletas sejam
 * rejeitadas na desserialização em vez de assumirem valores fictícios.
 */
@Serializable
data class MigrationPlaylistSummaryResponse(
    val id: String,
    val name: String,
    val description: String?,
    val trackCount: Int,
    val coverUrl: String?,
    val updatedAtUtc: String
)

/**
 * Detalhe de playlist no contrato de migração.
 *
 * `tracks` é obrigatório (pode ser lista vazia), assim como `id`, `name`,
 * `description` e `updatedAtUtc`.
 */
@Serializable
data class MigrationPlaylistDetailResponse(
    val id: String,
    val name: String,
    val description: String?,
    val updatedAtUtc: String,
    val tracks: List<YouTubeCatalogTrack>
)
