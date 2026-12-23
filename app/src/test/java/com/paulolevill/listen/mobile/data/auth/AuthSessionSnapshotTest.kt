package com.paulolevill.listen.mobile.data.auth

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthSessionSnapshotTest {

    private lateinit var store: FakeTokenStore
    private lateinit var api: FakeListenApi

    @Before
    fun setUp() {
        store = FakeTokenStore()
        api = FakeListenApi()
        AuthSession.initialize(store)
    }

    @Test
    fun captureSnapshot_capturesUserAndTokenFromSameSession() = runTest {
        assertNull(AuthSession.captureSnapshot(1_000L))

        login("jwt-A", "user-A")
        val provider = MigrationSessionProvider(nowMillis = { 10_000L })
        val snapshotA = provider.captureSnapshot()

        assertNotNull(snapshotA)
        snapshotA as AuthSessionSnapshot
        assertEquals("user-A", snapshotA.userId)
        assertEquals(10_000L, snapshotA.capturedAtUtc)
        assertTrue(snapshotA.expiresAtUtc > snapshotA.capturedAtUtc)
        assertTrue(snapshotA.sessionGeneration > 0L)
        assertTrue(snapshotA.configEpoch > 0L)
        assertTrue(snapshotA.matchesToken("jwt-A"))
        assertFalse(snapshotA.matchesToken("jwt-B"))
        assertFalse(snapshotA.toString().contains("jwt-A"))

        login("jwt-B", "user-B")
        val snapshotB = provider.captureSnapshot()

        assertNotNull(snapshotB)
        snapshotB as AuthSessionSnapshot
        assertEquals("user-B", snapshotB.userId)
        assertTrue(snapshotB.matchesToken("jwt-B"))
        assertFalse(snapshotB.matchesToken("jwt-A"))
        assertTrue(snapshotB.sessionGeneration > snapshotA.sessionGeneration)
        assertEquals(snapshotA.configEpoch, snapshotB.configEpoch)
        assertFalse(snapshotB.toString().contains("jwt-B"))
    }

    @Test
    fun captureSnapshot_rejectsExpiredBlankOrLoggedOutSession() = runTest {
        api.loginResponse = testAuthResponse(
            token = "jwt-expired",
            expiresAtUtc = "2000-01-01T00:00:00Z",
            user = testUserProfile().copy(id = "user-expired")
        )
        assertTrue(
            AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
        )
        assertNull(AuthSession.captureSnapshot(1_700_000_000_000L))

        api.loginResponse = testAuthResponse(
            token = "",
            user = testUserProfile().copy(id = "user-blank")
        )
        assertTrue(
            AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
        )
        assertNull(AuthSession.captureSnapshot(1_700_000_000_000L))

        login("jwt-valid", "user-valid")
        assertNotNull(AuthSession.captureSnapshot(1_700_000_000_000L))

        AuthSession.logoutAwaiting()
        assertNull(AuthSession.captureSnapshot(1_700_000_000_000L))
    }

    @Test
    fun provider_rejectsMissingSessionMismatchedTargetAndInvalidArgs() {
        val provider = MigrationSessionProvider(nowMillis = { 10_000L })

        val noSession = assertThrows(MigrationAuthException::class.java) {
            provider.createContext(MigrationOperationType.FETCH_PLAYLISTS, "user-A")
        }
        assertEquals(MigrationAuthFailure.NO_SESSION, noSession.failure)

        runTest {
            login("jwt-A", "user-A")
        }

        val mismatch = assertThrows(MigrationAuthException::class.java) {
            provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-B",
                "local-1"
            )
        }
        assertEquals(MigrationAuthFailure.TARGET_USER_MISMATCH, mismatch.failure)

        val blankTarget = assertThrows(MigrationAuthException::class.java) {
            provider.createContext(MigrationOperationType.FETCH_PLAYLISTS, "  ")
        }
        assertEquals(MigrationAuthFailure.TARGET_USER_MISMATCH, blankTarget.failure)

        val blankPlaylist = assertThrows(MigrationAuthException::class.java) {
            provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "  "
            )
        }
        assertEquals(MigrationAuthFailure.INVALID_CONTEXT, blankPlaylist.failure)

        val blankNonceProvider = MigrationSessionProvider(
            nowMillis = { 10_000L },
            nonceGenerator = { "  " }
        )
        val blankNonce = assertThrows(MigrationAuthException::class.java) {
            blankNonceProvider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
        }
        assertEquals(MigrationAuthFailure.INVALID_CONTEXT, blankNonce.failure)
    }

    @Test
    fun context_bindsOperationAndNeverExposesTokenInText() = runTest {
        val nonces = ArrayDeque(listOf("nonce-1", "nonce-2", "nonce-3"))
        val provider = MigrationSessionProvider(
            nowMillis = { 20_000L },
            nonceGenerator = { nonces.removeFirst() }
        )
        login("jwt-secret-A", "user-A")

        val fetch = provider.createContext(
            operationType = MigrationOperationType.FETCH_PLAYLISTS,
            targetUserId = "user-A"
        )
        val createOne = provider.createContext(
            operationType = MigrationOperationType.CREATE_PLAYLIST,
            targetUserId = "user-A",
            localPlaylistId = "local-1"
        )
        val createTwo = provider.createContext(
            operationType = MigrationOperationType.CREATE_PLAYLIST,
            targetUserId = "user-A",
            localPlaylistId = "local-2"
        )

        assertEquals("user-A", fetch.targetUserId)
        assertEquals(20_000L, fetch.startedAtUtc)
        assertEquals("nonce-1", fetch.executionNonce)
        assertEquals(MigrationOperationType.FETCH_PLAYLISTS, fetch.operationType)
        assertNull(fetch.localPlaylistId)
        assertEquals("user-A", fetch.snapshot.userId)

        assertEquals(MigrationOperationType.CREATE_PLAYLIST, createOne.operationType)
        assertEquals("local-1", createOne.localPlaylistId)
        assertEquals("nonce-2", createOne.executionNonce)
        assertEquals("local-2", createTwo.localPlaylistId)
        assertEquals("nonce-3", createTwo.executionNonce)

        assertNotEquals(fetch, createOne)
        assertNotEquals(createOne, createTwo)

        listOf(fetch, createOne, createTwo).forEach { context ->
            assertFalse(context.toString().contains("jwt-secret-A"))
            assertFalse(context.toString().contains("Bearer"))
            assertFalse(context.snapshot.toString().contains("jwt-secret-A"))
        }
    }

    @Test
    fun context_equalsAndHashCodeDoNotIncludeToken() {
        val owner = Any()
        val snapshotOne = AuthSessionSnapshot(
            userId = "user-A",
            sessionGeneration = 5L,
            configEpoch = 2L,
            capturedAtUtc = 100L,
            expiresAtUtc = 200L,
            token = "token-one"
        )
        val snapshotTwo = AuthSessionSnapshot(
            userId = "user-A",
            sessionGeneration = 5L,
            configEpoch = 2L,
            capturedAtUtc = 100L,
            expiresAtUtc = 200L,
            token = "token-two"
        )
        val contextOne = MigrationAuthContext(
            targetUserId = "user-A",
            startedAtUtc = 100L,
            executionNonce = "nonce-1",
            operationType = MigrationOperationType.CREATE_PLAYLIST,
            localPlaylistId = "local-1",
            snapshot = snapshotOne,
            owner = owner
        )
        val contextTwo = MigrationAuthContext(
            targetUserId = "user-A",
            startedAtUtc = 100L,
            executionNonce = "nonce-1",
            operationType = MigrationOperationType.CREATE_PLAYLIST,
            localPlaylistId = "local-1",
            snapshot = snapshotTwo,
            owner = owner
        )

        assertEquals(contextOne, contextTwo)
        assertEquals(contextOne.hashCode(), contextTwo.hashCode())
        assertFalse(contextOne.toString().contains("token-one"))
        assertFalse(contextTwo.toString().contains("token-two"))
    }

    private suspend fun login(token: String, userId: String) {
        api.loginResponse = testAuthResponse(
            token = token,
            user = testUserProfile().copy(id = userId)
        )
        assertTrue(
            AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
        )
    }
}
