package com.pocketscan.app.ui.drive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.backup.DriveAuth
import com.pocketscan.app.backup.DriveBackupManager
import kotlinx.coroutines.Dispatchers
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
        val busyId: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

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
