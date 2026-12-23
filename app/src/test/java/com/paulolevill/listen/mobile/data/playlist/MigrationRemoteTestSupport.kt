package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthResult
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.FakeListenApi
import com.paulolevill.listen.mobile.data.auth.FakeTokenStore
import com.paulolevill.listen.mobile.data.auth.MigrationAuthContext
import com.paulolevill.listen.mobile.data.auth.MigrationOperationType
import com.paulolevill.listen.mobile.data.auth.MigrationSessionProvider
import com.paulolevill.listen.mobile.data.auth.testAuthResponse
import com.paulolevill.listen.mobile.data.auth.testUserProfile

internal suspend fun loginForMigration(
    api: FakeListenApi,
    token: String,
    userId: String
) {
    api.loginResponse = testAuthResponse(
        token = token,
        user = testUserProfile().copy(id = userId)
    )
    check(
        AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
    )
}

internal fun MigrationSessionProvider.contextFor(
    operationType: MigrationOperationType,
    userId: String = "user-A",
    localPlaylistId: String? = null
): MigrationAuthContext = createContext(
    operationType = operationType,
    targetUserId = userId,
    localPlaylistId = localPlaylistId
)

internal fun newMigrationTestSession(): Pair<FakeTokenStore, FakeListenApi> {
    val store = FakeTokenStore()
    val api = FakeListenApi()
    AuthSession.initialize(store)
    return store to api
}
