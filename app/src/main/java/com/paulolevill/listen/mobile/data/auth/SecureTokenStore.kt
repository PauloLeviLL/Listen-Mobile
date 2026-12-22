package com.paulolevill.listen.mobile.data.auth

import android.content.Context
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * Implementação fail-closed do [TokenStore]: qualquer falha de
 * descriptografia, storage ou serialização limpa o payload e retorna
 * null, tratando a situação como usuário deslogado.
 *
 * A decisão de expiração (expiresAtUtc < agora) não pertence ao
 * armazenamento: quem consome o [TokenStore] (AuthSession, Fase B3)
 * decide o que fazer com a sessão carregada.
 */
class SecureTokenStore(
    private val cipher: TokenCipher,
    private val storage: TokenStorage
) : TokenStore {

    private val json = Json { ignoreUnknownKeys = true }

    override fun save(session: StoredAuthSession) {
        val payload = json.encodeToString(StoredAuthSession.serializer(), session)
        val encrypted = cipher.encrypt(payload.toByteArray(Charsets.UTF_8))

        storage.write(Base64.getEncoder().encodeToString(encrypted))
    }

    override fun load(): StoredAuthSession? {
        val stored = try {
            storage.read()
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            val encrypted = Base64.getDecoder().decode(stored)
            val decrypted = cipher.decrypt(encrypted)

            json.decodeFromString(
                StoredAuthSession.serializer(),
                decrypted.toString(Charsets.UTF_8)
            )
        } catch (_: Exception) {
            clear()
            null
        }
    }

    override fun clear() {
        try {
            storage.clear()
        } catch (_: Exception) {
            // O payload é considerado irrecuperável; segue para apagar a chave.
        }

        try {
            cipher.deleteKey()
        } catch (_: Exception) {
            // Best-effort: falha ao apagar a chave não pode quebrar o logout.
        }
    }

    companion object {

        fun create(context: Context): SecureTokenStore = SecureTokenStore(
            cipher = KeystoreTokenCipher(),
            storage = SharedPreferencesTokenStorage(context)
        )
    }
}