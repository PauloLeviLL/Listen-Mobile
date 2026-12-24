package com.paulolevill.listen.mobile.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Dono no escopo do processo da sessão YouTube Embed.
 *
 * Mantém o adaptador ativo, o [YouTubeEmbedMediaPlayer] que representa essa sessão
 * para o Media3 e a fila global refletida na timeline da sessão. O
 * [PlaybackService] apenas escuta as mudanças de player ativo e troca o player do
 * MediaSession entre ExoPlayer e YouTube, sem conhecer a WebView diretamente.
 */
@UnstableApi
object YouTubePlaybackBridge {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val playerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var applicationContext: Context? = null
    private var mediaPlayer: YouTubeEmbedMediaPlayer? = null
    private var activeAdapter: YouTubeEmbedPlaybackAdapter? = null
    private var queueItems: List<PlaybackQueueItem> = emptyList()
    private var queueIndex: Int = PlaybackQueue.INDEX_NONE
    private var onPlayAtRequested: ((Int) -> Unit)? = null
    private var sessionActiveListener: ((Boolean) -> Unit)? = null

    fun initialize(context: Context) {
        if (applicationContext == null) {
            applicationContext = context.applicationContext
        }
    }

    val isYouTubeSessionActive: Boolean
        get() = activeAdapter != null

    /** Cria um adaptador real apoiado na WebView única mantida no pool da aplicação. */
    fun createAdapter(context: Context): YouTubeEmbedPlaybackAdapter {
        initialize(context)
        return WebViewYouTubeEmbedPlaybackAdapter(context)
    }

    /** Registra o player ativo do MediaSession; recebe imediatamente o estado atual. */
    fun setSessionActiveListener(listener: ((Boolean) -> Unit)?) {
        runOnMain {
            sessionActiveListener = listener
            listener?.invoke(activeAdapter != null)
        }
    }

    fun clearSessionActiveListener(listener: ((Boolean) -> Unit)? = null) {
        runOnMain {
            if (listener == null || sessionActiveListener === listener) {
                sessionActiveListener = null
            }
        }
    }

    fun onActiveAdapterChanged(adapter: YouTubeEmbedPlaybackAdapter?) {
        runOnMain {
            activeAdapter = adapter
            if (adapter != null) {
                getOrCreatePlayer().attachAdapter(adapter)
                sessionActiveListener?.invoke(true)
            } else {
                mediaPlayer?.attachAdapter(null)
                sessionActiveListener?.invoke(false)
            }
        }
    }

    fun updateQueue(items: List<PlaybackQueueItem>, currentIndex: Int) {
        runOnMain {
            queueItems = items.toList()
            queueIndex = currentIndex
            mediaPlayer?.refreshState()
        }
    }

    fun setQueueNavigation(onPlayAt: ((Int) -> Unit)?) {
        runOnMain {
            onPlayAtRequested = onPlayAt
            mediaPlayer?.refreshState()
        }
    }

    /** O [PlaybackService] chama na main thread para obter o Player da sessão YouTube. */
    fun getOrCreatePlayer(): YouTubeEmbedMediaPlayer {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "O player da sessão YouTube precisa ser acessado na main thread."
        }
        initializeRequiredContext()
        val existing = mediaPlayer
        if (existing != null) return existing
        return YouTubeEmbedMediaPlayer(playerScope).also { player ->
            player.queueProvider = {
                if (activeAdapter == null) {
                    null
                } else {
                    YouTubeMediaQueueSnapshot(
                        items = queueItems,
                        currentIndex = queueIndex,
                        onPlayAt = { index -> onPlayAtRequested?.invoke(index) }
                    )
                }
            }
            mediaPlayer = player
        }
    }

    private fun initializeRequiredContext() {
        // O contexto é apenas uma referência de aplicação para o adaptador real ser
        // criado antes do service; o player em si não depende dele.
        if (applicationContext == null) {
            throw IllegalStateException("YouTubePlaybackBridge não foi inicializado.")
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
