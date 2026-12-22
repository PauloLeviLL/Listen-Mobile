package com.paulolevill.listen.mobile.data.auth

import okhttp3.mockwebserver.MockResponse

internal fun authResponseJson(
    token: String = "jwt-123",
    expiresAtUtc: String = "2099-01-15T10:30:00Z"
): String = """
{
  "accessToken":"$token",
  "expiresAtUtc":"$expiresAtUtc",
  "user":{
    "id":"11111111-2222-3333-4444-555555555555",
    "username":"paulo",
    "name":"Paulo Levi",
    "displayName":"Paulo",
    "email":"paulo@listen.com",
    "avatarUrl":null,
    "hasGoogleLinked":false,
    "hasPassword":true
  }
}
""".trimIndent()

internal fun jsonResponse(body: String): MockResponse = MockResponse()
    .setResponseCode(200)
    .setHeader("Content-Type", "application/json")
    .setBody(body)

internal fun errorResponse(code: Int, message: String): MockResponse = MockResponse()
    .setResponseCode(code)
    .setHeader("Content-Type", "application/json")
    .setBody("""{"message":"$message"}""")