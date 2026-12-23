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
 *
 * Limpeza: remove primeiro a chave criptográfica e depois o payload.
 * Se a remoção da chave for confirmada, um payload residual é inútil;
 * se o payload for removido, uma chave remanescente fica órfã.
 */
class SecureTokenStore(
    private val cipher: TokenCipher,
    private val storage: TokenStorage
) : TokenStore {

    private val json = Json { ignoreUnknownKeys = true }

    override fun save(session: StoredAuthSession) {
        val encoded = try {
            val payload = json.encodeToString(StoredAuthSession.serializer(), session)
            val encrypted = cipher.encrypt(payload.toByteArray(Charsets.UTF_8))
            Base64.getEncoder().encodeToString(encrypted)
        } catch (e: Exception) {
            throw TokenPersistenceException(
                "Falha ao preparar a sessão para gravação.",
                e
            )
        }

        try {
            storage.write(encoded)
        } catch (e: TokenPersistenceException) {
            throw e
        } catch (e: Exception) {
            throw TokenPersistenceException(
                "Falha ao gravar a sessão no armazenamento.",
                e
            )
        }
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

    override fun clear(): RemovalResult {
        // A chave vem primeiro: um crash após removê-la deixa apenas um
        // payload indescritível, nunca uma credencial recuperável.
        val keyResult = try {
            cipher.deleteKey()
        } catch (_: Exception) {
            RemovalResult.INDETERMINATE
        }

        // A limpeza do payload é sempre tentada, mesmo que a chave tenha
        // falhado, para que qualquer uma das camadas possa invalidar a
        // credencial anterior.
        val payloadResult = try {
            storage.clear()
        } catch (_: Exception) {
            RemovalResult.INDETERMINATE
        }

        return aggregateClearResult(keyResult, payloadResult)
    }

    private fun aggregateClearResult(
        keyResult: RemovalResult,
        payloadResult: RemovalResult
    ): RemovalResult = when {
        keyResult == RemovalResult.CONFIRMED ||
            payloadResult == RemovalResult.CONFIRMED -> RemovalResult.CONFIRMED

        keyResult == RemovalResult.INDETERMINATE ||
            payloadResult == RemovalResult.INDETERMINATE -> RemovalResult.INDETERMINATE

        else -> RemovalResult.FAILED
    }

    companion object {

        fun create(context: Context): SecureTokenStore = SecureTokenStore(
            cipher = KeystoreTokenCipher(),
            storage = SharedPreferencesTokenStorage(context)
        )
    }
}
