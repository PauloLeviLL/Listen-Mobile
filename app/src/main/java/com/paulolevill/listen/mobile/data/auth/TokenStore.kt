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

interface TokenStore {

    fun save(session: StoredAuthSession)

    /**
     * Retorna a sessão armazenada ou null quando não há sessão,
     * quando o payload está corrompido ou quando a chave foi perdida.
     */
    fun load(): StoredAuthSession?

    /**
     * Remove o payload e, best-effort, a chave criptográfica.
     * Nunca lança exceção: o logout não pode falhar por problemas
     * de armazenamento.
     */
    fun clear()
}

/**
 * Criptografia simétrica usada pelo [TokenStore].
 * A implementação de produção usa o Android Keystore (AES-256-GCM).
 */
interface TokenCipher {

    fun encrypt(plaintext: ByteArray): ByteArray

    fun decrypt(ciphertext: ByteArray): ByteArray

    /**
     * Remove o material de chave, se existir. Best-effort: falhas
     * não devem impedir o [TokenStore.clear].
     */
    fun deleteKey()
}

/**
 * Persistência opaca do payload criptografado (Base64).
 * A implementação de produção usa SharedPreferences privado.
 */
interface TokenStorage {

    fun read(): String?

    fun write(value: String)

    fun clear()
}