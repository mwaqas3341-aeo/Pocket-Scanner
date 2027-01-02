@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.Share
import com.pocketscan.app.util.Promo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import com.pocketscan.app.data.AppearancePreferences
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.BuildConfig
import com.pocketscan.app.ui.backup.BackupViewModel
import com.pocketscan.app.ocr.OcrScript
import com.pocketscan.app.ui.components.HomeTab
import com.pocketscan.app.ui.components.PocketScanBottomBar
import com.pocketscan.app.ui.containerFactory
import com.pocketscan.app.ui.currentContainer
import com.pocketscan.app.util.formatDate

/**
 * Profile: whose Google account the backups go to, how much space the scans take, and the
 * version — the three things a person looks for when something feels off.
 */
@Composable
fun ProfileScreen(
    onOpenBackup: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenNaming: () -> Unit,
    onOpenDriveFiles: () -> Unit,
    onSelectTab: (HomeTab) -> Unit
) {
    val container = currentContainer()
    val context = LocalContext.current

    val backupViewModel: BackupViewModel = viewModel(
        key = "backup-profile",
        factory = containerFactory<BackupViewModel> { c ->
            BackupViewModel(c.driveAuth, c.driveBackup)
        }
    )
    val backupState by backupViewModel.state.collectAsStateWithLifecycle()

    var showAppearance by remember { mutableStateOf(false) }
    var showScript by remember { mutableStateOf(false) }
    var showMeteredConsent by remember { mutableStateOf(false) }
    val autoCheck by container.updatePreferences.autoCheck.collectAsStateWithLifecycle()
    val autoDownload by container.updatePreferences.autoDownload.collectAsStateWithLifecycle()
    val allowMetered by container.updatePreferences.allowMetered.collectAsStateWithLifecycle()
    val appearance by container.appearance.mode.collectAsStateWithLifecycle()
    val ocrScript by container.ocrLanguage.script.collectAsStateWithLifecycle()
    var documentCount by remember { mutableStateOf(0) }
    var pageCount by remember { mutableStateOf(0) }
    var storageBytes by remember { mutableStateOf(0L) }

    LaunchedEffect(Unit) {
        val stats = container.repository.stats()
        documentCount = stats.documents
        pageCount = stats.pages
        storageBytes = stats.storageBytes
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Profile", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Account, storage, version",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            PocketScanBottomBar(current = HomeTab.PROFILE, onSelect = onSelectTab)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // ---- identity card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    Spacer(Modifier.size(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = when {
                                backupState.connected && backupState.accountEmail.isNotBlank() ->
                                    backupState.accountEmail
                                backupState.connected && backupState.accountName.isNotBlank() ->
                                    backupState.accountName
                                backupState.connected -> "Google Drive connected"
                                else -> "No Google account"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (backupState.connected) {
                                val where = backupState.location.ifBlank { "backup folder ready" }
                                val who = backupState.accountName
                                if (who.isNotBlank() && who != backupState.accountEmail) {
                                    "$who \u00b7 $where"
                                } else {
                                    "Connected \u00b7 $where"
                                }
                            } else {
                                "Connect to back your scans up and restore them on a new phone"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (backupState.lastBackupAt > 0) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Last backup ${formatDate(backupState.lastBackupAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onOpenBackup, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Drive backup")
                }
                OutlinedButton(onClick = onCheckForUpdates, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Updates")
                }
            }

            Spacer(Modifier.height(20.dp))

            // ---- library stats
            Text(
                "On this phone",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp)) {
                    StatRow("Scans", "$documentCount")
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    StatRow("Pages", "$pageCount")
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    StatRow("Space used", formatBytes(storageBytes))
                }
            }

            Spacer(Modifier.height(20.dp))

            // ---- files and naming
            Text(
                "Files",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    SettingsRow(
                        title = "Drive files",
                        subtitle = "See and delete what is uploaded",
                        onClick = onOpenDriveFiles
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingsRow(
                        title = "File naming",
                        subtitle = container.namePreferences.previewLabel(),
                        onClick = onOpenNaming
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // ---- appearance
            Text(
                "Appearance",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                SettingsRow(
                    title = "Theme",
                    subtitle = appearance.label,
                    onClick = { showAppearance = true }
                )
            }

            if (showAppearance) {
                AlertDialog(
                    onDismissRequest = { showAppearance = false },
                    title = { Text("Theme") },
                    text = {
                        Column {
                            AppearancePreferences.Mode.entries.forEach { mode ->
                                ListItem(
                                    headlineContent = { Text(mode.label) },
                                    supportingContent = {
                                        Text(
                                            mode.hint,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    },
                                    leadingContent = {
                                        RadioButton(
                                            selected = appearance == mode,
                                            onClick = null
                                        )
                                    },
                                    modifier = Modifier.clickable {
                                        container.appearance.current = mode
                                        showAppearance = false
                                    }
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showAppearance = false }) { Text("Close") }
                    }
                )
            }

            Spacer(Modifier.height(20.dp))

            // ---- text recognition: which script the reader reads
            Text(
                "Text recognition",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showScript = true }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Reading ${ocrScript.label}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = ocrScript.languages,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tap to change. Each script's reader downloads itself once, " +
                                "on Wi-Fi, the first time it is used.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    Text(
                        text = ocrScript.sample,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (showScript) {
                AlertDialog(
                    onDismissRequest = { showScript = false },
                    title = { Text("Which script do you scan?") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            OcrScript.entries.forEach { option ->
                                ListItem(
                                    headlineContent = {
                                        Text("${option.sample}   ${option.label}")
                                    },
                                    supportingContent = {
                                        Text(
                                            text = option.languages,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    },
                                    leadingContent = {
                                        RadioButton(
                                            selected = ocrScript == option,
                                            onClick = null
                                        )
                                    },
                                    modifier = Modifier.clickable {
                                        container.ocrLanguage.setScript(option)
                                        showScript = false
                                    }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "No on-device model exists for " +
                                    OcrScript.unsupported.joinToString(", ") +
                                    ". Those scripts are named here rather than offered, because " +
                                    "a reader that cannot read them would just produce rubbish.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showScript = false }) { Text("Close") }
                    }
                )
            }

            Spacer(Modifier.height(20.dp))

            // ---- settings
            Text(
                "Backup",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Automatic backup", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Sends new and edited scans to your Drive by itself",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = backupState.autoBackup,
                        onCheckedChange = { backupViewModel.setAutoBackup(it) }
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // ---- updates and sharing
            Text(
                "Updates",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    SwitchRow(
                        title = "Check for new versions",
                        subtitle = "Looks at the developer's release page by itself",
                        checked = autoCheck,
                        onCheckedChange = { container.updatePreferences.setAutoCheck(it) }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = "Download them in the background",
                        subtitle = "On Wi-Fi only, so it never starts a download you have to watch",
                        checked = autoDownload,
                        enabled = autoCheck,
                        onCheckedChange = { container.updatePreferences.setAutoDownload(it) }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = "Use mobile data",
                        subtitle = if (allowMetered) {
                            "Updates may also download on your mobile data"
                        } else {
                            "Off — updates wait for Wi-Fi, so no data is ever spent"
                        },
                        checked = allowMetered,
                        enabled = autoDownload,
                        onCheckedChange = { wanted ->
                            // Turning this ON costs the user money if they did not mean it, so
                            // it is the one switch here that asks first.
                            if (wanted) showMeteredConsent = true
                            else container.updatePreferences.setAllowMetered(false)
                        }
                    )
                }
            }

            if (showMeteredConsent) {
                AlertDialog(
                    onDismissRequest = { showMeteredConsent = false },
                    title = { Text("Download updates on mobile data?") },
                    text = {
                        Text(
                            "A PocketScan update is about 8 MB. If you allow this, the app may " +
                                "download one while you are on mobile data — which can use part " +
                                "of a limited data plan.\n\nWi-Fi only is the safer choice: the " +
                                "update simply waits until you are on Wi-Fi next."
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            container.updatePreferences.setAllowMetered(true)
                            // A download queued while this was off is waiting for Wi-Fi with
                            // that constraint baked in — release it now instead of leaving it
                            // stuck until the phone happens to join a Wi-Fi network.
                            runCatching {
                                com.pocketscan.app.update.UpdateDownloads
                                    .requeue(context, allowMetered = true)
                            }
                            showMeteredConsent = false
                        }) { Text("Use mobile data") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showMeteredConsent = false }) { Text("Wi-Fi only") }
                    }
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onCheckForUpdates, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Check now")
                }
                OutlinedButton(
                    onClick = { Promo.share(context) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Share app")
                }
            }

            Spacer(Modifier.height(20.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = "PocketScan v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(java.util.Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(java.util.Locale.US, "%.1f MB", mb)
    return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
}
