@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pocketscan.app.data.NamePreferences
import com.pocketscan.app.ui.currentContainer

/**
 * File naming: how a new scan is called before it has been touched.
 *
 * The preview at the top updates as the choices change, so the effect is obvious without
 * scanning anything to find out.
 */
@Composable
fun NamingScreen(onBack: () -> Unit) {
    val container = currentContainer()
    val prefs = remember { container.namePreferences }

    var style by remember { mutableStateOf(prefs.style) }
    var prefix by remember { mutableStateOf(prefs.prefix) }
    var dateStyle by remember { mutableStateOf(prefs.dateStyle) }

    fun persist() {
        prefs.style = style
        prefs.prefix = prefix
        prefs.dateStyle = dateStyle
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("File naming", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "What new scans are called",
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
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // Live preview
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "Next scan will be called",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = preview(style, prefix, dateStyle),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Text("Style", style = MaterialTheme.typography.labelLarge)
            NamePreferences.Style.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(option == style) {
                            style = option
                            persist()
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = option == style,
                        onClick = {
                            style = option
                            persist()
                        }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = option.hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Word in front", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = prefix,
                onValueChange = {
                    prefix = it
                    persist()
                },
                singleLine = true,
                label = { Text("Prefix") },
                placeholder = { Text("Scan") },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "For example your name, a department, or the client this work is for.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )

            if (style != NamePreferences.Style.NUMBERED) {
                Spacer(Modifier.height(16.dp))
                Text("Date format", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NamePreferences.DateStyle.entries.forEach { option ->
                        FilterChip(
                            selected = option == dateStyle,
                            onClick = {
                                dateStyle = option
                                persist()
                            },
                            label = { Text(option.label) }
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Numbered series continues from the number of scans already in the library, " +
                        "so it never reuses a name.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(22.dp))
            Text(
                text = "Renaming one scan still works from Home: long-press it, then Rename in the bar at the bottom.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** The same formatting rule the repository uses, so the preview cannot lie. */
private fun preview(
    style: NamePreferences.Style,
    prefix: String,
    dateStyle: NamePreferences.DateStyle
): String {
    val clean = prefix.trim().ifBlank { "Scan" }
    val now = java.util.Date()
    val pattern = when (style) {
        NamePreferences.Style.DATE_TIME -> "${dateStyle.pattern}, HH:mm"
        NamePreferences.Style.DATE -> dateStyle.pattern
        NamePreferences.Style.NUMBERED -> return "$clean 001"
    }
    val format = java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
    return "$clean ${format.format(now)}"
}
