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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.ui.containerFactory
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
