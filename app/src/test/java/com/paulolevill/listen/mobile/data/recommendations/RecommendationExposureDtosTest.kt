package com.paulolevill.listen.mobile.data.recommendations

import com.paulolevill.listen.mobile.data.remote.dto.MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE
import com.paulolevill.listen.mobile.data.remote.dto.RECOMMENDATION_EXPOSURE_EVENT_CLICKED
import com.paulolevill.listen.mobile.data.remote.dto.RECOMMENDATION_EXPOSURE_EVENT_PLAYED
import com.paulolevill.listen.mobile.data.remote.dto.RECOMMENDATION_EXPOSURE_EVENT_SHOWN
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationExposureItemRequest
import com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationExposureDtosTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun serializesExactApiContractFieldNames() {
        val request = RecordRecommendationExposuresRequest(
            shelfId = "daily-mix",
            batchId = "11111111-1111-4111-8111-111111111111",
            items = listOf(
                RecommendationExposureItemRequest(
                    provider = "youtube",
                    externalId = "dQw4w9WgXcQ",
                    eventType = RECOMMENDATION_EXPOSURE_EVENT_SHOWN
                ),
                RecommendationExposureItemRequest(
                    provider = "youtube",
                    externalId = "9bZkp7q19f0",
                    eventType = RECOMMENDATION_EXPOSURE_EVENT_CLICKED
                ),
                RecommendationExposureItemRequest(
                    provider = "youtube",
                    externalId = "3JZ_D3ELwOQ",
                    eventType = RECOMMENDATION_EXPOSURE_EVENT_PLAYED
                )
            )
        )

        val encoded = json.encodeToString(request)
        val obj = json.parseToJsonElement(encoded).jsonObject

        assertEquals(setOf("shelfId", "items", "batchId"), obj.keys)
        assertEquals("daily-mix", obj["shelfId"]!!.jsonPrimitive.content)
        assertEquals("11111111-1111-4111-8111-111111111111", obj["batchId"]!!.jsonPrimitive.content)

        val items = obj["items"]!!.jsonArray
        assertEquals(3, items.size)
        assertEquals(setOf("provider", "externalId", "eventType"), items[0].jsonObject.keys)
        assertEquals("shown", items[0].jsonObject["eventType"]!!.jsonPrimitive.content)
        assertEquals("clicked", items[1].jsonObject["eventType"]!!.jsonPrimitive.content)
        assertEquals("played", items[2].jsonObject["eventType"]!!.jsonPrimitive.content)
    }

    @Test
    fun deserializesBatchAndPreservesDefaultEventType() {
        val raw = """
            {
              "shelfId": "discovery-weekly",
              "batchId": "22222222-2222-4222-8222-222222222222",
              "items": [
                { "provider": "youtube", "externalId": "abc123" },
                { "provider": "youtube", "externalId": "def456", "eventType": "played" }
              ]
            }
        """.trimIndent()

        val decoded = json.decodeFromString(RecordRecommendationExposuresRequest.serializer(), raw)
        assertEquals("discovery-weekly", decoded.shelfId)
        assertEquals("22222222-2222-4222-8222-222222222222", decoded.batchId)
        assertEquals(2, decoded.items.size)
        assertEquals("shown", decoded.items[0].eventType)
        assertEquals("played", decoded.items[1].eventType)
    }

    @Test
    fun batchSizeConstantMatchesApiLimit() {
        assertEquals(50, MAX_RECOMMENDATION_EXPOSURE_BATCH_SIZE)
        val items = (1..50).map { i ->
            RecommendationExposureItemRequest("youtube", "id-$i", RECOMMENDATION_EXPOSURE_EVENT_SHOWN)
        }
        val request = RecordRecommendationExposuresRequest("daily-mix", items, "batch-50")
        val decoded = json.decodeFromString(
            RecordRecommendationExposuresRequest.serializer(),
            json.encodeToString(request)
        )
        assertTrue(decoded.items.size == 50)
        assertEquals(request, decoded)
    }
}
