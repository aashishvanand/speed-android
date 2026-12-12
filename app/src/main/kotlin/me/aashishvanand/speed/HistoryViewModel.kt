package me.aashishvanand.speed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.aashishvanand.speed.data.HistoryEntry
import me.aashishvanand.speed.data.HistoryHealth
import me.aashishvanand.speed.data.HistoryStore

class HistoryViewModel(private val store: Deferred<HistoryStore>) : ViewModel() {
    /** Newest first; null until the first read lands, so the empty state doesn't flash. */
    val entries: StateFlow<List<HistoryEntry>?> = flow { emitAll(store.await().entries) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val health: StateFlow<HistoryHealth> = flow { emitAll(store.await().health) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryHealth())

    fun delete(entry: HistoryEntry) = viewModelScope.launch { store.await().delete(listOf(entry.id)) }

    fun clearAll() = viewModelScope.launch { store.await().deleteAll() }
}
