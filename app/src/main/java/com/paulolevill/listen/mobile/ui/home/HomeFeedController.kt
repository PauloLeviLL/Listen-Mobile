package com.paulolevill.listen.mobile.ui.home

import com.paulolevill.listen.mobile.data.remote.toCatalogTrack
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.toRecommendedTracksUi
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationShelfResponse
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class HomeFeedFilter(val label: String) {
    ALL("Tudo"),
    RECOMMENDED("Recomendado"),
    TRENDING("Em Alta"),
    LIKED("Curtidas"),
    HISTORY("Histórico")
}

sealed interface HomeFeedLoadState {
    data object Idle : HomeFeedLoadState
    data object Loading : HomeFeedLoadState
    data object Success : HomeFeedLoadState
    data object Empty : HomeFeedLoadState
    data class Error(val message: String) : HomeFeedLoadState
}

data class HomeFeedState(
    val selectedFilter: HomeFeedFilter = HomeFeedFilter.ALL,
    val isAuthenticated: Boolean = false,
    val recommendations: RecommendationsResponse? = null,
    val recommendationsLoadId: Long = 0L,
    val recommendationsState: HomeFeedLoadState = HomeFeedLoadState.Idle,
    val trending: List<RecommendedTrackUi> = emptyList(),
    val trendingState: HomeFeedLoadState = HomeFeedLoadState.Idle,
    val liked: List<RecommendedTrackUi> = emptyList(),
    val likedState: HomeFeedLoadState = HomeFeedLoadState.Idle,
    val history: List<RecommendedTrackUi> = emptyList(),
    val historyState: HomeFeedLoadState = HomeFeedLoadState.Idle,
    val likedIds: Set<String> = emptySet()
)

class HomeFeedController(
    private val repository: HomeFeedRepository,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(HomeFeedState())
    val state: StateFlow<HomeFeedState> = _state.asStateFlow()

    private var requestGeneration = 0L
    private var recommendationsLoadSequence = 0L

private var currentUserId: String? = null

    fun setAuthenticated(userId: String?) {
        if (userId == currentUserId) return
        currentUserId = userId
        requestGeneration++
        _state.value = HomeFeedState(
            isAuthenticated = userId != null
        )
        if (userId != null) {
            loadRecommendations(force = true)
        }
    }

    fun selectFilter(filter: HomeFeedFilter) {
        if (_state.value.selectedFilter != filter) {
            _state.value = _state.value.copy(selectedFilter = filter)
        }
        load(filter)
    }

    fun refresh() {
        load(_state.value.selectedFilter, force = true)
    }

    fun toggleLike(track: RecommendedTrackUi) {
        scope.launch {
            when (val result = repository.toggleLike(track.toCatalogTrack())) {
                is ApiResult.Success<*> -> {
                    val isLiked = (result.data as? com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse)?.isLiked == true
                    _state.value = _state.value.copy(
                        likedIds = if (isLiked) _state.value.likedIds + track.id else _state.value.likedIds - track.id,
                        liked = if (isLiked) {
                            if (_state.value.liked.any { it.id == track.id }) _state.value.liked else listOf(track) + _state.value.liked
                        } else {
                            _state.value.liked.filterNot { it.id == track.id }
                        },
                        likedState = if (isLiked) {
                            HomeFeedLoadState.Success
                        } else {
                            if (_state.value.liked.filterNot { it.id == track.id }.isEmpty()) HomeFeedLoadState.Empty else HomeFeedLoadState.Success
                        }
                    )
                    loadLiked(force = true)
                }

                else -> Unit
            }
        }
    }

    private fun load(filter: HomeFeedFilter, force: Boolean = false) {
        when (filter) {
            HomeFeedFilter.ALL -> {
                if (_state.value.trending.isEmpty()) loadTrending(force = true)
                if (_state.value.isAuthenticated && _state.value.recommendations == null) loadRecommendations(force = false)
            }

            HomeFeedFilter.RECOMMENDED -> loadRecommendations(force)
            HomeFeedFilter.TRENDING -> loadTrending(force)
            HomeFeedFilter.LIKED -> Unit
            HomeFeedFilter.HISTORY -> loadHistory(true)
        }
    }

    private fun loadRecommendations(force: Boolean) {
        if (!_state.value.isAuthenticated) {
            _state.value = _state.value.copy(
                recommendationsState = HomeFeedLoadState.Error("Entre para ver recomendações personalizadas.")
            )
            return
        }
        if (!force && _state.value.recommendations != null) {
            _state.value = _state.value.copy(recommendationsState = HomeFeedLoadState.Success)
            return
        }

        val generation = ++requestGeneration
        _state.value = _state.value.copy(recommendationsState = HomeFeedLoadState.Loading)
        scope.launch {
            when (val result = repository.loadRecommendations()) {
                is ApiResult.Success<*> -> {
                    if (generation != requestGeneration) return@launch
                    val data = result.data as? RecommendationsResponse ?: return@launch
                    val isEmpty = data.shelves.all { it.tracks.isEmpty() } &&
                        data.albums.isEmpty() &&
                        data.artists.isEmpty()
                        data.artists.isEmpty()
                    _state.value = _state.value.copy(
                        recommendations = data,
                        recommendationsLoadId = ++recommendationsLoadSequence,
                        recommendationsState = if (isEmpty) HomeFeedLoadState.Empty else HomeFeedLoadState.Success
                    )
                }

                is ApiResult.HttpError -> {
                    if (generation != requestGeneration) return@launch
                    _state.value = _state.value.copy(
                        recommendationsState = HomeFeedLoadState.Error(
                            if (result.code == 401) "Sua sessão expirou. Entre novamente."
                            else "Não foi possível carregar as recomendações."
                        )
                    )
                }

                else -> {
                    if (generation != requestGeneration) return@launch
                    _state.value = _state.value.copy(
                        recommendationsState = HomeFeedLoadState.Error("Não foi possível carregar as recomendações.")
                    )
                }
            }
        }
    }

    private fun loadTrending(force: Boolean) {
        if (!force && _state.value.trending.isNotEmpty()) {
            _state.value = _state.value.copy(trendingState = HomeFeedLoadState.Success)
            return
        }

        val generation = ++requestGeneration
        _state.value = _state.value.copy(trendingState = HomeFeedLoadState.Loading)
        scope.launch {
            when (val result = repository.loadTrending()) {
                is ApiResult.Success<*> -> {
                    if (generation != requestGeneration) return@launch
                    val tracks = (result.data as? List<YouTubeCatalogTrack>).orEmpty().toRecommendedTracksUi()
                    _state.value = _state.value.copy(
                        trending = tracks,
                        trendingState = if (tracks.isEmpty()) HomeFeedLoadState.Empty else HomeFeedLoadState.Success
                    )
                }

                else -> {
                    if (generation != requestGeneration) return@launch
                    _state.value = _state.value.copy(
                        trendingState = HomeFeedLoadState.Error("Não foi possível carregar as tendências.")
                    )
                }
            }
        }
    }

    private fun loadLiked(force: Boolean) {
        if (!force && _state.value.likedState == HomeFeedLoadState.Loading) {
            return
        }

        val generation = ++requestGeneration
        _state.value = _state.value.copy(likedState = HomeFeedLoadState.Loading)
        scope.launch {
            when (val result = repository.loadLikedTracks()) {
                is ApiResult.Success<*> -> {
                    if (generation != requestGeneration) return@launch
                    val tracks = (result.data as? List<YouTubeCatalogTrack>).orEmpty().toRecommendedTracksUi()
                    _state.value = _state.value.copy(
                        liked = tracks,
                        likedIds = tracks.map { it.id }.toSet(),
                        likedState = if (tracks.isEmpty()) HomeFeedLoadState.Empty else HomeFeedLoadState.Success
                    )
                }

                is ApiResult.HttpError -> {
                    if (generation != requestGeneration) return@launch
                    _state.value = _state.value.copy(
                        likedState = HomeFeedLoadState.Error(
                            if (result.code == 401) "Sua sessão expirou. Entre novamente."
                            else "Não foi possível carregar as curtidas."
                        )
                    )
                }

                else -> {
                    if (generation != requestGeneration) return@launch
                    _state.value = _state.value.copy(
                        likedState = HomeFeedLoadState.Error("Não foi possível carregar as curtidas.")
                    )
                }
            }
        }
    }

    private fun loadHistory(force: Boolean) {
        if (!force && _state.value.historyState != HomeFeedLoadState.Idle) {
            return
        }

        val generation = ++requestGeneration
        _state.value = _state.value.copy(historyState = HomeFeedLoadState.Loading)
        scope.launch {
            when (val result = repository.loadListeningHistory()) {
                is ApiResult.Success<*> -> {
                    if (generation != requestGeneration) return@launch
                    val tracks = (result.data as? List<YouTubeCatalogTrack>).orEmpty().toRecommendedTracksUi()
                    _state.value = _state.value.copy(
                        history = tracks,
                        historyState = if (tracks.isEmpty()) HomeFeedLoadState.Empty else HomeFeedLoadState.Success
                    )
                }

                is ApiResult.HttpError -> {
                    if (generation != requestGeneration) return@launch
                    _state.value = _state.value.copy(
                        historyState = HomeFeedLoadState.Error(
                            if (result.code == 401) "Sua sessão expirou. Entre novamente."
                            else "Não foi possível carregar o histórico."
                        )
                    )
                }

                else -> {
                    if (generation != requestGeneration) return@launch
                    _state.value = _state.value.copy(
                        historyState = HomeFeedLoadState.Error("Não foi possível carregar o histórico.")
                    )
                }
            }
        }
    }
}
