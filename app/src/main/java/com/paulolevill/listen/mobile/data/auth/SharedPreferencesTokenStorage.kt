package com.paulolevill.listen.mobile.data.auth

import android.content.Context

/**
 * Armazenamento privado do payload criptografado da sessão.
 *
 * O arquivo "listen_auth_token.xml" é excluído dos backups Android em
 * data_extraction_rules.xml e backup_rules.xml (decisão D5). A chave do
 * Keystore nunca é backupada; mesmo em um restore hipotético, a
 * descriptografia falharia e o SecureTokenStore trataria como logged out.
 *
 * Durabilidade: escrita e limpeza usam commit() síncrono, nunca apply(),
 * para que o retorno represente confirmação de gravação em disco.
 */
class SharedPreferencesTokenStorage internal constructor(
    private val preferences: TokenPayloadPreferences
) : TokenStorage {

    constructor(context: Context) : this(
        AndroidTokenPayloadPreferences(context.applicationContext)
    )

    override fun read(): String? = preferences.read()

    override fun write(value: String) {
        try {
            if (!preferences.write(value)) {
                throw TokenPersistenceException(
                    "Não foi possível confirmar a gravação da sessão."
                )
            }
        } catch (e: TokenPersistenceException) {
            throw e
        } catch (e: Exception) {
            throw TokenPersistenceException(
                "Falha ao gravar a sessão no armazenamento.",
                e
            )
        }
    }

    override fun clear(): RemovalResult = try {
        if (preferences.clear()) {
            RemovalResult.CONFIRMED
        } else {
            RemovalResult.INDETERMINATE
        }
    } catch (_: Exception) {
        // commit() não confirmou a remoção; memória e disco podem divergir.
        RemovalResult.INDETERMINATE
    }
}

/**
 * Seam interna de persistência para testar o contrato de commit sem
 * depender do framework Android em testes JVM.
 */
internal interface TokenPayloadPreferences {

    fun read(): String?

    /** true somente quando a gravação foi confirmada em disco. */
    fun write(value: String): Boolean

    /** true somente quando a remoção foi confirmada em disco. */
    fun clear(): Boolean
}

private class AndroidTokenPayloadPreferences(
    context: Context
) : TokenPayloadPreferences {

    private val preferences = context.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun read(): String? = preferences.getString(KEY_PAYLOAD, null)

    override fun write(value: String): Boolean =
        preferences.edit()
            .putString(KEY_PAYLOAD, value)
            .commit()

    override fun clear(): Boolean =
        preferences.edit()
            .remove(KEY_PAYLOAD)
            .commit()

    companion object {
        private const val PREFS_NAME = "listen_auth_token"
        private const val KEY_PAYLOAD = "session_payload"
    }
}
