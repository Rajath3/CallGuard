package com.callguard.app.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CallGuardUiState(
    val isMonitoring: Boolean = false,
    val isCallActive: Boolean = false,
    val isScreenLocked: Boolean = false,
    val isFloatingButtonVisible: Boolean = false,
    val isStrictLockEnabled: Boolean = false
)

/**
 * In-memory state holder only. Nothing is persisted to disk or sent anywhere.
 */
object CallGuardState {
    private val _state = MutableStateFlow(CallGuardUiState())
    val state: StateFlow<CallGuardUiState> = _state.asStateFlow()

    fun setMonitoring(monitoring: Boolean) {
        _state.update { it.copy(isMonitoring = monitoring) }
    }

    fun setCallActive(active: Boolean) {
        _state.update { it.copy(isCallActive = active) }
    }

    fun setScreenLocked(locked: Boolean) {
        _state.update { it.copy(isScreenLocked = locked) }
    }

    fun setFloatingButtonVisible(visible: Boolean) {
        _state.update { it.copy(isFloatingButtonVisible = visible) }
    }

    fun setStrictLockEnabled(enabled: Boolean) {
        _state.update { it.copy(isStrictLockEnabled = enabled) }
    }

    fun reset() {
        _state.update { current ->
            CallGuardUiState(isStrictLockEnabled = current.isStrictLockEnabled)
        }
    }
}
