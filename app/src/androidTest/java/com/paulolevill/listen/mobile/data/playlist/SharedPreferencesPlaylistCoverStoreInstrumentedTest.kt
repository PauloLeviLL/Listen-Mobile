package com.paulolevill.listen.mobile.data.playlist

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented smoke test do SharedPreferencesPlaylistCoverStore.
 *
 * Run with:
 * .\gradlew.bat :app:connectedDebugAndroidTest --tests com.paulolevill.listen.mobile.data.playlist.SharedPreferencesPlaylistCoverStoreInstrumentedTest
 *
 * Requires a connected device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class SharedPreferencesPlaylistCoverStoreInstrumentedTest {

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun saveAndLoad_returnsCoverId() {
        val store = SharedPreferencesPlaylistCoverStore(context)

        store.setCoverId("user-1", "playlist-1", "sunset")

        assertEquals("sunset", store.getCoverId("user-1", "playlist-1"))
    }

    @Test
    fun load_survivesNewStoreInstance() {
        SharedPreferencesPlaylistCoverStore(context)
            .setCoverId("user-2", "playlist-2", "ocean")

        assertEquals(
            "ocean",
            SharedPreferencesPlaylistCoverStore(context).getCoverId("user-2", "playlist-2")
        )
    }

    @Test
    fun isolatesCoversBetweenUsers() {
        val store = SharedPreferencesPlaylistCoverStore(context)

        store.setCoverId("user-1", "playlist-x", "sunset")
        store.setCoverId("user-2", "playlist-x", "ocean")

        assertEquals("sunset", store.getCoverId("user-1", "playlist-x"))
        assertEquals("ocean", store.getCoverId("user-2", "playlist-x"))
    }

    @Test
    fun returnsNullWhenNoCover() {
        val store = SharedPreferencesPlaylistCoverStore(context)

        assertNull(store.getCoverId("user-3", "playlist-never-set"))
    }

    @Test
    fun update_replacesCover() {
        val store = SharedPreferencesPlaylistCoverStore(context)

        store.setCoverId("user-1", "playlist-upd", "sunset")
        store.setCoverId("user-1", "playlist-upd", "ocean")

        assertEquals("ocean", store.getCoverId("user-1", "playlist-upd"))
    }

    @Test
    fun setNull_clearsIndividualEntry_only() {
        val store = SharedPreferencesPlaylistCoverStore(context)

        store.setCoverId("user-1", "playlist-a", "sunset")
        store.setCoverId("user-1", "playlist-b", "ocean")

        store.setCoverId("user-1", "playlist-a", null)

        assertNull(store.getCoverId("user-1", "playlist-a"))
        assertEquals("ocean", store.getCoverId("user-1", "playlist-b"))
    }
}