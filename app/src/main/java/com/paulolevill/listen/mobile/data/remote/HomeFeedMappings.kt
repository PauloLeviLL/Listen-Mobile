package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi

fun RecommendationsResponse.toRecommendedAlbumsUi(): List<RecommendedAlbumUi> =
    albums.map { it.toRecommendedAlbumUi() }

fun RecommendedAlbumResponse.toRecommendedAlbumUi(): RecommendedAlbumUi =
    RecommendedAlbumUi(
        id = id,
        title = title,
        artist = artist,
        artworkUrl = artworkUrl,
        trackCount = trackCount,
        tracks = tracks,
        sourceProvider = sourceProvider,
        sourceAlbumId = sourceAlbumId,
        tracksLoaded = tracksLoaded
    )

fun RecommendedAlbumUi.toRecommendedAlbumResponse(): RecommendedAlbumResponse =
    RecommendedAlbumResponse(
        id = id,
        title = title,
        artist = artist,
        artworkUrl = artworkUrl,
        trackCount = trackCount,
        tracks = tracks,
        sourceProvider = sourceProvider,
        sourceAlbumId = sourceAlbumId,
        tracksLoaded = tracksLoaded
    )

fun RecommendationsResponse.artists(): List<ArtistCardDto> = artists

fun YouTubeCatalogTrack.toRecommendedTrackUiFromRecommendation(): RecommendedTrackUi =
    toRecommendedTrackUi()
