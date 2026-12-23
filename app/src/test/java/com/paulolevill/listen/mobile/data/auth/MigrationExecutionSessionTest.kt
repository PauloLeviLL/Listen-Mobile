package com.paulolevill.listen.mobile.data.auth

import kotlinx.coroutines.test.runTest
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MigrationExecutionSessionTest {

    private lateinit var store: FakeTokenStore
    private lateinit var api: FakeListenApi
    private var nowMillis = 10_000L

    @Before
    fun setUp() {
        store = FakeTokenStore()
        api = FakeListenApi()
        AuthSession.initialize(store)
        nowMillis = 10_000L
    }

    @Test
    fun executionSession_capturesOneSnapshotAndKeepsStableExecutionIdentity() =
        runTest {
            val provider = providerWithNonces("exec-1", "op-1", "op-2")
            login("jwt-secret-A", "user-A")
            nowMillis = 20_000L

            val session = provider.createExecutionSession("user-A")
            val first = session.createContext(
                MigrationOperationType.FETCH_PLAYLISTS
            )
            nowMillis = 25_000L
            val second = session.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "local-1"
            )

            assertEquals("user-A", session.targetUserId)
            assertEquals("user-A", first.targetUserId)
            assertEquals("user-A", second.targetUserId)
            assertSame(first.snapshot, second.snapshot)
            assertEquals(20_000L, first.snapshot.capturedAtUtc)
            assertEquals(20_000L, second.snapshot.capturedAtUtc)
            assertEquals("exec-1", first.executionNonce)
            assertEquals("exec-1", second.executionNonce)
            assertEquals("op-1", first.operationNonce)
            assertEquals("op-2", second.operationNonce)
            assertNotEquals(first.operationNonce, second.operationNonce)
        }

    @Test
    fun executionSession_emitsIndependentContextsForEachOperation() = runTest {
        val provider = providerWithNonces(
            "exec-1",
            "op-fetch",
            "op-create-1",
            "op-create-2"
        )
        login("jwt-secret-A", "user-A")
        val session = provider.createExecutionSession("user-A")

        val fetch = session.createContext(
            MigrationOperationType.FETCH_PLAYLISTS
        )
        val createOne = session.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "local-1"
        )
        val createTwo = session.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "local-2"
        )

        assertEquals(MigrationOperationType.FETCH_PLAYLISTS, fetch.operationType)
        assertEquals(MigrationOperationType.CREATE_PLAYLIST, createOne.operationType)
        assertEquals("local-1", createOne.localPlaylistId)
        assertEquals("local-2", createTwo.localPlaylistId)
        assertEquals("exec-1", fetch.executionNonce)
        assertEquals("exec-1", createOne.executionNonce)
        assertEquals("exec-1", createTwo.executionNonce)
        assertEquals("op-fetch", fetch.operationNonce)
        assertEquals("op-create-1", createOne.operationNonce)
        assertEquals("op-create-2", createTwo.operationNonce)

        assertNotEquals(fetch, createOne)
        assertNotEquals(createOne, createTwo)
        assertNotEquals(fetch.operationNonce, createOne.operationNonce)
        assertNotEquals(createOne.operationNonce, createTwo.operationNonce)
        assertSame(fetch.snapshot, createOne.snapshot)
        assertSame(createOne.snapshot, createTwo.snapshot)
    }

    @Test
    fun eachContextAuthorizesOnlyOneDispatch() = runTest {
        val provider = providerWithNonces("exec-1", "op-1", "op-2")
        login("jwt-secret-A", "user-A")
        val session = provider.createExecutionSession("user-A")
        val firstContext = session.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "local-1"
        )
        val secondContext = session.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "local-2"
        )

        val firstAuthorization = provider.gate.authorize(firstContext)
        val firstRequest = firstAuthorization.applyTo(request())
        assertEquals("Bearer jwt-secret-A", firstRequest.header("Authorization"))

        val secondAuthorization = provider.gate.authorize(secondContext)
        val secondRequest = secondAuthorization.applyTo(request())
        assertEquals("Bearer jwt-secret-A", secondRequest.header("Authorization"))
    }

    @Test
    fun reusedContextAndAuthorizationAreRejected() = runTest {
        val provider = providerWithNonces("exec-1", "op-1")
        login("jwt-secret-A", "user-A")
        val session = provider.createExecutionSession("user-A")
        val context = session.createContext(
            MigrationOperationType.FETCH_PLAYLISTS
        )

        val authorization = provider.gate.authorize(context)
        authorization.applyTo(request())

        val reusedAuthorization = assertThrows(
            MigrationAuthException::class.java
        ) {
            authorization.applyTo(request())
        }
        assertEquals(
            MigrationAuthFailure.AUTHORIZATION_ALREADY_USED,
            reusedAuthorization.failure
        )

        val reusedContext = assertThrows(MigrationAuthException::class.java) {
            provider.gate.authorize(context)
        }
        assertEquals(
            MigrationAuthFailure.CONTEXT_ALREADY_USED,
            reusedContext.failure
        )
    }

    @Test
    fun logoutInvalidatesFutureOperationsAndPendingContexts() = runTest {
        val provider = providerWithNonces("exec-1", "op-1")
        login("jwt-secret-A", "user-A")
        val session = provider.createExecutionSession("user-A")
        val pendingContext = session.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "local-1"
        )

        AuthSession.logoutAwaiting()

        val newOperation = assertThrows(MigrationAuthException::class.java) {
            session.createContext(MigrationOperationType.FETCH_PLAYLISTS)
        }
        assertEquals(MigrationAuthFailure.SESSION_CHANGED, newOperation.failure)

        val pendingAuthorization = assertThrows(
            MigrationAuthException::class.java
        ) {
            provider.gate.authorize(pendingContext)
        }
        assertEquals(
            MigrationAuthFailure.SESSION_CHANGED,
            pendingAuthorization.failure
        )
    }

    @Test
    fun accountSwitchInvalidatesFutureOperationsAndNeverUsesNewCredential() =
        runTest {
            val provider = providerWithNonces("exec-1", "op-1")
            login("jwt-secret-A", "user-A")
            val session = provider.createExecutionSession("user-A")
            val pendingContext = session.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "local-1"
            )

            login("jwt-secret-B", "user-B")

            val newOperation = assertThrows(MigrationAuthException::class.java) {
                session.createContext(MigrationOperationType.CREATE_PLAYLIST, "local-2")
            }
            assertEquals(
                MigrationAuthFailure.SESSION_CHANGED,
                newOperation.failure
            )

            val pendingAuthorization = assertThrows(
                MigrationAuthException::class.java
            ) {
                provider.gate.authorize(pendingContext)
            }
            assertEquals(
                MigrationAuthFailure.SESSION_CHANGED,
                pendingAuthorization.failure
            )
            assertFalse(pendingAuthorization.message.orEmpty().contains("jwt-secret-B"))
        }

    @Test
    fun authorizationIssuedBeforeAccountSwitch_keepsOriginalCredential() =
        runTest {
            val provider = providerWithNonces("exec-1", "op-1")
            login("jwt-secret-A", "user-A")
            val session = provider.createExecutionSession("user-A")
            val context = session.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "local-1"
            )
            val authorization = provider.gate.authorize(context)

            login("jwt-secret-B", "user-B")

            val request = authorization.applyTo(request())
            assertEquals("Bearer jwt-secret-A", request.header("Authorization"))
            assertFalse(
                request.header("Authorization").orEmpty().contains("jwt-secret-B")
            )
        }

    @Test
    fun expiredContextTtlRejectsNewAndPendingOperations() = runTest {
        nowMillis = 50_000L
        val provider = MigrationSessionProvider(
            nowMillis = { nowMillis },
            nonceGenerator = ArrayDeque(listOf("exec-1", "op-1")).let { queue ->
                { queue.removeFirst() }
            },
            contextTtlMillis = 1_000L
        )
        login("jwt-secret-A", "user-A")
        val session = provider.createExecutionSession("user-A")
        val pendingContext = session.createContext(
            MigrationOperationType.FETCH_PLAYLISTS
        )

        nowMillis += 1_001L

        val newOperation = assertThrows(MigrationAuthException::class.java) {
            session.createContext(MigrationOperationType.CREATE_PLAYLIST)
        }
        assertEquals(MigrationAuthFailure.CONTEXT_EXPIRED, newOperation.failure)

        val pendingAuthorization = assertThrows(
            MigrationAuthException::class.java
        ) {
            provider.gate.authorize(pendingContext)
        }
        assertEquals(
            MigrationAuthFailure.CONTEXT_EXPIRED,
            pendingAuthorization.failure
        )
    }

    @Test
    fun expiredAuthSessionRejectsNewOperationsEvenWithinContextTtl() =
        runTest {
            api.loginResponse = testAuthResponse(
                token = "jwt-expiring",
                expiresAtUtc = "1970-01-01T00:00:15Z",
                user = testUserProfile().copy(id = "user-A")
            )
            assertTrue(
                AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
            )
            val provider = providerWithNonces("exec-1")
            nowMillis = 10_000L
            val session = provider.createExecutionSession("user-A")

            nowMillis = 15_001L

            val failure = assertThrows(MigrationAuthException::class.java) {
                session.createContext(MigrationOperationType.FETCH_PLAYLISTS)
            }
            assertEquals(MigrationAuthFailure.SESSION_CHANGED, failure.failure)
        }

    @Test
    fun createExecutionSession_rejectsMissingSessionBlankAndMismatchedTarget() =
        runTest {
            val provider = providerWithNonces("exec-1", "exec-2", "exec-3")

            val missing = assertThrows(MigrationAuthException::class.java) {
                provider.createExecutionSession("user-A")
            }
            assertEquals(MigrationAuthFailure.NO_SESSION, missing.failure)

            login("jwt-secret-A", "user-A")

            val blank = assertThrows(MigrationAuthException::class.java) {
                provider.createExecutionSession("  ")
            }
            assertEquals(MigrationAuthFailure.TARGET_USER_MISMATCH, blank.failure)

            val mismatch = assertThrows(MigrationAuthException::class.java) {
                provider.createExecutionSession("user-B")
            }
            assertEquals(MigrationAuthFailure.TARGET_USER_MISMATCH, mismatch.failure)
        }

    @Test
    fun sessionContextsNeverExposeTokenInText() = runTest {
        val provider = providerWithNonces("exec-1", "op-1")
        login("jwt-secret-A", "user-A")
        val session = provider.createExecutionSession("user-A")
        val context = session.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "local-1"
        )
        val authorization = provider.gate.authorize(context)

        listOf(
            session.toString(),
            context.toString(),
            context.snapshot.toString(),
            authorization.toString()
        ).forEach { text ->
            assertFalse(text.contains("jwt-secret-A"))
            assertFalse(text.contains("Bearer"))
        }
    }

    @Test
    fun newExecutionSessionAfterReloginCapturesFreshSnapshotWithoutReusingOld() =
        runTest {
            val provider = providerWithNonces("exec-1", "op-1", "exec-2", "op-2")
            login("jwt-secret-A1", "user-A")
            val firstSession = provider.createExecutionSession("user-A")
            val firstContext = firstSession.createContext(
                MigrationOperationType.FETCH_PLAYLISTS
            )

            AuthSession.logoutAwaiting()
            login("jwt-secret-A2", "user-A")
            val secondSession = provider.createExecutionSession("user-A")
            val secondContext = secondSession.createContext(
                MigrationOperationType.FETCH_PLAYLISTS
            )

            assertEquals("exec-1", firstContext.executionNonce)
            assertEquals("exec-2", secondContext.executionNonce)
            assertNotEquals(firstContext.executionNonce, secondContext.executionNonce)
            assertNotSame(firstContext.snapshot, secondContext.snapshot)

            val stale = assertThrows(MigrationAuthException::class.java) {
                firstSession.createContext(MigrationOperationType.FETCH_PLAYLISTS)
            }
            assertEquals(MigrationAuthFailure.SESSION_CHANGED, stale.failure)

            val authorization = provider.gate.authorize(secondContext)
            val request = authorization.applyTo(request())
            assertEquals("Bearer jwt-secret-A2", request.header("Authorization"))
        }

    @Test
    fun duplicateOperationNonceIsRejected() = runTest {
        val provider = providerWithNonces("exec-1", "op-repeat", "op-repeat")
        login("jwt-secret-A", "user-A")
        val session = provider.createExecutionSession("user-A")
        session.createContext(MigrationOperationType.FETCH_PLAYLISTS)

        val failure = assertThrows(MigrationAuthException::class.java) {
            session.createContext(MigrationOperationType.CREATE_PLAYLIST, "local-1")
        }
        assertEquals(MigrationAuthFailure.INVALID_CONTEXT, failure.failure)
    }

    private fun providerWithNonces(vararg nonces: String): MigrationSessionProvider {
        val queue = ArrayDeque(nonces.toList())
        return MigrationSessionProvider(
            nowMillis = { nowMillis },
            nonceGenerator = { queue.removeFirst() }
        )
    }

    private fun request(): Request = Request.Builder()
        .url("https://listen.test/api/playlists")
        .build()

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
