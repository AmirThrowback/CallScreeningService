package com.example.ui

import android.Manifest
import android.app.Application
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiAutoReplyClient
import com.example.data.BusyModeManager
import com.example.data.BusyModeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PreviewUiState {
    data object Idle : PreviewUiState
    data object Loading : PreviewUiState
    data class Success(val message: String) : PreviewUiState
    data class Error(val message: String) : PreviewUiState
}

data class SystemStatus(
    val isRoleSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
    val hasCallScreeningRole: Boolean = false,
    val hasSmsPermission: Boolean = false,
    val hasNotificationPermission: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
) {
    val isReadyForBusyMode: Boolean
        get() = (!isRoleSupported || hasCallScreeningRole) && hasSmsPermission
}

class BusyShieldViewModel(application: Application) : AndroidViewModel(application) {

    private val manager = BusyModeManager.getInstance(application)

    val busyState: StateFlow<BusyModeState> = manager.stateFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = BusyModeState()
    )

    private val _previewState = MutableStateFlow<PreviewUiState>(PreviewUiState.Idle)
    val previewState: StateFlow<PreviewUiState> = _previewState.asStateFlow()

    private val _systemStatus = MutableStateFlow(readSystemStatus(application))
    val systemStatus: StateFlow<SystemStatus> = _systemStatus.asStateFlow()

    fun refreshSystemStatus() {
        _systemStatus.value = readSystemStatus(getApplication())
    }

    fun setBusyModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            manager.setBusyModeEnabled(enabled)
        }
    }

    fun updateBusyReason(reason: String) {
        viewModelScope.launch {
            manager.updateBusyReason(reason)
        }
    }

    fun updateFreeTime(freeTime: String) {
        viewModelScope.launch {
            manager.updateFreeTime(freeTime)
        }
    }

    fun addVipContact(name: String, phoneNumber: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val added = manager.addVipContact(name, phoneNumber)
            onResult(added)
        }
    }

    fun removeVipContact(id: String) {
        viewModelScope.launch {
            manager.removeVipContact(id)
        }
    }

    fun clearCallLogs() {
        viewModelScope.launch {
            manager.clearCallLogs()
        }
    }

    fun generateAiPreview() {
        val snapshot = busyState.value
        viewModelScope.launch {
            _previewState.value = PreviewUiState.Loading
            try {
                val result = GeminiAutoReplyClient.generateAutoReply(
                    reason = snapshot.busyReason,
                    freeTime = snapshot.freeTime
                )
                result.fold(
                    onSuccess = { reply ->
                        _previewState.value = PreviewUiState.Success(reply)
                    },
                    onFailure = { error ->
                        Log.e(TAG, "Preview generation failed", error)
                        _previewState.value = PreviewUiState.Error(
                            error.localizedMessage ?: "Failed to generate Gemini preview."
                        )
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error in generateAiPreview", e)
                _previewState.value = PreviewUiState.Error(
                    e.localizedMessage ?: "Unexpected error generating preview."
                )
            }
        }
    }

    companion object {
        private const val TAG = "BusyShieldViewModel"

        fun readSystemStatus(context: Context): SystemStatus {
            val isRoleSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val hasRole = if (isRoleSupported) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                roleManager?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
            } else {
                true
            }
            val hasSms = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.SEND_SMS
            ) == PackageManager.PERMISSION_GRANTED

            val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }

            return SystemStatus(
                isRoleSupported = isRoleSupported,
                hasCallScreeningRole = hasRole,
                hasSmsPermission = hasSms,
                hasNotificationPermission = hasNotifications
            )
        }
    }
}
