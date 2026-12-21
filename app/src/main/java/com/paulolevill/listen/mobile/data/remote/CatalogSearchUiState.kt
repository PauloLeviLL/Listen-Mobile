package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse

sealed interface CatalogSearchUiState {
    data object Idle : CatalogSearchUiState
    data object Loading : CatalogSearchUiState
    data class Success(val data: CatalogSearchOverviewResponse) : CatalogSearchUiState
    data object Empty : CatalogSearchUiState
    data class Error(val message: String) : CatalogSearchUiState
}
