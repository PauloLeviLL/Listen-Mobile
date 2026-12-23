package com.paulolevill.listen.mobile.data.auth

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MigrationSessionGateTest {

    private lateinit var store: FakeTokenStore
    private lateinit var api: FakeListenApi
    private var nowMillis = 10_000L
    private lateinit var provider: MigrationSessionProvider

    @Before
    fun setUp() {
        store = FakeTokenStore()
        api = FakeListenApi()
        AuthSession.initialize(store)
        nowMillis = 10_000L
        provider = MigrationSessionProvider(nowMillis = { nowMillis })
    }

    @Test
    fun validSession_authorizesAndAppliesOriginalToken() = runTest {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )

        val authorization = provider.gate.authorize(context)
        val request = authorization.applyTo(request())

        assertEquals("Bearer jwt-A", request.header("Authorization"))
        assertFalse(authorization.toString().contains("jwt-A"))
    }

    @Test
    fun sessionChangedBeforeGate_rejectsContextAndNeverLeaksNewToken() = runTest {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        val snapshot = context.snapshot

        login("jwt-B", "user-B")

        assertTrue(snapshot.matchesToken("jwt-A"))
        assertFalse(snapshot.matchesToken("jwt-B"))
        val failure = assertThrows(MigrationAuthException::class.java) {
            provider.gate.authorize(context)
        }
        assertEquals(MigrationAuthFailure.SESSION_CHANGED, failure.failure)
        assertFalse(failure.message.orEmpty().contains("jwt-A"))
        assertFalse(failure.message.orEmpty().contains("jwt-B"))
    }

    @Test
    fun logoutInvalidatesPreviouslyCapturedContext() = runTest {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )

        AuthSession.logoutAwaiting()

        val failure = assertThrows(MigrationAuthException::class.java) {
            provider.gate.authorize(context)
        }
        assertEquals(MigrationAuthFailure.SESSION_CHANGED, failure.failure)
    }

    @Test
    fun sessionChangedAfterGate_keepsOriginalCredentialAndNeverSubstitutes() = runTest {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        val authorization = provider.gate.authorize(context)

        login("jwt-B", "user-B")
        val request = authorization.applyTo(request())

        assertEquals("Bearer jwt-A", request.header("Authorization"))
        assertFalse(
            request.header("Authorization").orEmpty().contains("jwt-B")
        )
    }

    @Test
    fun authorizationAndContextCannotBeReused() = runTest {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        val authorization = provider.gate.authorize(context)
        authorization.applyTo(request())

        val reuseAuthorization = assertThrows(MigrationAuthException::class.java) {
            authorization.applyTo(request())
        }
        assertEquals(
            MigrationAuthFailure.AUTHORIZATION_ALREADY_USED,
            reuseAuthorization.failure
        )

        val reuseContext = assertThrows(MigrationAuthException::class.java) {
            provider.gate.authorize(context)
        }
        assertEquals(
            MigrationAuthFailure.CONTEXT_ALREADY_USED,
            reuseContext.failure
        )
    }

    @Test
    fun expiredContext_isRejectedAtGate() = runTest {
        nowMillis = 50_000L
        val shortProvider = MigrationSessionProvider(
            nowMillis = { nowMillis },
            contextTtlMillis = 1_000L
        )
        login("jwt-A", "user-A")
        val context = shortProvider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )

        nowMillis += 1_001L

        val failure = assertThrows(MigrationAuthException::class.java) {
            shortProvider.gate.authorize(context)
        }
        assertEquals(MigrationAuthFailure.CONTEXT_EXPIRED, failure.failure)
    }

    @Test
    fun contextFromAnotherProvider_isRejectedAsInvalid() = runTest {
        login("jwt-A", "user-A")
        val otherProvider = MigrationSessionProvider(
            nowMillis = { nowMillis },
            nonceGenerator = { "foreign-nonce" }
        )
        val foreignContext = otherProvider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )

        val failure = assertThrows(MigrationAuthException::class.java) {
            provider.gate.authorize(foreignContext)
        }
        assertEquals(MigrationAuthFailure.INVALID_CONTEXT, failure.failure)
    }

    @Test
    fun concurrentAuthorizationForSameContext_allowsOnlyOne() = runTest {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        val start = CountDownLatch(1)
        val ready = CountDownLatch(2)
        val successes = AtomicInteger()
        val failures = ConcurrentLinkedQueue<MigrationAuthFailure>()
        val threads = List(2) {
            Thread {
                ready.countDown()
                start.await(5, TimeUnit.SECONDS)
                try {
                    provider.gate.authorize(context)
                    successes.incrementAndGet()
                } catch (error: MigrationAuthException) {
                    failures.add(error.failure)
                }
            }
        }

        threads.forEach { it.start() }
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        start.countDown()
        threads.forEach {
            it.join(5_000)
            assertFalse(it.isAlive)
        }

        assertEquals(1, successes.get())
        assertEquals(1, failures.size)
        assertEquals(MigrationAuthFailure.CONTEXT_ALREADY_USED, failures.single())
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
