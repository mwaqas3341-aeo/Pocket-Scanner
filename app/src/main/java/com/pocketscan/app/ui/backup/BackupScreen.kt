@file:OptIn(ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.backup

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.backup.DriveBackupManager
import com.pocketscan.app.ui.containerFactory
import com.pocketscan.app.util.formatDate
import com.pocketscan.app.util.formatDateTime

/**
 * "Google Drive backup" — connect an account, back up, restore on a new phone.
 *
 * Deliberately wordy about *where* the data goes: the hidden app-data folder, which the user
 * cannot see in Drive and which no other app can read. That sentence is the difference between
 * "the app uploaded my invoices somewhere" and a feature people trust.
 */
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    val viewModel: BackupViewModel = viewModel(
        key = "backup",
        factory = containerFactory<BackupViewModel> { container ->
            BackupViewModel(container.driveAuth, container.driveBackup)
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var deleteTarget by remember { mutableStateOf<DriveBackupManager.RemoteBackup?>(null) }

    // Load what is in Drive as soon as the screen opens, so the list is never a surprise tap away.
    LaunchedEffect(state.connected) {
        if (state.connected) viewModel.refreshRemote()
    }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onConsentResult(
            if (result.resultCode == Activity.RESULT_OK) result.data else null
        )
    }

    LaunchedEffect(state.consentRequest) {
        state.consentRequest?.let { sender ->
            viewModel.onConsentLaunched()
            runCatching {
                consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Google Drive backup", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (state.connected) "Connected" else "Not connected",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            if (!state.connected) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(16.dp)
                ) {
                    Button(
                        onClick = { viewModel.connect() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.busy
                    ) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Connect Google Drive")
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatusCard(
                    connected = state.connected,
                    busy = state.busy,
                    status = state.status,
                    lastBackupAt = state.lastBackupAt,
                    location = state.location
                )

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Where your scans go", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Into the hidden app folder of your own Google Drive. It never shows up " +
                                "in your Drive file list, no other app can read it, and PocketScan " +
                                "cannot see anything else in your Drive. Deleting PocketScan, or " +
                                "changing phones, does not touch it — sign in on the new phone and " +
                                "tap Restore.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Back up automatically", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "A few seconds after a scan changes — only the changed scans are uploaded.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.autoBackup,
                        onCheckedChange = { viewModel.setAutoBackup(it) }
                    )
                }

                Button(
                    onClick = { if (state.connected) viewModel.backupNow() else viewModel.connect() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.busy
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.connected) "Back up now" else "Connect and back up")
                }

                OutlinedButton(
                    onClick = { if (state.connected) viewModel.restoreNow() else viewModel.connect() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.busy
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Restore from Drive")
                }

                Text(
                    "Restore brings back the scans this phone does not have — it is safe to run on a " +
                        "phone that already has some of them, and safe to run twice.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (state.connected) {
                    RemoteBackupsSection(
                        items = state.remote,
                        loading = state.loadingRemote,
                        error = state.remoteError,
                        onRefresh = { viewModel.refreshRemote() },
                        onDelete = { item -> deleteTarget = item }
                    )
                }

                TextButton(onClick = { viewModel.diagnose() }, enabled = !state.busy) {
                    Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Diagnose connection")
                }

                if (state.connected) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = { viewModel.disconnect() }) {
                        Icon(Icons.Filled.CloudOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sign out of this Google account")
                    }
                }
            }

            if (state.busy) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Card {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(14.dp))
                            Text(state.status ?: "Working…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    state.diagnostic?.let { report ->
        DiagnosticDialog(text = report, onDismiss = { viewModel.dismissDiagnostic() })
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete from Google Drive?") },
            text = {
                Text(
                    "\"${target.name}\" will be removed from your Drive backup. The copy on this " +
                        "phone is not touched. The next backup uploads it again, so use this only " +
                        "if this scan should not be in Drive."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteRemote(target.documentId)
                    deleteTarget = null
                }) { Text("Delete from Drive") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

/**
 * The list of backups that are in Drive right now, each with a delete button.
 *
 * The hidden app folder cannot be browsed in the Drive app, so this list is the only honest
 * answer to "what exactly is up there?".
 */
@Composable
private fun RemoteBackupsSection(
    items: List<DriveBackupManager.RemoteBackup>,
    loading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onDelete: (DriveBackupManager.RemoteBackup) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "In Drive (${items.size})",
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.width(6.dp))
                if (loading) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onRefresh, enabled = !loading) { Text("Refresh") }
            }

            when {
                error != null -> Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )

                items.isEmpty() && !loading -> Text(
                    text = "No backups in Drive yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                else -> items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1
                            )
                            Text(
                                text = "${formatDate(item.updatedAt)} \u00b7 ${formatSize(item.sizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDelete(item) }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Delete from Drive",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "unknown size"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}

@Composable
private fun DiagnosticDialog(text: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Drive connection check") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                clipboard?.setPrimaryClip(
                    android.content.ClipData.newPlainText("PocketScan Drive check", text)
                )
            }) { Text("Copy") }
        }
    )
}

@Composable
private fun StatusCard(
    connected: Boolean,
    busy: Boolean,
    status: String?,
    lastBackupAt: Long,
    location: String
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (connected) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                contentDescription = null,
                tint = if (connected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = if (connected) "Google Drive connected" else "Not connected yet",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = when {
                        busy -> status ?: "Working…"
                        lastBackupAt > 0 -> "Last backup: ${formatDateTime(lastBackupAt)}"
                        else -> "No backup yet"
                    } + if (location.isNotBlank() && connected) " · $location" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
