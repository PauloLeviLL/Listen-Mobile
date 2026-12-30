package com.paulolevill.listen.mobile.data.playlist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse
import com.paulolevill.listen.mobile.ui.playlist.CoverCropRect
import com.paulolevill.listen.mobile.ui.playlist.MAX_PLAYLIST_COVER_BYTES
import com.paulolevill.listen.mobile.ui.playlist.TARGET_COVER_SIZE_PX
import java.io.ByteArrayOutputStream
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Decodifica uma imagem selecionada via Photo Picker respeitando a orientação
 * (ImageDecoder no Android 9+) e limitando a dimensão máxima para evitar OOM.
 */
fun decodeCoverBitmapFromUri(
    context: Context,
    uri: Uri,
    maxDimensionPx: Int = 2048
): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > maxDimensionPx) {
                    val ratio = maxDimensionPx.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * ratio).toInt().coerceAtLeast(1),
                        (info.size.height * ratio).toInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            var sampleSize = 1
            while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDimensionPx) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * Recorta a imagem exatamente no [cropRect] escolhido pelo usuário, redimensiona
 * para [outputSizePx]x[outputSizePx] e comprime em JPEG preservando a qualidade
 * sem exceder [maxBytes] (limite de 5 MB da Listen API).
 */
fun cropAndCompressCoverBitmap(
    source: Bitmap,
    cropRect: CoverCropRect,
    outputSizePx: Int = TARGET_COVER_SIZE_PX,
    maxBytes: Int = MAX_PLAYLIST_COVER_BYTES
): ByteArray? {
    val safeLeft = cropRect.left.coerceIn(0, (source.width - 1).coerceAtLeast(0))
    val safeTop = cropRect.top.coerceIn(0, (source.height - 1).coerceAtLeast(0))
    val safeWidth = cropRect.width.coerceIn(1, (source.width - safeLeft).coerceAtLeast(1))
    val safeHeight = cropRect.height.coerceIn(1, (source.height - safeTop).coerceAtLeast(1))

    var cropped: Bitmap? = null
    var scaled: Bitmap? = null
    return try {
        cropped = Bitmap.createBitmap(source, safeLeft, safeTop, safeWidth, safeHeight)
        scaled = if (cropped.width == outputSizePx && cropped.height == outputSizePx) {
            cropped
        } else {
            Bitmap.createScaledBitmap(cropped, outputSizePx, outputSizePx, true)
        }

        val qualities = intArrayOf(92, 85, 78, 70, 62, 54)
        for (quality in qualities) {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val bytes = out.toByteArray()
            if (bytes.size <= maxBytes) {
                return bytes
            }
        }
        null
    } catch (_: Exception) {
        null
    } finally {
        if (scaled != null && scaled !== cropped && !scaled.isRecycled) {
            scaled.recycle()
        }
        if (cropped != null && cropped !== source && !cropped.isRecycled) {
            cropped.recycle()
        }
    }
}

/**
 * Envia a capa recortada como multipart/form-data (campo `file`) para
 * `PUT /api/playlists/{id}/cover`, reutilizando o cliente autenticado.
 */
suspend fun uploadPlaylistCoverBytes(
    api: ListenApi,
    playlistId: String,
    jpegBytes: ByteArray
): ApiResult<PlaylistCoverResponse> {
    if (jpegBytes.isEmpty() || jpegBytes.size > MAX_PLAYLIST_COVER_BYTES) {
        return ApiResult.InvalidResponse("A imagem excede o limite máximo de 5 MB.")
    }
    val requestBody = jpegBytes.toRequestBody("image/jpeg".toMediaType())
    val part = MultipartBody.Part.createFormData("file", "cover.jpg", requestBody)
    return ApiClient.safeApiCall { api.uploadPlaylistCover(playlistId, part) }
}

/**
 * Remove a capa personalizada via `DELETE /api/playlists/{id}/cover`.
 */
suspend fun removePlaylistCoverRemote(
    api: ListenApi,
    playlistId: String
): ApiResult<PlaylistCoverResponse> =
    ApiClient.safeApiCall { api.deletePlaylistCover(playlistId) }
