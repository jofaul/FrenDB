package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.frendb.sync.ConnectResult
import com.github.frendb.sync.SyncScheduler
import com.github.frendb.sync.SyncStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The settings screen's sync section. */
class SyncViewModel(
    private val scheduler: SyncScheduler,
) : ViewModel() {

    val status: StateFlow<SyncStatus> = scheduler.status.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SyncStatus(),
    )

    private val _connecting = MutableStateFlow(false)

    /** A connection attempt is running. */
    val connecting: StateFlow<Boolean> = _connecting.asStateFlow()

    fun connect(serverUrl: String, token: String, onResult: (ConnectResult) -> Unit) {
        if (_connecting.value) return
        _connecting.value = true
        viewModelScope.launch {
            try {
                onResult(scheduler.connect(serverUrl, token))
            } finally {
                _connecting.value = false
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch { scheduler.disconnect() }
    }

    fun syncNow() = scheduler.requestSync()
}
