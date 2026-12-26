package com.paulolevill.listen.mobile.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class YouTubeEmbedPlaybackAdapterInstrumentedTest {

    @Test
    fun viewGetterReturnsNullAfterReleaseWithoutThrowing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        var adapter: WebViewYouTubeEmbedPlaybackAdapter? = null

        instrumentation.runOnMainSync {
            val created = WebViewYouTubeEmbedPlaybackAdapter(context)
            adapter = created
            assertNotNull(created.view)
            created.release()
            assertNull(created.view)
            // Liberar novamente deve ser idempotente e continuar sem exceção.
            created.release()
            assertNull(created.view)
        }

        assertNotNull(adapter)
    }
}
