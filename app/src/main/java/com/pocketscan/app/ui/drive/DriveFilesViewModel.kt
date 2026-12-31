package com.pocketscan.app.ui.drive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.backup.DriveAuth
import com.pocketscan.app.backup.DriveBackupManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Drive tab: what is up there, with rename and delete.
 *
 * The hidden app-data folder cannot be opened in the Drive app, so this list is the only place
 * a person can see their own backups — and the only place they can pull a wrong one back out.
 */
class DriveFilesViewModel(
    private val auth: DriveAuth,
    private val backup: DriveBackupManager
) : ViewModel() {

    data class UiState(
        val loading: Boolean = false,
        val connected: Boolean = false,
        val accountEmail: String = "",
        val accountName: String = "",
        val location: String = "",
        val items: List<DriveBackupManager.RemoteBackup> = emptyList(),
        val error: String? = null,
        val message: String? = null,
        val busyId: String? = null,
        /** documentId → small cached preview image on disk. */
        val thumbnails: Map<String, String> = emptyMap(),
        /** The file the user opened, with its pages decoded. */
        val preview: DriveBackupManager.RemotePreview? = null,
        val previewLoading: Boolean = false
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var thumbnailJob: Job? = null

    fun load() {
        if (_state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }

            when (val outcome = withContext(Dispatchers.IO) { auth.authorize() }) {
                is DriveAuth.Outcome.Token -> Unit
                is DriveAuth.Outcome.NeedsConsent -> {
                    _state.update {
                        it.copy(
                            loading = false,
                            connected = false,
                            error = "Not connected to Google Drive. Open Profile → Drive backup and tap Connect."
                        )
                    }
                    return@launch
                }

                is DriveAuth.Outcome.Failed -> {
                    _state.update {
                        it.copy(loading = false, connected = false, error = outcome.message)
                    }
                    return@launch
                }
            }

            val email = withContext(Dispatchers.IO) { backup.refreshAccount() }
            val result = withContext(Dispatchers.IO) { backup.listRemote() }
            _state.update {
                it.copy(
                    loading = false,
                    connected = true,
                    accountEmail = email,
                    accountName = backup.accountName,
                    location = backup.locationLabel,
                    items = result.items,
                    error = result.error
                )
            }
            startThumbnails(result.items)
        }
    }

    /**
     * Builds one small preview per file, one at a time, in the background — the list appears
     * immediately and the pictures fill in. Cached on disk, so the second visit is instant.
     */
    /**
     * Fills in the row pictures two at a time.
     *
     * Sequential was slow enough to watch (each thumbnail is a download); unbounded would open
     * a dozen connections to Google at once. Two keeps the list filling visibly fast without
     * tripping over the network.
     */
    private fun startThumbnails(items: List<DriveBackupManager.RemoteBackup>) {
        thumbnailJob?.cancel()
        thumbnailJob = viewModelScope.launch {
            val todo = items.filter { !_state.value.thumbnails.containsKey(it.documentId) }
            todo.chunked(2).forEach { pair ->
                pair.map { item ->
                    async(Dispatchers.IO) {
                        val file = runCatching { backup.thumbnailFor(item) }.getOrNull()
                        if (file != null) {
                            _state.update {
                                it.copy(thumbnails = it.thumbnails + (item.documentId to file.absolutePath))
                            }
                        }
                    }
                }.awaitAll()
            }
        }
    }

    /** Opens a backup for viewing — pages first, decisions afterwards. */
    fun openPreview(documentId: String) {
        if (_state.value.previewLoading) return
        viewModelScope.launch {
            _state.update { it.copy(previewLoading = true, message = null) }
            val preview = withContext(Dispatchers.IO) {
                runCatching { backup.openRemote(documentId) }.getOrNull()
            }
            _state.update {
                it.copy(
                    previewLoading = false,
                    preview = preview,
                    error = preview?.error ?: it.error
                )
            }
        }
    }

    fun closePreview() = _state.update { it.copy(preview = null, previewLoading = false) }

    /** Puts every scan this phone is missing back — the safe fix after opening the wrong file. */
    fun restoreMissing() {
        if (_state.value.busyId != null) return
        viewModelScope.launch {
            _state.update { it.copy(busyId = "restore", previewLoading = true) }
            val result = withContext(Dispatchers.IO) { runCatching { backup.restore() }.getOrNull() }
            val listed = withContext(Dispatchers.IO) { backup.listRemote() }
            _state.update {
                it.copy(
                    busyId = null,
                    previewLoading = false,
                    message = result?.message ?: "Restore failed — check your connection",
                    items = listed.items,
                    error = listed.error
                )
            }
        }
    }

    fun delete(documentId: String) {
        if (_state.value.busyId != null) return
        viewModelScope.launch {
            _state.update { it.copy(busyId = documentId) }
            val message = withContext(Dispatchers.IO) { backup.deleteRemote(documentId) }
            val result = withContext(Dispatchers.IO) { backup.listRemote() }
            _state.update {
                it.copy(
                    busyId = null,
                    message = message,
                    items = result.items,
                    error = result.error
                )
            }
        }
    }

    fun rename(documentId: String, name: String) {
        if (_state.value.busyId != null) return
        viewModelScope.launch {
            _state.update { it.copy(busyId = documentId) }
            val message = withContext(Dispatchers.IO) { backup.renameRemote(documentId, name) }
            val result = withContext(Dispatchers.IO) { backup.listRemote() }
            _state.update {
                it.copy(
                    busyId = null,
                    message = message,
                    items = result.items,
                    error = result.error
                )
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun clearError() = _state.update { it.copy(error = null) }
}
