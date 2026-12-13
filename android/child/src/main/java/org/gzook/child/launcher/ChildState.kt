package org.gzook.child.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.gzook.child.App
import org.gzook.child.Mode
import org.gzook.child.Timeline
import java.time.Instant
import java.time.ZoneId

/** What gzook says about the phone. [locked] is null before the first rules, [until] if the mode never ends. */
data class ChildState(val joined: Boolean, val locked: Boolean?, val until: Instant?) {
    companion object {
        private val changes = MutableStateFlow(0L)

        /** Tells the home screen to read the state again. */
        fun changed() = changes.update { it + 1 }

        /** Emits the state now and whenever it changes. */
        fun flow(app: App): Flow<ChildState> = changes.map { read(app) }.flowOn(Dispatchers.IO)

        fun read(app: App): ChildState {
            val now = Instant.now()
            val timeline = app.store.rules?.let { Timeline(it, ZoneId.systemDefault()) }
            return ChildState(
                joined = app.store.identity != null,
                locked = timeline?.mode(now)?.let { it == Mode.LOCKED },
                until = timeline?.nextChange(now),
            )
        }
    }
}
