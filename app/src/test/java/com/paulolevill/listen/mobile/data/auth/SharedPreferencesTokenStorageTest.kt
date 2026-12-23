package com.paulolevill.listen.mobile.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SharedPreferencesTokenStorageTest {

    @Test
    fun read_delegatesToPreferences() {
        val preferences = FakeTokenPayloadPreferences(value = "payload")
        val storage = SharedPreferencesTokenStorage(preferences)

        assertEquals("payload", storage.read())
    }

    @Test
    fun write_confirmed_persistsPayload() {
        val preferences = FakeTokenPayloadPreferences()
        val storage = SharedPreferencesTokenStorage(preferences)

        storage.write("payload-1")

        assertEquals("payload-1", preferences.value)
        assertEquals(1, preferences.writeCalls)
    }

    @Test
    fun write_unconfirmed_throwsTokenPersistenceException() {
        val preferences = FakeTokenPayloadPreferences(writeResult = false)
        val storage = SharedPreferencesTokenStorage(preferences)

        try {
            storage.write("payload-1")
            fail("write deveria falhar quando commit não confirma")
        } catch (expected: TokenPersistenceException) {
            assertNull(expected.cause)
        }

        assertNull(preferences.value)
        assertEquals(1, preferences.writeCalls)
    }

    @Test
    fun write_exception_wrapsInTokenPersistenceException() {
        val preferences = FakeTokenPayloadPreferences(
            throwOnWrite = IllegalStateException("commit failure")
        )
        val storage = SharedPreferencesTokenStorage(preferences)

        try {
            storage.write("payload-1")
            fail("write deveria propagar falha do framework")
        } catch (expected: TokenPersistenceException) {
            assertTrue(expected.cause is IllegalStateException)
        }
    }

    @Test
    fun clear_confirmed_returnsConfirmedAndRemovesPayload() {
        val preferences = FakeTokenPayloadPreferences(value = "payload")
        val storage = SharedPreferencesTokenStorage(preferences)

        val result = storage.clear()

        assertEquals(RemovalResult.CONFIRMED, result)
        assertNull(preferences.value)
        assertEquals(1, preferences.clearCalls)
    }

    @Test
    fun clear_unconfirmed_returnsIndeterminate() {
        val preferences = FakeTokenPayloadPreferences(
            value = "payload",
            clearResult = false
        )
        val storage = SharedPreferencesTokenStorage(preferences)

        val result = storage.clear()

        assertEquals(RemovalResult.INDETERMINATE, result)
        assertEquals("payload", preferences.value)
    }

    @Test
    fun clear_exception_returnsIndeterminate() {
        val preferences = FakeTokenPayloadPreferences(
            value = "payload",
            throwOnClear = IllegalStateException("commit failure")
        )
        val storage = SharedPreferencesTokenStorage(preferences)

        assertEquals(RemovalResult.INDETERMINATE, storage.clear())
    }

    private class FakeTokenPayloadPreferences(
        var value: String? = null,
        private val writeResult: Boolean = true,
        private val clearResult: Boolean = true,
        private val throwOnWrite: RuntimeException? = null,
        private val throwOnClear: RuntimeException? = null
    ) : TokenPayloadPreferences {

        var writeCalls = 0
            private set

        var clearCalls = 0
            private set

        override fun read(): String? = value

        override fun write(value: String): Boolean {
            writeCalls++
            throwOnWrite?.let { throw it }
            if (writeResult) this.value = value
            return writeResult
        }

        override fun clear(): Boolean {
            clearCalls++
            throwOnClear?.let { throw it }
            if (clearResult) value = null
            return clearResult
        }
    }
}
