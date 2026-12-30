package com.paulolevill.listen.mobile.ui.search

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.CatalogSearchUiState
import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchParallelExecutionTest {

    private fun user(username: String) = PublicUserResponse(
        username = username,
        displayName = username,
        avatarUrl = null,
        followersCount = 0,
        followingCount = 0
    )

    private fun emptyOverview(query: String) = CatalogSearchOverviewResponse(
        query = query,
        artists = emptyList(),
        albums = emptyList(),
        tracks = emptyList()
    )

    @Test
    fun catalogSearchStartsWithoutWaitingForUsers() = runBlocking {
        val usersGate = CompletableDeferred<ApiResult<UserSearchResponse>>()
        val catalogStarted = CompletableDeferred<Unit>()
        val catalogGate = CompletableDeferred<CatalogSearchUiState>()

        val job = launch {
            executeParallelSearch(
                query = "radiohead",
                currentUsername = "me",
                searchUsers = { usersGate.await() },
                performCatalogSearch = {
                    catalogStarted.complete(Unit)
                    catalogGate.await()
                },
                onUsersResult = {},
                onCatalogResult = {}
            )
        }

        catalogStarted.await()
        assertTrue(catalogStarted.isCompleted)

        usersGate.complete(ApiResult.Success(UserSearchResponse(listOf(user("other")))))
        catalogGate.complete(CatalogSearchUiState.Success(emptyOverview("radiohead")))
        job.join()
    }

    @Test
    fun usersFinishingFirst_emitsUsersBeforeCatalogCompletes() = runBlocking {
        val events = mutableListOf<String>()
        val usersGate = CompletableDeferred<ApiResult<UserSearchResponse>>()
        val catalogGate = CompletableDeferred<CatalogSearchUiState>()
        val usersEmitted = CompletableDeferred<Unit>()

        val job = launch {
            executeParallelSearch(
                query = "rock",
                currentUsername = "me",
                searchUsers = { usersGate.await() },
                performCatalogSearch = { catalogGate.await() },
                onUsersResult = { users ->
                    events.add("users:${users.map { it.username }.joinToString(",")}")
                    usersEmitted.complete(Unit)
                },
                onCatalogResult = { events.add("catalog") }
            )
        }

        usersGate.complete(ApiResult.Success(UserSearchResponse(listOf(user("me"), user("alice")))))
        usersEmitted.await()
        assertEquals(listOf("users:alice"), events)

        catalogGate.complete(CatalogSearchUiState.Empty)
        job.join()
        assertEquals(listOf("users:alice", "catalog"), events)
    }

    @Test
    fun catalogFinishingFirst_emitsCatalogBeforeUsersComplete() = runBlocking {
        val events = mutableListOf<String>()
        val usersGate = CompletableDeferred<ApiResult<UserSearchResponse>>()
        val catalogGate = CompletableDeferred<CatalogSearchUiState>()
        val catalogEmitted = CompletableDeferred<Unit>()

        val job = launch {
            executeParallelSearch(
                query = "rock",
                currentUsername = null,
                searchUsers = { usersGate.await() },
                performCatalogSearch = { catalogGate.await() },
                onUsersResult = { events.add("users") },
                onCatalogResult = {
                    events.add("catalog")
                    catalogEmitted.complete(Unit)
                }
            )
        }

        catalogGate.complete(CatalogSearchUiState.Empty)
        catalogEmitted.await()
        assertEquals(listOf("catalog"), events)

        usersGate.complete(ApiResult.Success(UserSearchResponse(listOf(user("bob")))))
        job.join()
        assertEquals(listOf("catalog", "users"), events)
    }

    @Test
    fun usersFailure_doesNotBlockCatalogSearch() = runBlocking {
        var emittedUsers: List<PublicUserResponse>? = null
        var emittedCatalog: CatalogSearchUiState? = null

        executeParallelSearch(
            query = "test",
            currentUsername = "me",
            searchUsers = { throw RuntimeException("boom") },
            performCatalogSearch = { CatalogSearchUiState.Success(emptyOverview("test")) },
            onUsersResult = { emittedUsers = it },
            onCatalogResult = { emittedCatalog = it }
        )

        assertEquals(emptyList<PublicUserResponse>(), emittedUsers)
        assertTrue(emittedCatalog is CatalogSearchUiState.Success)
    }

    @Test
    fun catalogFailure_doesNotBlockUsersSearch() = runBlocking {
        var emittedUsers: List<PublicUserResponse>? = null
        var emittedCatalog: CatalogSearchUiState? = null

        executeParallelSearch(
            query = "test",
            currentUsername = "me",
            searchUsers = { ApiResult.Success(UserSearchResponse(listOf(user("alice")))) },
            performCatalogSearch = { throw RuntimeException("boom") },
            onUsersResult = { emittedUsers = it },
            onCatalogResult = { emittedCatalog = it }
        )

        assertEquals(listOf("alice"), emittedUsers?.map { it.username })
        assertTrue(emittedCatalog is CatalogSearchUiState.Error)
    }

    @Test
    fun cancellingParentJob_cancelsBothSearchesWithoutEmittingResults() = runBlocking {
        val startedUsers = CompletableDeferred<Unit>()
        val startedCatalog = CompletableDeferred<Unit>()
        val neverUsers = CompletableDeferred<ApiResult<UserSearchResponse>>()
        val neverCatalog = CompletableDeferred<CatalogSearchUiState>()
        var usersEmitted = false
        var catalogEmitted = false

        val job = launch {
            executeParallelSearch(
                query = "stale",
                currentUsername = "me",
                searchUsers = {
                    startedUsers.complete(Unit)
                    neverUsers.await()
                },
                performCatalogSearch = {
                    startedCatalog.complete(Unit)
                    neverCatalog.await()
                },
                onUsersResult = { usersEmitted = true },
                onCatalogResult = { catalogEmitted = true }
            )
        }

        startedUsers.await()
        startedCatalog.await()
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertTrue(!usersEmitted)
        assertTrue(!catalogEmitted)
    }
}
