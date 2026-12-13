package org.gzook.child

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The child's requests to the parents. The child is told once about each answer and each expired request. */
class AskLog(private val context: Context, private val store: Store) {
    private val _asks = MutableStateFlow(store.asks.orEmpty())
    val asks: StateFlow<List<Ask>> = _asks.asStateFlow()

    /** Loads the requests from the server. */
    suspend fun load(api: Api) = update(api.asks())

    /** Keeps a request that was just sent, before the next load. */
    @Synchronized
    fun sent(ask: Ask) = save(_asks.value.filterNot { it.id == ask.id } + ask)

    @Synchronized
    fun update(fresh: List<Ask>) {
        val ended = ended(_asks.value, fresh)
        save(fresh)
        for (ask in ended) Notifications.showAnswer(context, ask)
    }

    private fun save(list: List<Ask>) {
        store.asks = list
        _asks.value = list
    }

    companion object {
        /** The requests that were open in [old] and were answered or expired in [new]. Withdrawn ones need no news. */
        fun ended(old: List<Ask>, new: List<Ask>): List<Ask> {
            val open = old.filter { it.status == AskStatus.OPEN }.map { it.id }.toSet()
            return new.filter { it.id in open && it.status != AskStatus.OPEN && it.status != AskStatus.CANCELLED }
        }
    }
}
