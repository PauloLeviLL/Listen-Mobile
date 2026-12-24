package com.paulolevill.listen.mobile.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackServiceInstrumentedTest {

    @Test
    fun servicePreparesWithoutAutoplayAndRespondsToExplicitPlayAndErrors() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lifecycleOwner = TestLifecycleOwner()
        val connected = CountDownLatch(1)
        var controller: PlaybackController? = null
        var connectionError: Throwable? = null

        PlaybackController.connect(
            context = context,
            lifecycleOwner = lifecycleOwner,
            onConnected = {
                controller = it
                connected.countDown()
            },
            onError = {
                connectionError = it
                connected.countDown()
            }
        )

        try {
            assertTrue("MediaSession did not connect", connected.await(10, TimeUnit.SECONDS))
            assertNull(connectionError)
            val playbackController = requireNotNull(controller)

            assertTrue(awaitCondition { playbackController.playbackState.value == Player.STATE_READY })
            assertFalse(playbackController.isPlaying.value)
            assertEquals("Áudio de teste", playbackController.currentTitle.value)
            assertEquals("Listen", playbackController.currentArtist.value)

            val nextItem = PlaybackMediaItem(
                mediaId = "instrumented-track",
                modality = PlaybackModality.LOCAL,
                sourceUri = "android.resource://${context.packageName}/${com.paulolevill.listen.mobile.R.raw.sample_audio}",
                title = "Faixa instrumentada",
                artist = "Artista de teste",
                album = "Álbum de teste",
                artworkUri = "android.resource://${context.packageName}/${com.paulolevill.listen.mobile.R.drawable.ic_launcher_foreground}",
                durationMs = 123_000L
            )
            playbackController.prepare(nextItem)

            assertTrue(awaitCondition {
                playbackController.playbackState.value == Player.STATE_READY &&
                    playbackController.currentTitle.value == "Faixa instrumentada"
            })
            assertEquals("Artista de teste", playbackController.currentArtist.value)
            assertEquals("Álbum de teste", playbackController.currentAlbum.value)
            assertEquals(nextItem.artworkUri, playbackController.currentArtworkUri.value)
            assertFalse("Preparing an item must not start playback", playbackController.isPlaying.value)

            playbackController.play()
            assertTrue("Playback starts only after play()", awaitCondition { playbackController.isPlaying.value })

            playbackController.pause()
            assertTrue(awaitCondition { !playbackController.isPlaying.value })

            playbackController.prepare(
                PlaybackMediaItem(
                    mediaId = "missing-local-resource",
                    modality = PlaybackModality.LOCAL,
                    sourceUri = "android.resource://${context.packageName}/999999",
                    title = "Fonte inválida"
                )
            )
            assertTrue("A player error should be exposed as an error code", awaitCondition {
                playbackController.playbackErrorCode.value != null
            })
        } finally {
            controller?.disconnect()
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }

    @Test
    fun mediaItemConversionPreservesIdentityMetadataArtworkAndDuration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val item = PlaybackMediaItem(
            mediaId = "metadata-track",
            modality = PlaybackModality.LOCAL,
            sourceUri = "android.resource://${context.packageName}/${com.paulolevill.listen.mobile.R.raw.sample_audio}",
            title = "Título",
            artist = "Artista",
            album = "Álbum",
            artworkUri = "android.resource://${context.packageName}/${com.paulolevill.listen.mobile.R.drawable.ic_launcher_foreground}",
            durationMs = 90_000L
        ).toMedia3Item()

        assertEquals("metadata-track", item.mediaId)
        assertEquals("Título", item.mediaMetadata.title.toString())
        assertEquals("Artista", item.mediaMetadata.artist.toString())
        assertEquals("Álbum", item.mediaMetadata.albumTitle.toString())
        assertEquals(
            Uri.parse("android.resource://${context.packageName}/${com.paulolevill.listen.mobile.R.drawable.ic_launcher_foreground}"),
            item.mediaMetadata.artworkUri
        )
        assertEquals(90_000L, item.mediaMetadata.extras?.getLong(PlaybackMediaItem.EXTRA_DURATION_MS))
    }

    @Test
    fun controllerQueueUsesTimelineAndHandlesEmptyInvalidAndBoundaryOperations() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lifecycleOwner = TestLifecycleOwner()
        val connected = CountDownLatch(1)
        var controller: PlaybackController? = null
        var connectionError: Throwable? = null

        PlaybackController.connect(
            context = context,
            lifecycleOwner = lifecycleOwner,
            onConnected = {
                controller = it
                connected.countDown()
            },
            onError = {
                connectionError = it
                connected.countDown()
            }
        )

        try {
            assertTrue("MediaSession did not connect", connected.await(10, TimeUnit.SECONDS))
            assertNull(connectionError)
            val playbackController = requireNotNull(controller)
            assertTrue(awaitCondition { playbackController.playbackState.value == Player.STATE_READY })

            assertTrue(playbackController.setQueue(emptyList()))
            assertTrue(awaitCondition { playbackController.queueItems().isEmpty() })
            assertTrue(playbackController.queueItems().isEmpty())
            assertEquals(0, playbackController.queueItemCount.intValue)
            assertEquals(C.INDEX_UNSET, playbackController.currentQueueIndex.intValue)
            assertFalse(playbackController.skipToNext())
            assertFalse(playbackController.skipToPrevious())
            assertFalse(playbackController.playAt(0))

            val first = queueItem(context, "queue-first", "Primeira")
            val second = queueItem(context, "queue-second", "Segunda")
            val third = queueItem(context, "queue-third", "Terceira")

            assertTrue(playbackController.addToQueue(first))
            assertFalse("Adding to an empty queue must not autoplay", playbackController.isPlaying.value)
            assertTrue(playbackController.addToQueue(second))
            assertTrue(awaitCondition {
                playbackController.queueItems().map { it.mediaId } == listOf("queue-first", "queue-second")
            })
            assertEquals(listOf("queue-first", "queue-second"), playbackController.queueItems().map { it.mediaId })
            assertEquals(2, playbackController.queueItemCount.intValue)

            assertFalse(playbackController.setQueue(listOf(first, second), startIndex = 2))
            assertEquals(listOf("queue-first", "queue-second"), playbackController.queueItems().map { it.mediaId })
            assertFalse(playbackController.playAt(-1))
            assertFalse(playbackController.playAt(2))

            assertTrue(playbackController.setQueue(listOf(first, second, third), startIndex = 1))
            assertTrue(awaitCondition {
                playbackController.queueItems().map { it.mediaId } ==
                    listOf("queue-first", "queue-second", "queue-third") &&
                    playbackController.currentQueueIndex.intValue == 1
            })
            assertEquals(listOf("queue-first", "queue-second", "queue-third"), playbackController.queueItems().map { it.mediaId })
            assertEquals(1, playbackController.currentQueueIndex.intValue)
            assertEquals("Segunda", playbackController.currentTitle.value)
            assertFalse("Replacing a queue must prepare without autoplay", playbackController.isPlaying.value)

            assertTrue(playbackController.playAt(0))
            assertTrue(awaitCondition { playbackController.isPlaying.value && playbackController.currentQueueIndex.intValue == 0 })
            assertEquals("Primeira", playbackController.currentTitle.value)

            val knownDuration = playbackController.duration.value
            if (knownDuration > 0L) {
                assertFalse("Negative seek positions are rejected", playbackController.seekTo(-1L))
                assertFalse("Seek beyond duration is rejected", playbackController.seekTo(knownDuration + 1L))
                assertTrue("Valid seek delegates to the session", playbackController.seekTo(knownDuration / 2L))
                assertTrue(awaitCondition {
                    playbackController.currentPosition.value >= knownDuration / 2L - 500L
                })
            }

            assertTrue(playbackController.skipToNext())
            assertTrue(awaitCondition { playbackController.currentQueueIndex.intValue == 1 })
            assertEquals("Segunda", playbackController.currentTitle.value)
            assertTrue(playbackController.skipToNext())
            assertTrue(awaitCondition { playbackController.currentQueueIndex.intValue == 2 })
            assertEquals("Terceira", playbackController.currentTitle.value)
            assertFalse("The last item has no next item", playbackController.skipToNext())

            assertTrue(playbackController.skipToPrevious())
            assertTrue(awaitCondition { playbackController.currentQueueIndex.intValue == 1 })
            assertTrue(playbackController.skipToPrevious())
            assertTrue(awaitCondition { playbackController.currentQueueIndex.intValue == 0 })
            assertEquals("Primeira", playbackController.currentTitle.value)
            assertFalse("The first item has no previous item", playbackController.skipToPrevious())

            playbackController.pause()
            assertTrue(awaitCondition { !playbackController.isPlaying.value })
            assertTrue(playbackController.setQueue(emptyList()))
            assertTrue(awaitCondition { playbackController.queueItems().isEmpty() })
            assertTrue(playbackController.queueItems().isEmpty())
            assertEquals(0, playbackController.queueItemCount.intValue)
            assertEquals(C.INDEX_UNSET, playbackController.currentQueueIndex.intValue)
        } finally {
            controller?.disconnect()
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            context.stopService(Intent(context, PlaybackService::class.java))
        }

        assertTrue("Disconnected controller must not expose a stale queue", controller?.queueItems().isNullOrEmpty())
        assertFalse(controller?.skipToNext() ?: false)
    }

    private fun queueItem(context: Context, id: String, title: String) = PlaybackMediaItem(
        mediaId = id,
        modality = PlaybackModality.LOCAL,
        sourceUri = "android.resource://${context.packageName}/${com.paulolevill.listen.mobile.R.raw.sample_audio}",
        title = title,
        artist = "Artista de teste"
    )

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            if (condition()) return true
            SystemClock.sleep(25L)
        }
        return condition()
    }

    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)

        override val lifecycle: Lifecycle
            get() = registry

        init {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }
    }
}
