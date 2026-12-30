package com.pocketscan.app.ui.share

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketscan.app.scan.ShareQuality

/**
 * "How big should the file be?" — asked before anything is shared or saved.
 *
 * The three choices are the same everywhere in the app (single document, several documents,
 * gallery save) so the behaviour is predictable: Good shrinks the most, Excellent keeps the
 * most detail.
 */
@Composable
fun ShareQualityDialog(
    title: String = "Choose file size",
    confirmLabel: String = "Continue",
    onDismiss: () -> Unit,
    onPick: (ShareQuality) -> Unit
) {
    var picked by remember { mutableStateOf(ShareQuality.BEST) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                ShareQuality.entries.forEach { quality ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = picked == quality,
                                onClick = { picked = quality }
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = picked == quality,
                            onClick = { picked = quality }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(quality.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "${quality.blurb}  ·  ${quality.detail}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(picked) }) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
