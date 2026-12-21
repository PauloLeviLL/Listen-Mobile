package com.paulolevill.listen.mobile.data.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented smoke test that calls the real Listen API /health endpoint.
 *
 * Run with:
 * .\gradlew.bat :app:connectedDebugAndroidTest --tests com.paulolevill.listen.mobile.data.remote.RealHealthApiInstrumentedTest
 *
 * Requires a connected device/emulator with internet access.
 */
@RunWith(AndroidJUnit4::class)
class RealHealthApiInstrumentedTest {

    @Test
    fun healthEndpoint_returnsOk() = runBlocking {
        val result = ApiClient.checkHealth()

        assertTrue("Expected Success but got $result", result is ApiResult.Success)
        val success = result as ApiResult.Success
        assertEquals("ok", success.data.status)
    }
}
