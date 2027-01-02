package com.pocketscan.app.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowCircleUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.pocketscan.app.update.DownloadState
import com.pocketscan.app.update.UpdateInfo

/**
 * The update prompt: what's new, "Update now" or "Later".
 *
 * "Update now" opens the APK download in the browser, so no special install
 * permission is needed and the user stays in control of the install step.
 */
@Composable
fun UpdateAvailableDialog(
    info: UpdateInfo,
    installedVersion: String,
    download: DownloadState = DownloadState.Idle,
    onUpdateNow: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onLater: () -> Unit,
    onCancelDownload: () -> Unit = {},
    /** "Use mobile data" while a download is queued but waiting for Wi-Fi. */
    onAllowMobileData: () -> Unit = {}
) {
    val busy = download is DownloadState.InProgress
    AlertDialog(
        onDismissRequest = onLater,
        icon = {
            Icon(
                imageVector = Icons.Filled.ArrowCircleUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Update available") },
        text = {
            Column {
                Text(
                    text = "PocketScan ${info.versionName} is ready. " +
                        "You're on ${installedVersion}.",
                    style = MaterialTheme.typography.bodyMedium
                )

                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "What's new",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(10.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = info.notes.take(1200),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                when (download) {
                    is DownloadState.InProgress -> {
                        LinearProgressIndicator(
                            progress = { download.percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = buildString {
                                append("Downloading in the background… ${download.percent}%")
                                if (download.total > 0) {
                                    append(
                                        "  ·  ${download.bytes / 1_048_576} of " +
                                            "${download.total / 1_048_576} MB"
                                    )
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "You can close PocketScan — the download keeps going and " +
                                "you'll get a notification when it's ready to install.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = onCancelDownload,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                        ) {
                            Text("Cancel download", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    is DownloadState.Waiting -> {
                        Text(
                            text = com.pocketscan.app.update.UpdateQueue.waitingLine(
                                download.mobileDataAllowed
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!download.mobileDataAllowed) {
                            TextButton(
                                onClick = onAllowMobileData,
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Use mobile data (about 8 MB)",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    is DownloadState.Failed -> Text(
                        text = "${download.message}. Tap \"Download page\" to get it in your browser instead.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )

                    else -> Text(
                        text = "PocketScan downloads the APK and opens the installer for you. " +
                            "If Android blocks it, use \"Download page\". Your scans stay on this device.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (download is DownloadState.Ready) {
                    Text(
                        text = "The APK is already downloaded — tap Install to finish.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (download !is DownloadState.InProgress) {
                    TextButton(
                        onClick = onOpenInBrowser,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                    ) {
                        Text("Download page", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onUpdateNow, enabled = !busy) {
                Text(if (download is DownloadState.Ready) "Install" else "Update now")
            }
        },
        dismissButton = {
            // Never "Later" while a download is running: closing the dialog doesn't stop it.
            TextButton(onClick = onLater) {
                Text(if (download is DownloadState.InProgress) "Hide" else "Later")
            }
        }
    )
}
