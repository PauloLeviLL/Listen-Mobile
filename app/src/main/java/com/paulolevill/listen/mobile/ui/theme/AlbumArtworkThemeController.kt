package com.paulolevill.listen.mobile.ui.theme

import android.content.Context
import android.graphics.Bitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Controlador centralizado e compartilhado do tema dinâmico da faixa atual.
 *
 * - Faz uma única extração por URL de capa (com cache em memória e deduplicação em voo).
 * - Compartilha o mesmo [AlbumArtworkTheme] entre FullPlayerScreen, letras e MiniPlayer.
 * - Usa [AlbumArtworkThemeRequestGuard] para impedir que extrações antigas sobrescrevam
 *   a faixa mais recente.
 * - Executa leitura/análise de pixels fora da thread principal ([Dispatchers.Default]).
 */
class AlbumArtworkThemeController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _theme = MutableStateFlow(DEFAULT_ALBUM_ARTWORK_THEME)
    val theme: StateFlow<AlbumArtworkTheme> = _theme.asStateFlow()

    private val guard = AlbumArtworkThemeRequestGuard()
    private val themeCache = ConcurrentHashMap<String, AlbumArtworkTheme>()
    private val pendingThemes = ConcurrentHashMap<String, Deferred<AlbumArtworkTheme>>()

    private var lastTrackKey: String? = null
    private var lastArtworkUrl: String? = null

    fun updateTrack(trackKey: String?, artworkUrl: String?) {
        val normalizedUrl = artworkUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (trackKey == lastTrackKey && normalizedUrl == lastArtworkUrl) {
            return
        }
        lastTrackKey = trackKey
        lastArtworkUrl = normalizedUrl

        val requestVersion = guard.start()

        if (trackKey == null || normalizedUrl == null) {
            _theme.value = DEFAULT_ALBUM_ARTWORK_THEME
            return
        }

        themeCache[normalizedUrl]?.let { cached ->
            _theme.value = cached
            return
        }

        scope.launch {
            val resolved = getOrExtractTheme(normalizedUrl)
            if (guard.isCurrent(requestVersion)) {
                _theme.value = resolved
            }
        }
    }

    private suspend fun getOrExtractTheme(url: String): AlbumArtworkTheme {
        themeCache[url]?.let { return it }

        val existing = pendingThemes[url]
        if (existing != null) {
            return existing.await()
        }

        val deferred = scope.async(Dispatchers.IO) {
            try {
                extractThemeFromUrl(url)
            } catch (_: Exception) {
                DEFAULT_ALBUM_ARTWORK_THEME
            }
        }

        val race = pendingThemes.putIfAbsent(url, deferred)
        if (race != null) {
            deferred.cancel()
            return race.await()
        }

        return try {
            val result = deferred.await()
            themeCache[url] = result
            result
        } finally {
            pendingThemes.remove(url)
        }
    }

    private suspend fun extractThemeFromUrl(url: String): AlbumArtworkTheme {
        val loader = SingletonImageLoader.get(context)
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(ARTWORK_SAMPLE_SIZE, ARTWORK_SAMPLE_SIZE)
            .allowHardware(false)
            .build()

        val result = loader.execute(request)
        if (result !is SuccessResult) {
            return DEFAULT_ALBUM_ARTWORK_THEME
        }

        val rawBitmap = result.image.toBitmap()
        return withContext(Dispatchers.Default) {
            extractThemeFromBitmap(rawBitmap)
        }
    }

    private fun extractThemeFromBitmap(source: Bitmap): AlbumArtworkTheme {
        val scaled = if (source.width == ARTWORK_SAMPLE_SIZE && source.height == ARTWORK_SAMPLE_SIZE) {
            source
        } else {
            Bitmap.createScaledBitmap(source, ARTWORK_SAMPLE_SIZE, ARTWORK_SAMPLE_SIZE, true)
        }

        return try {
            val pixels = IntArray(ARTWORK_SAMPLE_SIZE * ARTWORK_SAMPLE_SIZE)
            scaled.getPixels(
                pixels,
                0,
                ARTWORK_SAMPLE_SIZE,
                0,
                0,
                ARTWORK_SAMPLE_SIZE,
                ARTWORK_SAMPLE_SIZE
            )
            resolveAlbumArtworkThemeFromPixels(pixels)
        } finally {
            if (scaled !== source && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private companion object {
        const val ARTWORK_SAMPLE_SIZE = 48
    }
}
