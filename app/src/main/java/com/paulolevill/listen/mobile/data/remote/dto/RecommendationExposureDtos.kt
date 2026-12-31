package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

const val MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE = 50
const val RECOMMENDATION_EXPOSURE_EVENT_SHOWN = "shown"
const val RECOMMENDATION_EXPOSURE_EVENT_CLICKED = "clicked"
const val RECOMMENDATION_EXPOSURE_EVENT_PLAYED = "played"

val ALLOWED_RECOMMENDATION_EXPOSURE_SHELF_IDS: Set<String> = setOf(
    "daily-mix",
    "discovery-weekly"
)

val ALLOWED_RECOMMENDATION_EXPOSURE_EVENT_TYPES: Set<String> = setOf(
    RECOMMENDATION_EXPOSURE_EVENT_SHOWN,
    RECOMMENDATION_EXPOSURE_EVENT_CLICKED,
    RECOMMENDATION_EXPOSURE_EVENT_PLAYED
)

/**
 * Item de exposição conforme o contrato real da Listen-Api:
 * `Listen.Api.Endpoints.RecommendationExposureItemRequest`.
 */
@Serializable
data class RecommendationExposureItemRequest(
    val provider: String,
    val externalId: String,
    val eventType: String = RECOMMENDATION_EXPOSURE_EVENT_SHOWN
)

/**
 * Lote de exposições conforme o contrato real da Listen-Api:
 * `Listen.Api.Endpoints.RecordRecommendationExposuresRequest`.
 */
@Serializable
data class RecordRecommendationExposuresRequest(
    val shelfId: String,
    val items: List<RecommendationExposureItemRequest>,
    val batchId: String? = null
)
