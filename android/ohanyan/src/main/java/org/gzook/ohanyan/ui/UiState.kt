package org.gzook.ohanyan.ui

/** Generic async state for a single loaded resource. */
sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    /** [offlineSince] is set when the refresh failed and [data] is the cached copy fetched at that time. */
    data class Success<T>(val data: T, val offlineSince: Long? = null) : UiState<T>
    data class Error(val error: AppError) : UiState<Nothing>
}
