package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class RegisterRequest(
    val name: String,
    val displayName: String? = null,
    val email: String,
    val password: String,
    val confirmPassword: String? = null,
    val username: String? = null
)