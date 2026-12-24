package com.paulolevill.listen.mobile.playback

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.MainThread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

/** Real IFrame adapter. Supports background continuation without pausing when hidden. */
class WebViewYouTubeEmbedPlaybackAdapter(context: Context) : YouTubeEmbedPlaybackAdapter {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val eventGate = YouTubeEmbedEventGate()
    private val mutableState = MutableStateFlow(YouTubeEmbedPlaybackState())
    private val json = Json { ignoreUnknownKeys = true }
    private var webView: PlayerWebView? = PlayerWebView(context).also { it.visibilityChanged = ::onVisibilityChanged }
    private var pageLoaded = false
    private var pollInFlight = false
    private var pollGeneration = 0L
    private var released = false
    private var initializationStarted = false
    private var lastViewVisible = false
    private var backgroundPlaybackEnabled = true

    override val state: StateFlow<YouTubeEmbedPlaybackState> = mutableState

    /** Attach this same view from the Compose host; do not construct another WebView. */
    val view: WebView
        get() = checkNotNull(webView) { "O adaptador do YouTube já foi liberado." }

    private val pollRunnable = object : Runnable {
        override fun run() {
            pollSnapshot()
        }
    }

    init {
        checkMainThread()
        val playerView = requireNotNull(webView)
        playerView.setBackgroundColor(Color.BLACK)
        playerView.minimumWidth = dp(playerView, MIN_VIEWPORT_DP)
        playerView.minimumHeight = dp(playerView, MIN_VIEWPORT_DP)
        playerView.settings.javaScriptEnabled = true
        playerView.settings.domStorageEnabled = true
        playerView.settings.mediaPlaybackRequiresUserGesture = true
        playerView.settings.allowFileAccess = false
        playerView.settings.allowContentAccess = false
        playerView.webChromeClient = WebChromeClient()
        playerView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (released) return
                pageLoaded = true
                updatePolling()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (released) return
                if (request.isForMainFrame) {
                    failInitialization(pageLoadError(error.errorCode))
                } else if (request.url.toString().contains("youtube.com/iframe_api")) {
                    failInitialization(
                        YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.NETWORK_UNAVAILABLE)
                    )
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (!released && request.url.toString().contains("youtube.com/iframe_api") &&
                    errorResponse.statusCode >= 400
                ) {
                    failInitialization(
                        YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.NETWORK_UNAVAILABLE)
                    )
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                return request.url.host != appIdHost(view.context)
            }
        }
    }

    fun setBackgroundPlaybackEnabled(enabled: Boolean) {
        backgroundPlaybackEnabled = enabled
        if (enabled && !released) {
            mainHandler.post {
                webView?.onResume()
                webView?.resumeTimers()
                startBackgroundPolling()
            }
        }
    }

    fun onHostForeground() {
        if (released) return
        mainHandler.post {
            val playerView = webView ?: return@post
            playerView.onResume()
            playerView.resumeTimers()
            updatePolling()
            if (backgroundPlaybackEnabled && mutableState.value.status == YouTubeEmbedPlaybackStatus.PLAYING) {
                startBackgroundPolling()
            }
        }
    }

    fun onHostBackground() {
        if (released) return
        mainHandler.post {
            val playerView = webView ?: return@post
            // Mantém o WebView e os timers ativos para continuar tocando em segundo plano.
            playerView.resumeTimers()
            if (backgroundPlaybackEnabled &&
                (mutableState.value.status == YouTubeEmbedPlaybackStatus.PLAYING ||
                        mutableState.value.status == YouTubeEmbedPlaybackStatus.BUFFERING)
            ) {
                startBackgroundPolling()
            } else {
                stopPolling()
            }
        }
    }

    override suspend fun initialize() {
        val shouldLoad = withContext(Dispatchers.Main.immediate) {
            if (released) return@withContext null
            if (eventGate.canSendCommand()) return@withContext false
            if (initializationStarted && mutableState.value.status == YouTubeEmbedPlaybackStatus.INITIALIZING) {
                return@withContext false
            }

            initializationStarted = true
            pageLoaded = false
            eventGate.beginInitialization()
            mutableState.value = YouTubeEmbedPlaybackState(
                status = YouTubeEmbedPlaybackStatus.INITIALIZING
            )

            try {
                val html = requireNotNull(webView).context.assets.open(ASSET_FILE)
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
                requireNotNull(webView).loadDataWithBaseURL(
                    "https://${appIdHost(requireNotNull(webView).context)}/",
                    html,
                    "text/html",
                    "UTF-8",
                    null
                )
                true
            } catch (_: Exception) {
                failInitialization(
                    YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.INITIALIZATION_FAILED)
                )
                false
            }
        }

        if (shouldLoad == null) return
        if (!shouldLoad && eventGate.canSendCommand()) return

        when (awaitYouTubeEmbedInitialization(mutableState, INITIALIZATION_TIMEOUT_MS)) {
            YouTubeEmbedInitializationResult.Ready -> Unit
            is YouTubeEmbedInitializationResult.Failed -> Unit
            YouTubeEmbedInitializationResult.TimedOut -> withContext(Dispatchers.Main.immediate) {
                if (!released && !eventGate.canSendCommand() &&
                    mutableState.value.status == YouTubeEmbedPlaybackStatus.INITIALIZING
                ) {
                    failInitialization(
                        YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.INITIALIZATION_TIMEOUT)
                    )
                }
            }
        }
    }

    override suspend fun loadTrack(track: YouTubeEmbedTrack, startPositionMs: Long) {
        if (released) return
        if (!track.videoId.matches(VIDEO_ID_PATTERN)) {
            publishError(track, YouTubeEmbedPlaybackMapper.playerError(2))
            return
        }
        if (startPositionMs < 0L) {
            publishError(track, YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.PLAYER_ERROR))
            return
        }

        initialize()
        withContext(Dispatchers.Main.immediate) {
            if (released || !eventGate.canSendCommand()) return@withContext
            val generation = eventGate.beginTrack(track)
            mutableState.value = YouTubeEmbedPlaybackState(
                track = track,
                status = YouTubeEmbedPlaybackStatus.LOADING,
                durationMs = track.durationMs
            )
            evaluate(
                "window.ListenYouTube && window.ListenYouTube.loadTrack(" +
                        "$generation,${quote(track.mediaId)},${quote(track.videoId)},${startPositionMs / 1_000.0});"
            )
            startBackgroundPolling()
        }
    }

    override suspend fun play() {
        initialize()
        withContext(Dispatchers.Main.immediate) {
            val track = eventGate.track ?: return@withContext
            if (released || !eventGate.canSendCommand()) return@withContext
            webView?.onResume()
            webView?.resumeTimers()
            evaluate(
                "window.ListenYouTube && window.ListenYouTube.play(" +
                        "${eventGate.generation},${quote(track.mediaId)});"
            )
            startBackgroundPolling()
        }
    }

    override suspend fun pause() {
        initialize()
        withContext(Dispatchers.Main.immediate) {
            val track = eventGate.track ?: return@withContext
            if (released || !eventGate.canSendCommand()) return@withContext
            evaluate(
                "window.ListenYouTube && window.ListenYouTube.pause(" +
                        "${eventGate.generation},${quote(track.mediaId)});"
            )
        }
    }

    override suspend fun seekTo(positionMs: Long) {
        if (positionMs < 0L) return
        initialize()
        withContext(Dispatchers.Main.immediate) {
            val track = eventGate.track ?: return@withContext
            if (released || !eventGate.canSendCommand()) return@withContext
            evaluate(
                "window.ListenYouTube && window.ListenYouTube.seekTo(" +
                        "${eventGate.generation},${quote(track.mediaId)},${positionMs / 1_000.0});"
            )
        }
    }

    override fun release() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            releaseOnMainThread()
        } else {
            mainHandler.post(::releaseOnMainThread)
        }
    }

    @MainThread
    private fun releaseOnMainThread() {
        if (released) return
        released = true
        eventGate.release()
        initializationStarted = false
        stopPolling()
        pageLoaded = false
        val oldView = webView
        webView = null
        if (oldView != null) {
            oldView.visibilityChanged = null
            (oldView.parent as? ViewGroup)?.removeView(oldView)
            oldView.stopLoading()
            oldView.webChromeClient = null
            oldView.webViewClient = WebViewClient()
            oldView.removeAllViews()
            oldView.destroy()
        }
        mutableState.value = YouTubeEmbedPlaybackState()
    }

    private fun onVisibilityChanged() {
        if (released) return
        updatePolling()
    }

    private fun updatePolling() {
        val playerView = webView ?: return
        val visible = pageLoaded && playerView.isAttachedToWindow &&
                playerView.visibility == View.VISIBLE &&
                playerView.windowVisibility == View.VISIBLE &&
                playerView.width >= dp(playerView, MIN_VIEWPORT_DP) &&
                playerView.height >= dp(playerView, MIN_VIEWPORT_DP)
        lastViewVisible = visible
        if (pageLoaded && (visible || backgroundPlaybackEnabled)) {
            startBackgroundPolling()
        } else {
            stopPolling()
        }
    }

    private fun startBackgroundPolling() {
        if (released || !pageLoaded) return
        pollGeneration += 1L
        mainHandler.removeCallbacks(pollRunnable)
        pollSnapshot()
    }

    private fun pollSnapshot() {
        val playerView = webView ?: return
        if (released || !pageLoaded || pollInFlight) return
        if (!lastViewVisible && !backgroundPlaybackEnabled) return
        pollInFlight = true
        val generation = pollGeneration
        playerView.evaluateJavascript("window.ListenYouTube && window.ListenYouTube.snapshot();") { value ->
            pollInFlight = false
            if (released || generation != pollGeneration) return@evaluateJavascript
            if (!value.isNullOrBlank() && value != "null") processSnapshot(value)
            if (!released && generation == pollGeneration && (isVisible(playerView) || backgroundPlaybackEnabled)) {
                mainHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
            }
        }
    }

    private fun processSnapshot(encoded: String) {
        val snapshot = try {
            json.decodeFromString<YouTubePlayerSnapshot>(encoded)
        } catch (_: Exception) {
            return
        }

        snapshot.events.forEach(::processEvent)
        if (released) return
        val track = eventGate.track ?: return
        if (snapshot.generation != eventGate.generation || snapshot.mediaId != track.mediaId ||
            snapshot.videoId != track.videoId
        ) return

        val current = mutableState.value
        mutableState.value = current.copy(
            positionMs = snapshot.positionSeconds.toMillisOrNull() ?: current.positionMs,
            durationMs = snapshot.durationSeconds.toMillisOrNull() ?: current.durationMs
        )
    }

    private fun processEvent(event: YouTubePlayerEvent) {
        if (event.kind == "apiLoadError") {
            failInitialization(
                YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.NETWORK_UNAVAILABLE)
            )
            return
        }
        if (event.kind == "ready") {
            if (!eventGate.markReady()) return
            initializationStarted = true
            val current = mutableState.value
            if (current.error == null) {
                mutableState.value = current.copy(status = YouTubeEmbedPlaybackStatus.READY)
            }
            return
        }
        if (!eventGate.accepts(event.toPlaybackEvent())) return

        val track = eventGate.track ?: return
        when (event.kind) {
            "state" -> {
                val mapped = event.value?.let(YouTubeEmbedPlaybackMapper::playerState) ?: return
                mutableState.value = mutableState.value.copy(
                    status = mapped,
                    error = null
                )
            }
            "error" -> {
                val error = YouTubeEmbedPlaybackMapper.playerError(event.value ?: -1)
                mutableState.value = mutableState.value.copy(status = error.status, error = error)
            }
            "autoplayBlocked" -> {
                val error = YouTubeEmbedPlaybackMapper.programmaticPlaybackBlocked()
                mutableState.value = mutableState.value.copy(status = error.status, error = error)
            }
            else -> return
        }
        if (mutableState.value.durationMs == null) {
            mutableState.value = mutableState.value.copy(durationMs = track.durationMs)
        }
    }

    private fun YouTubePlayerEvent.toPlaybackEvent() = YouTubeEmbedPlayerEvent(
        kind = kind,
        generation = generation,
        mediaId = mediaId,
        videoId = videoId,
        value = value
    )

    private fun evaluate(script: String) {
        if (!released) webView?.evaluateJavascript(script, null)
    }

    private fun failInitialization(error: YouTubeEmbedPlaybackError) {
        if (released) return
        initializationStarted = false
        stopPolling()
        lastViewVisible = false
        mutableState.value = mutableState.value.copy(status = error.status, error = error)
    }

    private fun publishError(track: YouTubeEmbedTrack, error: YouTubeEmbedPlaybackError) {
        if (released) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            mutableState.value = YouTubeEmbedPlaybackState(
                track = track,
                status = error.status,
                durationMs = track.durationMs,
                error = error
            )
        } else {
            mainHandler.post { publishError(track, error) }
        }
    }

    private fun stopPolling() {
        pollGeneration += 1L
        pollInFlight = false
        mainHandler.removeCallbacks(pollRunnable)
    }

    private fun pageLoadError(code: Int): YouTubeEmbedPlaybackError {
        val kind = when (code) {
            WebViewClient.ERROR_HOST_LOOKUP,
            WebViewClient.ERROR_CONNECT,
            WebViewClient.ERROR_TIMEOUT,
            WebViewClient.ERROR_IO -> YouTubeEmbedPlaybackErrorKind.NETWORK_UNAVAILABLE
            else -> YouTubeEmbedPlaybackErrorKind.PAGE_LOAD_FAILED
        }
        return YouTubeEmbedPlaybackError(kind)
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "A WebView do player YouTube precisa ser criada na main thread."
        }
    }

    private fun isVisible(view: WebView): Boolean = view.isAttachedToWindow &&
            view.visibility == View.VISIBLE && view.windowVisibility == View.VISIBLE &&
            view.width >= dp(view, MIN_VIEWPORT_DP) && view.height >= dp(view, MIN_VIEWPORT_DP)

    private fun dp(view: View, value: Int): Int = (value * view.resources.displayMetrics.density).toInt()

    private fun appIdHost(context: Context): String = context.packageName.lowercase()

    private fun quote(value: String): String = json.encodeToString(serializer<String>(), value)

    private fun Double?.toMillisOrNull(): Long? = this
        ?.takeIf { it.isFinite() && it > 0.0 }
        ?.times(1_000.0)
        ?.toLong()

    private class PlayerWebView(context: Context) : WebView(context) {
        var visibilityChanged: (() -> Unit)? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            visibilityChanged?.invoke()
        }

        override fun onDetachedFromWindow() {
            visibilityChanged?.invoke()
            super.onDetachedFromWindow()
        }

        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(visibility)
            visibilityChanged?.invoke()
        }

        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            visibilityChanged?.invoke()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            visibilityChanged?.invoke()
        }
    }

    @Serializable
    private data class YouTubePlayerSnapshot(
        val generation: Long = 0L,
        val mediaId: String? = null,
        val videoId: String? = null,
        val positionSeconds: Double? = null,
        val durationSeconds: Double? = null,
        val events: List<YouTubePlayerEvent> = emptyList()
    )

    @Serializable
    private data class YouTubePlayerEvent(
        val kind: String,
        val generation: Long = 0L,
        val mediaId: String? = null,
        val videoId: String? = null,
        val value: Int? = null
    )

    companion object {
        private const val ASSET_FILE = "youtube_embed_player.html"
        private const val MIN_VIEWPORT_DP = 200
        private const val POLL_INTERVAL_MS = 500L
        private const val INITIALIZATION_TIMEOUT_MS = 20_000L
        private val VIDEO_ID_PATTERN = Regex("^[A-Za-z0-9_-]{11}$")
    }
}