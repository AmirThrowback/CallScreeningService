package com.example.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiAutoReplyClient
import com.example.data.BusyFirestoreRepository
import com.example.data.BusyModeManager
import com.example.data.BusyModeState
import com.example.data.CallLogDoc
import com.example.data.ScreenedCallLog
import com.example.data.UserSettingsDoc
import com.example.data.VipContact
import com.example.data.VipContactDoc
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PreviewUiState {
    data object Idle : PreviewUiState
    data object Loading : PreviewUiState
    data class Success(val message: String) : PreviewUiState
    data class Error(val message: String) : PreviewUiState
}

sealed interface CloudSyncState {
    data object Syncing : CloudSyncState
    data object Synced : CloudSyncState
    data class Error(val message: String) : CloudSyncState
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

class BusyShieldViewModel(
    private val manager: BusyModeManager,
    private val repository: BusyFirestoreRepository,
    private val currentUserId: String,
    private val userDisplayName: String,
    private val userEmail: String?,
    appContext: Context
) : ViewModel() {

    private sealed interface StreamState<out T> {
        data object Loading : StreamState<Nothing>
        data class Data<T>(val value: T) : StreamState<T>
        data class Error(val message: String) : StreamState<Nothing>
    }

    private val settingsStream: StateFlow<StreamState<UserSettingsDoc?>> =
        repository.observeUserSettings(currentUserId)
            .map<UserSettingsDoc?, StreamState<UserSettingsDoc?>> { doc ->
                if (doc != null) {
                    manager.syncSettingsFromCloud(doc.busyEnabled, doc.busyReason, doc.freeTime)
                }
                StreamState.Data(doc)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing user settings", rootError)
                emit(StreamState.Error(rootError.localizedMessage ?: "Failed to sync Busy Mode settings."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = StreamState.Loading
            )

    private val vipsStream: StateFlow<StreamState<List<VipContact>>> =
        repository.observeVipContacts(currentUserId)
            .map<List<VipContactDoc>, StreamState<List<VipContact>>> { docs ->
                val domainList = docs.map { it.toDomain() }
                manager.replaceVipContacts(domainList)
                StreamState.Data(domainList)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing VIP contacts", rootError)
                emit(StreamState.Error(rootError.localizedMessage ?: "Failed to sync VIP allowlist."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = StreamState.Loading
            )

    private val logsStream: StateFlow<StreamState<List<ScreenedCallLog>>> =
        repository.observeCallLogs(currentUserId)
            .map<List<CallLogDoc>, StreamState<List<ScreenedCallLog>>> { docs ->
                val domainLogs = docs.map { it.toDomain() }
                manager.replaceCallLogs(domainLogs)
                StreamState.Data(domainLogs)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing call logs", rootError)
                emit(StreamState.Error(rootError.localizedMessage ?: "Failed to sync call logs."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = StreamState.Loading
            )

    val busyState: StateFlow<BusyModeState> = combine(
        manager.stateFlow,
        settingsStream,
        vipsStream,
        logsStream
    ) { localState, settingsState, vipsState, logsState ->
        val settingsDoc = (settingsState as? StreamState.Data)?.value
        val vips = (vipsState as? StreamState.Data)?.value ?: localState.vipContacts
        val logs = (logsState as? StreamState.Data)?.value ?: localState.callLogs
        BusyModeState(
            isBusyModeEnabled = settingsDoc?.busyEnabled ?: localState.isBusyModeEnabled,
            busyReason = settingsDoc?.busyReason ?: localState.busyReason,
            freeTime = settingsDoc?.freeTime ?: localState.freeTime,
            vipContacts = vips,
            callLogs = logs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = BusyModeState()
    )

    private val _mutationError = MutableStateFlow<String?>(null)

    val cloudSyncState: StateFlow<CloudSyncState> = combine(
        settingsStream,
        vipsStream,
        logsStream,
        _mutationError
    ) { s, v, l, mutErr ->
        val streamErr = (s as? StreamState.Error)?.message
            ?: (v as? StreamState.Error)?.message
            ?: (l as? StreamState.Error)?.message
        when {
            mutErr != null -> CloudSyncState.Error(mutErr)
            streamErr != null -> CloudSyncState.Error(streamErr)
            s is StreamState.Loading || v is StreamState.Loading || l is StreamState.Loading ->
                CloudSyncState.Syncing
            else -> CloudSyncState.Synced
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = CloudSyncState.Syncing
    )

    private val _previewState = MutableStateFlow<PreviewUiState>(PreviewUiState.Idle)
    val previewState: StateFlow<PreviewUiState> = _previewState.asStateFlow()

    private val _systemStatus = MutableStateFlow(readSystemStatus(appContext))
    val systemStatus: StateFlow<SystemStatus> = _systemStatus.asStateFlow()

    private var reasonSyncJob: Job? = null
    private var freeTimeSyncJob: Job? = null

    init {
        viewModelScope.launch {
            val localDefaults = manager.getSnapshot()
            repository.ensureUserSettingsInitialized(
                userId = currentUserId,
                displayName = userDisplayName,
                email = userEmail,
                localDefaults = localDefaults
            ).onFailure { err ->
                _mutationError.value = err.localizedMessage ?: "Failed to initialize cloud profile."
            }
        }
    }

    fun dismissSyncError() {
        _mutationError.value = null
    }

    fun refreshSystemStatus(context: Context) {
        _systemStatus.value = readSystemStatus(context)
    }

    fun setBusyModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            manager.setBusyModeEnabled(enabled)
            repository.updateBusyEnabled(currentUserId, enabled)
                .onFailure { _mutationError.value = it.localizedMessage ?: "Failed to sync Busy Mode." }
        }
    }

    fun updateBusyReason(reason: String) {
        val bounded = reason.take(160)
        viewModelScope.launch {
            manager.updateBusyReason(bounded)
        }
        reasonSyncJob?.cancel()
        reasonSyncJob = viewModelScope.launch {
            delay(450L)
            if (bounded.isNotBlank()) {
                repository.updateBusyReason(currentUserId, bounded)
                    .onFailure { _mutationError.value = it.localizedMessage ?: "Failed to sync reason." }
            }
        }
    }

    fun updateFreeTime(freeTime: String) {
        val bounded = freeTime.take(80)
        viewModelScope.launch {
            manager.updateFreeTime(bounded)
        }
        freeTimeSyncJob?.cancel()
        freeTimeSyncJob = viewModelScope.launch {
            delay(450L)
            if (bounded.isNotBlank()) {
                repository.updateFreeTime(currentUserId, bounded)
                    .onFailure { _mutationError.value = it.localizedMessage ?: "Failed to sync free time." }
            }
        }
    }

    fun addVipContact(name: String, phoneNumber: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val cleanPhone = phoneNumber.trim()
            if (BusyModeManager.normalizeDigits(cleanPhone).length < 3) {
                onResult(false)
                return@launch
            }
            val result = repository.addVipContact(currentUserId, name, cleanPhone)
            result.fold(
                onSuccess = {
                    manager.addVipContact(name, cleanPhone)
                    onResult(true)
                },
                onFailure = { err ->
                    _mutationError.value = err.localizedMessage ?: "Failed to save VIP contact."
                    onResult(false)
                }
            )
        }
    }

    fun removeVipContact(id: String) {
        viewModelScope.launch {
            manager.removeVipContact(id)
            repository.removeVipContact(currentUserId, id)
                .onFailure { _mutationError.value = it.localizedMessage ?: "Failed to remove VIP contact." }
        }
    }

    fun clearCallLogs() {
        viewModelScope.launch {
            manager.clearCallLogs()
            repository.clearCallLogs(currentUserId)
                .onFailure { _mutationError.value = it.localizedMessage ?: "Failed to clear call logs." }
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
        private const val STOP_TIMEOUT_MILLIS = 5_000L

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
