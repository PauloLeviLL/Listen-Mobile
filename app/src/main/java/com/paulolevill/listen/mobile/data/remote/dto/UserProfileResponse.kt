package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class UserProfileResponse(
    val id: String,
    val username: String = "",
    val name: String = "",
    val displayName: String = "",
    val email: String = "",
    val avatarUrl: String? = null,
    val hasGoogleLinked: Boolean = false,
    val hasPassword: Boolean = false
)