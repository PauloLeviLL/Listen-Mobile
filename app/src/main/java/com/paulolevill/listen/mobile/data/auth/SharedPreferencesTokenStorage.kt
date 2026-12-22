package com.paulolevill.listen.mobile.data.auth

import android.content.Context

/**
 * Armazenamento privado do payload criptografado da sessão.
 *
 * O arquivo "listen_auth_token.xml" é excluído dos backups Android em
 * data_extraction_rules.xml e backup_rules.xml (decisão D5). A chave do
 * Keystore nunca é backupada; mesmo em um restore hipotético, a
 * descriptografia falharia e o SecureTokenStore trataria como logged out.
 */
class SharedPreferencesTokenStorage(context: Context) : TokenStorage {

    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun read(): String? = preferences.getString(KEY_PAYLOAD, null)

    override fun write(value: String) {
        preferences.edit()
            .putString(KEY_PAYLOAD, value)
            .apply()
    }

    override fun clear() {
        preferences.edit()
            .remove(KEY_PAYLOAD)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "listen_auth_token"
        private const val KEY_PAYLOAD = "session_payload"
    }
}