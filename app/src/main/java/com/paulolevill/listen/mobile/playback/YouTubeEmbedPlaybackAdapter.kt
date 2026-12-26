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

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val eventGate = YouTubeEmbedEventGate()
    private val pendingCommands = YouTubeEmbedPendingCommands()
    private val mutableState = MutableStateFlow(YouTubeEmbedPlaybackState())
    private val json = Json { ignoreUnknownKeys = true }
    private var pageLoaded = false
    private var pollInFlight = false
    private var pollToken = 0L
    private var immediatePollRequested = false
    private var discardNextSnapshotPosition = false
    private var lastPlayIntentGeneration = -1L
    private var lastPlayIntentMediaId: String? = null
    private var lastPlayIntentValue: Boolean? = null
    private var released = false
    private var initializationStarted = false
    private var lastViewVisible = false
    private var backgroundPlaybackEnabled = true
    private var webView: BackgroundPlaybackWebView? =
        YouTubeEmbedWebViewPool.acquire(appContext)

    override val state: StateFlow<YouTubeEmbedPlaybackState> = mutableState

    /** Attach this same view from the Compose host; null after release, never a crash. */
    val view: WebView?
        get() = webView

    private val pollRunnable = object : Runnable {
        override fun run() {
            pollSnapshot()
        }
    }

    init {
        checkMainThread()
        val playerView = requireNotNull(webView)
        playerView.shouldKeepActive = ::shouldKeepActive
        playerView.setBackgroundColor(Color.BLACK)
        playerView.minimumWidth = dp(playerView, MIN_VIEWPORT_DP)
        playerView.minimumHeight = dp(playerView, MIN_VIEWPORT_DP)
        playerView.settings.javaScriptEnabled = true
        playerView.settings.domStorageEnabled = true
        playerView.settings.mediaPlaybackRequiresUserGesture = false
        playerView.settings.allowFileAccess = false
        playerView.settings.allowContentAccess = false
        playerView.webChromeClient = WebChromeClient()
        playerView.onResume()
        playerView.resumeTimers()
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
            playerView.onResume()
            playerView.resumeTimers()
            updatePolling()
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

    override fun invalidatePendingCommands() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            pendingCommands.clear()
        } else {
            mainHandler.post { if (!released) pendingCommands.clear() }
        }
    }

    override suspend fun loadTrack(track: YouTubeEmbedTrack, startPositionMs: Long) {
        if (released) return
        if (!track.videoId.matches(VIDEO_ID_PATTERN)) {
            withContext(Dispatchers.Main.immediate) {
                pendingCommands.clear()
                publishError(track, YouTubeEmbedPlaybackMapper.playerError(2))
            }
            return
        }
        if (startPositionMs < 0L) {
            withContext(Dispatchers.Main.immediate) {
                pendingCommands.clear()
                publishError(track, YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.PLAYER_ERROR))
            }
            return
        }

        withContext(Dispatchers.Main.immediate) {
            if (!released) pendingCommands.invalidateBound()
        }
        initialize()
        withContext(Dispatchers.Main.immediate) {
            if (released || !eventGate.canSendCommand()) return@withContext
            val generation = eventGate.beginTrack(track)
            val pending = pendingCommands.take(
                generation = generation,
                mediaId = track.mediaId,
                videoId = track.videoId
            )
            mutableState.value = YouTubeEmbedPlaybackState(
                track = track,
                status = YouTubeEmbedPlaybackStatus.LOADING,
                durationMs = track.durationMs
            )
            discardNextSnapshotPosition = false
            evaluate(
                "window.ListenYouTube && window.ListenYouTube.loadTrack(" +
                        "$generation,${quote(track.mediaId)},${quote(track.videoId)},${startPositionMs / 1_000.0});"
            )
            pending?.let { flushPendingCommands(generation, track, it) }
            startBackgroundPolling()
        }
    }

    override suspend fun play() {
        withContext(Dispatchers.Main.immediate) {
            if (released) return@withContext
            val track = eventGate.track
            if (track == null || !eventGate.canSendCommand()) {
                pendingCommands.setPlayWhenReady(
                    value = true,
                    generation = track?.let { eventGate.generation },
                    mediaId = track?.mediaId,
                    videoId = track?.videoId
                )
                return@withContext
            }
            requestPlayWhenReady(true, eventGate.generation, track)
        }
    }

    override suspend fun pause() {
        withContext(Dispatchers.Main.immediate) {
            if (released) return@withContext
            val track = eventGate.track
            if (track == null || !eventGate.canSendCommand()) {
                pendingCommands.setPlayWhenReady(
                    value = false,
                    generation = track?.let { eventGate.generation },
                    mediaId = track?.mediaId,
                    videoId = track?.videoId
                )
                return@withContext
            }
            requestPlayWhenReady(false, eventGate.generation, track)
        }
    }

    override suspend fun seekTo(positionMs: Long) {
        if (positionMs < 0L) return
        withContext(Dispatchers.Main.immediate) {
            if (released) return@withContext
            val track = eventGate.track
            if (track == null || !eventGate.canSendCommand()) {
                pendingCommands.setSeek(
                    positionMs = positionMs,
                    generation = track?.let { eventGate.generation },
                    mediaId = track?.mediaId,
                    videoId = track?.videoId
                )
                return@withContext
            }
            dispatchSeek(eventGate.generation, track, positionMs)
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
        pendingCommands.clear()
        lastPlayIntentGeneration = -1L
        lastPlayIntentMediaId = null
        lastPlayIntentValue = null
        initializationStarted = false
        stopPolling()
        val hadLoadedPage = pageLoaded
        pageLoaded = false
        initializationStarted = false
        val oldView = webView
        webView = null
        if (oldView != null) {
            oldView.shouldKeepActive = null
            (oldView.parent as? ViewGroup)?.removeView(oldView)
            if (hadLoadedPage) {
                oldView.evaluateJavascript(
                    "window.ListenYouTube && window.ListenYouTube.destroy && " +
                            "window.ListenYouTube.destroy();",
                    null
                )
            }
            oldView.stopLoading()
            oldView.webChromeClient = null
            oldView.webViewClient = WebViewClient()
            // Garante que o iframe atual pare de tocar ao trocar de modalidade/item.
            oldView.loadUrl("about:blank")
            oldView.removeAllViews()
            oldView.onPause()
            YouTubeEmbedWebViewPool.release(oldView)
        }
        mutableState.value = YouTubeEmbedPlaybackState()
    }

    private fun shouldKeepActive(): Boolean =
        !released && backgroundPlaybackEnabled && (pageLoaded || initializationStarted)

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
        mainHandler.removeCallbacks(pollRunnable)
        // Se um snapshot já está em voo, apenas pedimos uma nova consulta
        // imediata ao fim dele. Incrementar um token aqui descartaria o
        // callback atual e encerraria o loop de atualização de progresso.
        if (pollInFlight) {
            immediatePollRequested = true
            return
        }
        pollSnapshot()
    }

    private fun pollSnapshot() {
        val playerView = webView ?: return
        if (released || !pageLoaded || pollInFlight) return
        if (!lastViewVisible && !backgroundPlaybackEnabled) return
        pollInFlight = true
        val token = ++pollToken
        playerView.evaluateJavascript("window.ListenYouTube && window.ListenYouTube.snapshot();") { value ->
            if (token != pollToken) return@evaluateJavascript
            pollInFlight = false
            if (released || !pageLoaded) return@evaluateJavascript
            if (!value.isNullOrBlank() && value != "null") processSnapshot(value)
            if (released || token != pollToken) return@evaluateJavascript
            if (immediatePollRequested) {
                immediatePollRequested = false
                mainHandler.removeCallbacks(pollRunnable)
                mainHandler.post(pollRunnable)
            } else if (isVisible(playerView) || backgroundPlaybackEnabled) {
                mainHandler.removeCallbacks(pollRunnable)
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
        if (released) return
        if (!eventGate.acceptsSnapshot(
                snapshotGeneration = snapshot.generation,
                snapshotMediaId = snapshot.mediaId,
                snapshotVideoId = snapshot.videoId
            )
        ) return

        snapshot.events.forEach { event ->
            if (!eventMatchesSnapshot(event, snapshot)) return@forEach
            processEvent(event)
            if (released) return
        }

        val track = eventGate.track ?: return
        if (snapshot.generation != eventGate.generation || snapshot.mediaId != track.mediaId ||
            snapshot.videoId != track.videoId
        ) return

        val discardPosition = discardNextSnapshotPosition
        discardNextSnapshotPosition = false
        val current = mutableState.value
        mutableState.value = current.copy(
            positionMs = if (discardPosition) {
                current.positionMs
            } else {
                snapshot.positionSeconds?.toNonNegativeMillisOrNull() ?: current.positionMs
            },
            durationMs = snapshot.durationSeconds?.toPositiveMillisOrNull() ?: current.durationMs
        )
    }

    private fun eventMatchesSnapshot(
        event: YouTubePlayerEvent,
        snapshot: YouTubePlayerSnapshot
    ): Boolean = event.generation == snapshot.generation &&
        event.mediaId == snapshot.mediaId &&
        event.videoId == snapshot.videoId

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
            if (current.track == null && current.error == null) {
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

    private fun flushPendingCommands(
        generation: Long,
        track: YouTubeEmbedTrack,
        pending: YouTubeEmbedPendingCommand
    ) {
        if (!pending.hasCommand) return
        pending.seekPositionMs?.let { positionMs ->
            dispatchSeek(generation, track, positionMs)
        }
        when (pending.playWhenReady) {
            true -> dispatchPlayWhenReady(true, generation, track)
            false -> dispatchPlayWhenReady(false, generation, track)
            null -> Unit
        }
    }

    private fun requestPlayWhenReady(
        playWhenReady: Boolean,
        generation: Long,
        track: YouTubeEmbedTrack
    ) {
        if (shouldSkipPlayWhenReady(playWhenReady, generation, track)) return
        dispatchPlayWhenReady(playWhenReady, generation, track)
    }

    private fun shouldSkipPlayWhenReady(
        playWhenReady: Boolean,
        generation: Long,
        track: YouTubeEmbedTrack
    ): Boolean {
        if (lastPlayIntentGeneration != generation ||
            lastPlayIntentMediaId != track.mediaId ||
            lastPlayIntentValue != playWhenReady
        ) return false
        val status = mutableState.value.status
        return if (playWhenReady) {
            status in setOf(
                YouTubeEmbedPlaybackStatus.LOADING,
                YouTubeEmbedPlaybackStatus.PLAYING,
                YouTubeEmbedPlaybackStatus.BUFFERING
            )
        } else {
            status in setOf(
                YouTubeEmbedPlaybackStatus.INITIALIZING,
                YouTubeEmbedPlaybackStatus.LOADING,
                YouTubeEmbedPlaybackStatus.READY,
                YouTubeEmbedPlaybackStatus.PLAYING,
                YouTubeEmbedPlaybackStatus.PAUSED,
                YouTubeEmbedPlaybackStatus.BUFFERING
            )
        }
    }

    private fun dispatchPlayWhenReady(
        playWhenReady: Boolean,
        generation: Long,
        track: YouTubeEmbedTrack
    ) {
        if (playWhenReady) {
            webView?.onResume()
            webView?.resumeTimers()
        }
        val method = if (playWhenReady) "play" else "pause"
        evaluate(
            "window.ListenYouTube && window.ListenYouTube.$method(" +
                    "$generation,${quote(track.mediaId)});"
        )
        lastPlayIntentGeneration = generation
        lastPlayIntentMediaId = track.mediaId
        lastPlayIntentValue = playWhenReady
        startBackgroundPolling()
    }

    private fun dispatchSeek(
        generation: Long,
        track: YouTubeEmbedTrack,
        positionMs: Long
    ) {
        evaluate(
            "window.ListenYouTube && window.ListenYouTube.seekTo(" +
                    "$generation,${quote(track.mediaId)},${positionMs / 1_000.0});"
        )
        // Um snapshot já em voo pode ter lido o tempo anterior ao seek.
        if (pollInFlight) discardNextSnapshotPosition = true
        val current = mutableState.value
        if (current.track?.mediaId == track.mediaId) {
            val durationMs = current.durationMs?.takeIf { it > 0L }
            mutableState.value = current.copy(
                positionMs = durationMs?.let { positionMs.coerceAtMost(it) } ?: positionMs
            )
        }
        startBackgroundPolling()
    }

    private fun evaluate(script: String) {
        if (!released) webView?.evaluateJavascript(script, null)
    }

    private fun failInitialization(error: YouTubeEmbedPlaybackError) {
        if (released) return
        pendingCommands.clear()
        lastPlayIntentGeneration = -1L
        lastPlayIntentMediaId = null
        lastPlayIntentValue = null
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
        pollToken += 1L
        pollInFlight = false
        immediatePollRequested = false
        discardNextSnapshotPosition = false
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

    private fun Double?.toNonNegativeMillisOrNull(): Long? = this
        ?.takeIf { it.isFinite() && it >= 0.0 }
        ?.times(1_000.0)
        ?.toLong()

    private fun Double?.toPositiveMillisOrNull(): Long? = this
        ?.takeIf { it.isFinite() && it > 0.0 }
        ?.times(1_000.0)
        ?.toLong()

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
        private const val POLL_INTERVAL_MS = 250L
        private const val INITIALIZATION_TIMEOUT_MS = 20_000L
        private val VIDEO_ID_PATTERN = Regex("^[A-Za-z0-9_-]{11}$")
    }
}