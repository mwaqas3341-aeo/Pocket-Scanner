@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.ui.components.FileImage
import com.pocketscan.app.ui.containerFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The Trash: everything deleted in the last month, restorable in one tap.
 *
 * Documents stay here (and their files stay on the phone) until the user empties it or a scan
 * has been in it for 30 days — the auto-purge runs whenever this screen opens.
 */
class TrashViewModel(
    private val repository: DocumentRepository,
    /** When signed in, deleting for good also removes the Drive backup of that scan. */
    private val driveBackup: com.pocketscan.app.backup.DriveBackupManager? = null
) : ViewModel() {

    data class UiState(
        val busy: Boolean = false,
        val message: String? = null
    )

    val trash: StateFlow<List<DocumentEntity>> = repository.trash()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        // Deleting for good happens here, on a screen the user deliberately opened.
        viewModelScope.launch { repository.purgeOldTrash(30) }
    }

    fun restore(document: DocumentEntity) {
        viewModelScope.launch {
            repository.restoreDocument(document.id)
            _state.update { it.copy(message = "“${document.name}” is back in your scans") }
        }
    }

    fun deleteForever(document: DocumentEntity) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            // Drive first: if the phone copy goes and the upload fails, an orphaned archive
            // would sit in Drive with nothing to restore it to.
            val driveNote = runCatching { driveBackup?.deleteRemote(document.id) }.getOrNull()
            repository.deleteDocument(document.id)
            _state.update {
                it.copy(
                    busy = false,
                    message = buildString {
                        append("“${document.name}” deleted for good")
                        if (driveNote != null && driveNote.contains("Deleted")) {
                            append(" · also removed from Drive")
                        }
                    }
                )
            }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val doomed = trash.value
            doomed.forEach { doc ->
                runCatching { driveBackup?.deleteRemote(doc.id) }
            }
            val count = repository.emptyTrash()
            _state.update {
                it.copy(busy = false, message = if (count > 0) "Trash emptied ($count)" else "Trash was already empty")
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}

@Composable
fun TrashScreen(onBack: () -> Unit) {
    val viewModel: TrashViewModel = viewModel(
        key = "trash",
        factory = containerFactory<TrashViewModel> { container ->
            TrashViewModel(container.repository, container.driveBackup)
        }
    )

    val items by viewModel.trash.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()

    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmPurge by remember { mutableStateOf<DocumentEntity?>(null) }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        viewModel.clearMessage()
        // Recycled as a plain message; the screen itself is the feedback.
        if (message.isNotBlank()) Unit
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Trash", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (items.isEmpty()) {
                                "Empty"
                            } else {
                                "${items.size} scan(s) \u00b7 deleted items are kept for 30 days"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (items.isNotEmpty()) {
                        IconButton(onClick = { confirmEmpty = true }) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "Empty trash")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.busy) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
            }

            if (items.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Filled.RestoreFromTrash,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("Nothing deleted", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Scans you delete land here first, so a mistaken tap costs nothing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items, key = { it.id }) { document ->
                        TrashRow(
                            document = document,
                            onRestore = { viewModel.restore(document) },
                            onDeleteForever = { confirmPurge = document }
                        )
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty the trash?") },
            text = {
                Text("${items.size} scan(s) and their images will be removed from this phone. This cannot be undone.")
            },
            confirmButton = {
                Button(onClick = {
                    confirmEmpty = false
                    viewModel.emptyTrash()
                }) { Text("Empty trash") }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } }
        )
    }

    confirmPurge?.let { document ->
        AlertDialog(
            onDismissRequest = { confirmPurge = null },
            title = { Text("Delete for good?") },
            text = { Text("“${document.name}” will be removed from this phone. This cannot be undone.") },
            confirmButton = {
                Button(onClick = {
                    confirmPurge = null
                    viewModel.deleteForever(document)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmPurge = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun TrashRow(
    document: DocumentEntity,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileImage(
                path = document.thumbnailPath,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = document.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = "${document.pageCount} page(s) \u00b7 deleted ${formatDeleted(document.deletedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRestore) {
                Icon(
                    Icons.Filled.RestoreFromTrash,
                    contentDescription = "Restore",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onDeleteForever) {
                Icon(
                    Icons.Filled.DeleteForever,
                    contentDescription = "Delete for good",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun formatDeleted(deletedAt: Long?): String {
    val stamp = deletedAt ?: return "just now"
    val format = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
    return format.format(Date(stamp))
}
