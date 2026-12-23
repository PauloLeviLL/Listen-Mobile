package com.paulolevill.listen.mobile.data.remote

import okhttp3.mockwebserver.MockResponse

internal fun migrationSummaryJson(
    id: String = "11111111-2222-3333-4444-555555555555",
    name: String = "Favoritas",
    description: String? = null,
    trackCount: Int = 0,
    coverUrl: String? = null,
    updatedAtUtc: String = "2026-12-14T14:00:00Z"
): String = """
    {
      "id":"$id",
      "name":"$name",
      "description":${description?.let { "\"$it\"" } ?: "null"},
      "trackCount":$trackCount,
      "coverUrl":${coverUrl?.let { "\"$it\"" } ?: "null"},
      "updatedAtUtc":"$updatedAtUtc"
    }
""".trimIndent()

internal fun migrationTrackJson(
    provider: String = "youtube",
    externalId: String = "v1",
    title: String = "Track 1",
    artist: String = "Artist 1",
    album: String = "Album 1",
    durationSeconds: Int = 180,
    artworkUrl: String = "https://img/a.jpg",
    streamUrl: String = "/api/catalog/stream/v1",
    trackNumber: Int? = null
): String = """
    {
      "provider":"$provider",
      "externalId":"$externalId",
      "title":"$title",
      "artist":"$artist",
      "album":"$album",
      "durationSeconds":$durationSeconds,
      "artworkUrl":"$artworkUrl",
      "streamUrl":"$streamUrl",
      "trackNumber":${trackNumber ?: "null"}
    }
""".trimIndent()

internal fun migrationDetailJson(
    id: String = "11111111-2222-3333-4444-555555555555",
    name: String = "Favoritas",
    description: String? = null,
    updatedAtUtc: String = "2026-12-14T14:00:00Z",
    tracksJson: String = "[]"
): String = """
    {
      "id":"$id",
      "name":"$name",
      "description":${description?.let { "\"$it\"" } ?: "null"},
      "updatedAtUtc":"$updatedAtUtc",
      "tracks":$tracksJson
    }
""".trimIndent()

internal fun migrationJsonResponse(
    code: Int,
    body: String
): MockResponse = MockResponse()
    .setResponseCode(code)
    .setHeader("Content-Type", "application/json")
    .setBody(body)

internal fun migrationErrorResponse(
    code: Int,
    message: String
): MockResponse = migrationJsonResponse(code, """{"message":"$message"}""")
