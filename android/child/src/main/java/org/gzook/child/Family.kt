package org.gzook.child

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Who is in the family and their devices, as the server last gave them. */
class FamilyBook(private val store: Store) {
    private val _family = MutableStateFlow(store.family)
    val family: StateFlow<Family?> = _family.asStateFlow()

    suspend fun load(api: Api) = save(api.family())

    fun clear() = save(null)

    private fun save(family: Family?) {
        store.family = family
        _family.value = family
    }
}
