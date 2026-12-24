package com.paulolevill.listen.mobile.playback

import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.paulolevill.listen.mobile.R

@UnstableApi
class PlaybackService : MediaSessionService() {

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var mediaSession: MediaSession

    private val youTubeSessionListener: (Boolean) -> Unit = { youTubeActive ->
        applySessionPlayer(youTubeActive)
    }

    override fun onCreate() {
        super.onCreate()
        YouTubePlaybackBridge.initialize(applicationContext)
        initializePlayer()
        YouTubePlaybackBridge.setSessionActiveListener(youTubeSessionListener)
    }

    private fun initializePlayer() {
        exoPlayer = ExoPlayer.Builder(this).build()
        exoPlayer.setAudioAttributes(AudioAttributes.DEFAULT, true)
        exoPlayer.setHandleAudioBecomingNoisy(true)

        val sample = PlaybackMediaItem(
            mediaId = "listen-sample-audio",
            modality = PlaybackModality.LOCAL,
            sourceUri = "android.resource://$packageName/${R.raw.sample_audio}",
            title = "Áudio de teste",
            artist = "Listen"
        )
        exoPlayer.setMediaItem(sample.toMedia3Item())
        exoPlayer.prepare()

        mediaSession = MediaSession.Builder(this, exoPlayer).build()
    }

    private fun applySessionPlayer(youTubeActive: Boolean) {
        if (!::mediaSession.isInitialized) return
        val target = if (youTubeActive) {
            YouTubePlaybackBridge.getOrCreatePlayer()
        } else {
            exoPlayer
        }
        if (mediaSession.player !== target) {
            if (youTubeActive) {
                exoPlayer.pause()
            }
            mediaSession.setPlayer(target)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession {
        return mediaSession
    }

    override fun onDestroy() {
        YouTubePlaybackBridge.clearSessionActiveListener(youTubeSessionListener)
        mediaSession.release()
        exoPlayer.release()
        super.onDestroy()
    }

    companion object {
        fun createStartIntent(context: Context): Intent {
            return Intent(context, PlaybackService::class.java)
        }
    }
}
