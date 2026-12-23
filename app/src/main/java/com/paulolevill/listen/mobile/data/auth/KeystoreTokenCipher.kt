package com.paulolevill.listen.mobile.data.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Criptografia AES-256-GCM com chave não-extractable no Android Keystore.
 *
 * O payload criptografado tem o formato: IV (12 bytes) || ciphertext + tag (16 bytes).
 * A chave é gerada uma única vez por alias e sobrevive a reinicializações de
 * app e do dispositivo. A chave nunca é transferida em backups (o Keystore
 * não faz backup) e o payload é excluído das regras de backup (decisão D5).
 *
 * Inicialização lazy: a construção do objeto não acessa o Android Keystore.
 * Operações criptográficas devem executar fora da main thread.
 *
 * Configurações importantes:
 * - setUserAuthenticationRequired(false): restaurar a sessão não exige
 *   biometria/PIN.
 * - setInvalidatedByBiometricEnrollment(false): o default é true; sem isso,
 *   cadastrar ou remover biometria invalidaria a chave e destruiria o token.
 */
class KeystoreTokenCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : TokenCipher {

    private val keyStore: KeyStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply {
            load(null)
        }
    }

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())

        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)

        return iv + ciphertext
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size >= IV_LENGTH + TAG_LENGTH_BYTES) {
            "Payload criptografado inválido."
        }

        val iv = ciphertext.copyOfRange(0, IV_LENGTH)
        val payload = ciphertext.copyOfRange(IV_LENGTH, ciphertext.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingKey(),
            GCMParameterSpec(TAG_LENGTH_BITS, iv)
        )

        return cipher.doFinal(payload)
    }

    override fun deleteKey(): RemovalResult {
        val existed = try {
            keyStore.containsAlias(keyAlias)
        } catch (_: Exception) {
            return RemovalResult.FAILED
        }

        if (!existed) return RemovalResult.CONFIRMED

        try {
            keyStore.deleteEntry(keyAlias)
        } catch (_: Exception) {
            return RemovalResult.INDETERMINATE
        }

        return try {
            if (!keyStore.containsAlias(keyAlias)) {
                RemovalResult.CONFIRMED
            } else {
                RemovalResult.FAILED
            }
        } catch (_: Exception) {
            RemovalResult.INDETERMINATE
        }
    }

    /**
     * Cria a chave apenas para criptografar. A descriptografia nunca pode
     * gerar uma chave nova para tentar abrir um payload antigo.
     */
    private fun getOrCreateKey(): SecretKey {
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey

        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )

        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
            .setInvalidatedByBiometricEnrollment(false)
            .build()

        keyGenerator.init(spec)

        return keyGenerator.generateKey()
    }

    private fun getExistingKey(): SecretKey =
        keyStore.getKey(keyAlias, null) as? SecretKey
            ?: throw IllegalStateException(
                "Chave de criptografia da sessão ausente no Android Keystore."
            )

    companion object {
        const val DEFAULT_KEY_ALIAS = "listen_auth_token_key"

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
        private const val TAG_LENGTH_BITS = 128
        private const val TAG_LENGTH_BYTES = TAG_LENGTH_BITS / 8
    }
}
