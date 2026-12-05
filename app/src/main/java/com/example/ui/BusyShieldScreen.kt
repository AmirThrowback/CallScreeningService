package com.example.ui

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusyShieldScreen(
    viewModel: BusyShieldViewModel,
    userEmailOrName: String,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val busyState by viewModel.busyState.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()
    val systemStatus by viewModel.systemStatus.collectAsStateWithLifecycle()
    val cloudSyncState by viewModel.cloudSyncState.collectAsStateWithLifecycle()

    var showAddVipDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(cloudSyncState) {
        if (cloudSyncState is CloudSyncState.Error) {
            snackbarHostState.showSnackbar((cloudSyncState as CloudSyncState.Error).message)
            viewModel.dismissSyncError()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshSystemStatus(context)
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemStatus(context)
        if (!granted) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("SMS permission is needed to send auto-replies.")
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshSystemStatus(context)
    }

    val requestCallScreeningRole: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                if (!roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                    roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                } else {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("BusyShield is already your active Call Screening app.")
                    }
                }
            } else {
                val intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                runCatching { roleLauncher.launch(intent) }.onFailure {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Open Default Apps in Settings to select BusyShield for Caller ID & Spam.")
                    }
                }
            }
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Call Screening Role requires Android 10 (API 29) or higher.")
            }
        }
    }

    val requestSmsPermission: () -> Unit = {
        if (systemStatus.hasSmsPermission) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("SEND_SMS permission is already granted.")
            }
        } else {
            smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
        }
    }

    val requestNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (systemStatus.hasNotificationPermission) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Call alerts are already enabled.")
                }
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Call alerts are enabled automatically on this Android version.")
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineLarge
                        )
                        if (userEmailOrName.isNotBlank()) {
                            Text(
                                text = userEmailOrName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    CloudSyncBadge(state = cloudSyncState)
                    IconButton(
                        onClick = onSignOutClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                            contentDescription = stringResource(R.string.cd_sign_out),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            val isExpanded = maxWidth >= 840.dp
            val scrollState = rememberScrollState()

            if (isExpanded) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 1120.dp)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        ShieldHeroCard(
                            busyState = busyState,
                            systemStatus = systemStatus,
                            onToggleBusyMode = { enabled ->
                                viewModel.setBusyModeEnabled(enabled)
                            }
                        )
                        BusyContextCard(
                            reason = busyState.busyReason,
                            freeTime = busyState.freeTime,
                            onReasonChange = viewModel::updateBusyReason,
                            onFreeTimeChange = viewModel::updateFreeTime
                        )
                        GeminiStudioCard(
                            previewState = previewState,
                            onGeneratePreview = viewModel::generateAiPreview
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        PermissionsReadinessSection(
                            status = systemStatus,
                            onRequestCallScreeningRole = requestCallScreeningRole,
                            onRequestSmsPermission = requestSmsPermission,
                            onRequestNotificationPermission = requestNotificationPermission
                        )
                        VipAllowlistCard(
                            vips = busyState.vipContacts,
                            onAddVipClick = { showAddVipDialog = true },
                            onRemoveVip = viewModel::removeVipContact
                        )
                        CallActivityCard(
                            logs = busyState.callLogs,
                            onClearLogs = viewModel::clearCallLogs
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ShieldHeroCard(
                        busyState = busyState,
                        systemStatus = systemStatus,
                        onToggleBusyMode = { enabled ->
                            viewModel.setBusyModeEnabled(enabled)
                        }
                    )
                    PermissionsReadinessSection(
                        status = systemStatus,
                        onRequestCallScreeningRole = requestCallScreeningRole,
                        onRequestSmsPermission = requestSmsPermission,
                        onRequestNotificationPermission = requestNotificationPermission
                    )
                    BusyContextCard(
                        reason = busyState.busyReason,
                        freeTime = busyState.freeTime,
                        onReasonChange = viewModel::updateBusyReason,
                        onFreeTimeChange = viewModel::updateFreeTime
                    )
                    GeminiStudioCard(
                        previewState = previewState,
                        onGeneratePreview = viewModel::generateAiPreview
                    )
                    VipAllowlistCard(
                        vips = busyState.vipContacts,
                        onAddVipClick = { showAddVipDialog = true },
                        onRemoveVip = viewModel::removeVipContact
                    )
                    CallActivityCard(
                        logs = busyState.callLogs,
                        onClearLogs = viewModel::clearCallLogs
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showAddVipDialog) {
        AddVipDialog(
            onDismiss = { showAddVipDialog = false },
            onConfirm = { name, phone ->
                viewModel.addVipContact(name, phone) { added ->
                    if (added) {
                        showAddVipDialog = false
                    } else {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Enter a valid phone number (at least 3 digits).")
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun CloudSyncBadge(state: CloudSyncState) {
    val (icon, label, tint) = when (state) {
        CloudSyncState.Synced -> Triple(
            Icons.Outlined.CloudDone,
            stringResource(R.string.cloud_synced_label),
            MaterialTheme.colorScheme.secondary
        )
        CloudSyncState.Syncing -> Triple(
            Icons.Outlined.CloudSync,
            "Syncing",
            MaterialTheme.colorScheme.primary
        )
        is CloudSyncState.Error -> Triple(
            Icons.Outlined.CloudOff,
            "Sync Error",
            MaterialTheme.colorScheme.error
        )
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = tint.copy(alpha = 0.14f),
        modifier = Modifier.padding(end = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint
            )
        }
    }
}

@Composable
private fun AddVipDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, phone: String) -> Unit
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var pickerHint by rememberSaveable { mutableStateOf<String?>(null) }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val contactUri = result.data?.data
            if (contactUri != null) {
                val picked = readPickedPhoneContact(context, contactUri)
                if (picked != null) {
                    name = picked.first
                    phone = picked.second
                    pickerHint = null
                } else {
                    pickerHint = "Could not read a phone number from that contact."
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add VIP Contact") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = {
                        val pickIntent = Intent(
                            Intent.ACTION_PICK,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                        )
                        runCatching { contactPickerLauncher.launch(pickIntent) }.onFailure {
                            pickerHint = "No Contacts app available; enter number below."
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Contacts,
                        contentDescription = stringResource(R.string.cd_pick_contact)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Pick from Contacts")
                }

                if (pickerHint != null) {
                    Text(
                        text = pickerHint.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name (optional)") },
                    placeholder = { Text("e.g. Mom, Sarah") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vip_name_input")
                )

                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone Number") },
                    placeholder = { Text("e.g. +1 555 234 5678") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vip_phone_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, phone) },
                modifier = Modifier.testTag("confirm_add_vip_button")
            ) {
                Text("Save VIP")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun readPickedPhoneContact(context: Context, uri: Uri): Pair<String, String>? {
    val projection = arrayOf(
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
        ContactsContract.CommonDataKinds.Phone.NUMBER
    )
    return runCatching {
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val displayName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                if (number.isNotBlank()) displayName to number else null
            } else {
                null
            }
        }
    }.getOrNull()
}
