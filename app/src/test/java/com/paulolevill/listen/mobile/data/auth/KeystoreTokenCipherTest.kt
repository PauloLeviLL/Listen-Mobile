package com.paulolevill.listen.mobile.data.auth

import org.junit.Test

class KeystoreTokenCipherTest {

    @Test
    fun construction_doesNotInitializeAndroidKeystore() {
        // Em teste JVM local, qualquer acesso antecipado ao Android Keystore
        // falharia; a construção deve apenas guardar o alias.
        KeystoreTokenCipher()
    }
}
