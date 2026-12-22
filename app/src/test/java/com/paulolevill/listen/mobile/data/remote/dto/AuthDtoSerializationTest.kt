package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthDtoSerializationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesAuthResponseWithNestedUser() {
        val payload = json.decodeFromString(
            AuthResponse.serializer(),
            """
            {
              "accessToken":"jwt-token",
              "expiresAtUtc":"2027-01-15T10:30:00Z",
              "user":{
                "id":"11111111-2222-3333-4444-555555555555",
                "username":"paulo",
                "name":"Paulo Levi",
                "displayName":"Paulo",
                "email":"paulo@listen.com",
                "avatarUrl":"https://img/avatar.jpg",
                "hasGoogleLinked":false,
                "hasPassword":true,
                "unexpected":1
              },
              "unexpected":"value"
            }
            """.trimIndent()
        )

        assertEquals("jwt-token", payload.accessToken)
        assertEquals("2027-01-15T10:30:00Z", payload.expiresAtUtc)
        assertEquals("11111111-2222-3333-4444-555555555555", payload.user.id)
        assertEquals("paulo", payload.user.username)
        assertEquals("Paulo Levi", payload.user.name)
        assertEquals("Paulo", payload.user.displayName)
        assertEquals("paulo@listen.com", payload.user.email)
        assertEquals("https://img/avatar.jpg", payload.user.avatarUrl)
        assertFalse(payload.user.hasGoogleLinked)
        assertTrue(payload.user.hasPassword)
    }

    @Test
    fun parsesUserProfileWithNullAvatarAndDefaults() {
        val user = json.decodeFromString(
            UserProfileResponse.serializer(),
            """{"id":"a1","username":"user_1","name":"","displayName":"","email":"a@b.com","avatarUrl":null}"""
        )

        assertNull(user.avatarUrl)
        assertFalse(user.hasGoogleLinked)
        assertFalse(user.hasPassword)
    }

    @Test
    fun encodesLoginRequest() {
        val encoded = json.encodeToString(
            LoginRequest.serializer(),
            LoginRequest(email = "a@b.com", password = "senha123")
        )

        assertEquals("""{"email":"a@b.com","password":"senha123"}""", encoded)
    }

    @Test
    fun encodesRegisterRequestOmittingNullOptionals() {
        val encoded = json.encodeToString(
            RegisterRequest.serializer(),
            RegisterRequest(name = "Paulo", email = "a@b.com", password = "senha123")
        )

        assertEquals("""{"name":"Paulo","email":"a@b.com","password":"senha123"}""", encoded)
    }

    @Test
    fun encodesRegisterRequestWithAllFields() {
        val encoded = json.encodeToString(
            RegisterRequest.serializer(),
            RegisterRequest(
                name = "Paulo",
                displayName = "Paulo Levi",
                email = "a@b.com",
                password = "senha123",
                confirmPassword = "senha123",
                username = "paulo_levi"
            )
        )

        assertTrue(encoded.contains("\"displayName\":\"Paulo Levi\""))
        assertTrue(encoded.contains("\"confirmPassword\":\"senha123\""))
        assertTrue(encoded.contains("\"username\":\"paulo_levi\""))
    }

    @Test
    fun encodesGoogleLoginRequest() {
        val encoded = json.encodeToString(
            GoogleLoginRequest.serializer(),
            GoogleLoginRequest(idToken = "google-id-token")
        )

        assertEquals("""{"idToken":"google-id-token"}""", encoded)
    }
}