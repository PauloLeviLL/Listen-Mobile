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

    override fun onCreate() {
        super.onCreate()
        initializePlayer()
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

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession {
        return mediaSession
    }

    override fun onDestroy() {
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
