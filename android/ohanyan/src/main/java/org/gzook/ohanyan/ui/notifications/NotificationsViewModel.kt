package org.gzook.ohanyan.ui.notifications

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.gzook.ohanyan.SchoolApp
import org.gzook.ohanyan.data.model.Child
import org.gzook.ohanyan.data.model.ChildNotification
import org.gzook.ohanyan.data.model.NotificationDto
import org.gzook.ohanyan.data.model.combineNotifications
import org.gzook.ohanyan.ui.AppError
import org.gzook.ohanyan.ui.UiState
import org.gzook.ohanyan.ui.toAppError

/**
 * Every child's notifications in one list: the parent's children list and its
 * notifications screen, or the student's bell and notifications screen.
 */
class NotificationsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as SchoolApp).repository
    private val reads = (app as SchoolApp).notificationReads

    val children: StateFlow<List<Child>> = repo.children
    val read: StateFlow<Set<String>> = reads.read

    private val _notifications = MutableStateFlow<UiState<List<ChildNotification>>>(UiState.Loading)
    val notifications = _notifications.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()
    private var job: Job? = null

    init {
        // Adding, removing or switching a child's account changes whose notifications are shown.
        viewModelScope.launch {
            repo.children.map { list -> list.map { it.id to it.userName.lowercase() } }
                .distinctUntilChanged()
                .collect { load() }
        }
    }

    fun markRead(key: String) = reads.markRead(listOf(key))

    /**
     * Shows the cached copies at once (unless [refresh]), then fetches
     * every child in parallel. A child whose fetch fails keeps its cached copy;
     * the list is marked offline when that was down to the network or server.
     */
    fun load(refresh: Boolean = false) {
        job?.cancel()
        job = viewModelScope.launch {
            val children = repo.children.value
            try {
                if (children.isEmpty()) {
                    _notifications.value = UiState.Success(emptyList())
                    return@launch
                }
                if (!refresh) {
                    val cached = children.mapNotNull { c -> repo.cachedNotifications(c.id)?.let { c.id to it.data } }
                    _notifications.value = if (cached.isEmpty()) UiState.Loading else UiState.Success(combineNotifications(cached))
                }
                _refreshing.value = refresh || _notifications.value is UiState.Success
                _notifications.value = fetchAll(children)
            } finally {
                // A cancelled load leaves the indicator to the load that replaced it.
                if (isActive) _refreshing.value = false
            }
        }
    }

    private suspend fun fetchAll(children: List<Child>): UiState<List<ChildNotification>> = coroutineScope {
        val results = children.map { child ->
            async {
                try {
                    Result.success(repo.notifications(child.id))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure<List<NotificationDto>>(e)
                }
            }
        }.awaitAll()

        val lists = mutableListOf<Pair<String, List<NotificationDto>>>()
        var offlineSince: Long? = null
        var firstError: AppError? = null
        var anyFresh = false
        children.zip(results).forEach { (child, result) ->
            result.onSuccess {
                lists += child.id to it
                anyFresh = true
            }.onFailure { e ->
                val error = e.toAppError()
                if (firstError == null) firstError = error
                val cached = repo.cachedNotifications(child.id) ?: return@onFailure
                lists += child.id to cached.data
                if (error is AppError.NoNetwork || error is AppError.Server) {
                    offlineSince = minOf(offlineSince ?: cached.savedAt, cached.savedAt)
                }
            }
        }
        if (lists.isEmpty()) return@coroutineScope UiState.Error(firstError ?: AppError.Unknown)

        val combined = combineNotifications(lists)
        // On first use, what is already on the portal is old news; only later arrivals count as new.
        if (anyFresh && !reads.seeded) reads.markRead(combined.map { it.key })
        UiState.Success(combined, offlineSince)
    }
}
