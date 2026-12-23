package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import kotlinx.serialization.Serializable

/**
 * Sessão de autenticação persistida entre reinicializações.
 *
 * O access token da Listen-Api expira em 30 dias e não existe refresh
 * token: [expiresAtUtc] é usado pelo AuthSession (Fase B3) para tratar
 * a expiração como logout. A decisão de expiração não pertence ao
 * armazenamento.
 */
@Serializable
data class StoredAuthSession(
    val token: String,
    val expiresAtUtc: Long,
    val user: UserProfileResponse
)

/**
 * Resultado de uma operação de remoção de material sensível.
 *
 * [CONFIRMED] significa que a ausência do material foi confirmada.
 * [FAILED] significa que a operação não confirmou remoção e não há
 * evidência de efeito parcial. [INDETERMINATE] significa que a operação
 * foi tentada mas o resultado não pôde ser confirmado.
 */
enum class RemovalResult {
    CONFIRMED,
    FAILED,
    INDETERMINATE
}

/**
 * Lançada quando uma operação de persistência não pôde ser confirmada
 * de forma durável.
 */
class TokenPersistenceException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

interface TokenStore {

    /**
     * Persiste a sessão. Só retorna normalmente quando a gravação foi
     * confirmada de forma durável; caso contrário lança
     * [TokenPersistenceException].
     */
    fun save(session: StoredAuthSession)

    /**
     * Retorna a sessão armazenada ou null quando não há sessão,
     * quando o payload está corrompido ou quando a chave foi perdida.
     */
    fun load(): StoredAuthSession?

    /**
     * Remoção fail-closed: tenta remover o material criptográfico antes
     * do payload. Nunca lança exceção: o logout não pode falhar por
     * problemas de armazenamento.
     *
     * O retorno [RemovalResult.CONFIRMED] indica que a credencial
     * anterior não pode mais ser restaurada (chave ou payload teve
     * ausência confirmada), não necessariamente que ambos sumiram.
     */
    fun clear(): RemovalResult
}

/**
 * Criptografia simétrica usada pelo [TokenStore].
 * A implementação de produção usa o Android Keystore (AES-256-GCM).
 */
interface TokenCipher {

    fun encrypt(plaintext: ByteArray): ByteArray

    fun decrypt(ciphertext: ByteArray): ByteArray

    /**
     * Remove o material de chave, se existir, e informa se a ausência
     * foi confirmada. Falhas não devem ser ocultadas: o resultado deve
     * refletir [RemovalResult.FAILED] ou [RemovalResult.INDETERMINATE].
     */
    fun deleteKey(): RemovalResult
}

/**
 * Persistência opaca do payload criptografado (Base64).
 * A implementação de produção usa SharedPreferences privado.
 */
interface TokenStorage {

    fun read(): String?

    /**
     * Grava o payload. Só retorna normalmente depois de a escrita ser
     * confirmada em disco; caso contrário lança
     * [TokenPersistenceException].
     */
    fun write(value: String)

    /**
     * Remove o payload e informa se a ausência foi confirmada.
     */
    fun clear(): RemovalResult
}
