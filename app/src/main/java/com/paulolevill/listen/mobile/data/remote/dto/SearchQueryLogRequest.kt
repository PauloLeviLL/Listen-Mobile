package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class SearchQueryLogRequest(
    val query: String
)
