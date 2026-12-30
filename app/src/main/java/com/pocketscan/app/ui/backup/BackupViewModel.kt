package com.pocketscan.app.ui.backup

import android.content.Intent
import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.backup.DriveAuth
import com.pocketscan.app.backup.DriveBackupManager
import com.pocketscan.app.data.db.DocumentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drive backup / restore state.
 *
 * Two rules shape this class:
 * 1. **Never prompt in the background.** Automatic backups only run with an account that has
 *    already consented; if Google asks for consent, the auto run just skips quietly and the
 *    prompt stays on the backup screen where the user expects it.
 * 2. **Never lose the reason.** Every failure ends up as a sentence in [UiState.message]
 *    instead of an exception.
 */
@OptIn(FlowPreview::class)
class BackupViewModel(
    private val auth: DriveAuth,
    private val backup: DriveBackupManager
) : ViewModel() {

    data class UiState(
        val busy: Boolean = false,
        val status: String? = null,
        val message: String? = null,
        val connected: Boolean = false,
        val autoBackup: Boolean = true,
        val lastBackupAt: Long = 0L,
        /** Set when Google needs the user to pick an account / grant access. */
        val consentRequest: IntentSender? = null,
        /** Multi-line "what exactly failed" report shown in a dialog. */
        val diagnostic: String? = null,
        /** Where backups are actually being written, so the promise matches reality. */
        val location: String = ""
    )

    private val _state = MutableStateFlow(
        UiState(
            autoBackup = backup.autoBackup,
            lastBackupAt = backup.lastBackupAt,
            connected = backup.signedIn,
            location = backup.locationLabel
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** True while an automatic run is in flight, so a manual tap can't double up. */
    private var autoRunning = false

    fun connect() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Contacting Google…") }
            when (val outcome = withContext(Dispatchers.IO) { auth.authorize() }) {
                is DriveAuth.Outcome.Token -> {
                    backup.markSignedIn()
                    _state.update {
                        it.copy(busy = false, status = null, connected = true, message = "Google Drive connected")
                    }
                }

                is DriveAuth.Outcome.NeedsConsent -> _state.update {
                    it.copy(busy = false, status = null, consentRequest = outcome.intentSender)
                }

                is DriveAuth.Outcome.Failed -> _state.update {
                    it.copy(busy = false, status = null, message = outcome.message)
                }
            }
        }
    }

    /** Called once the consent launcher has been started, so it isn't relaunched. */
    fun onConsentLaunched() {
        _state.update { it.copy(consentRequest = null) }
    }

    fun onConsentResult(intent: Intent?) {
        viewModelScope.launch {
            when (val outcome = withContext(Dispatchers.IO) { auth.handleResolution(intent) }) {
                is DriveAuth.Outcome.Token -> {
                    backup.markSignedIn()
                    _state.update {
                        it.copy(connected = true, message = "Google Drive connected — backing up now")
                    }
                    backupNow()
                }

                is DriveAuth.Outcome.NeedsConsent -> _state.update {
                    it.copy(consentRequest = outcome.intentSender)
                }

                is DriveAuth.Outcome.Failed -> _state.update { it.copy(message = outcome.message) }
            }
        }
    }

    fun disconnect() {
        auth.signOut()
        backup.markSignedOut()
        _state.update {
            it.copy(connected = false, message = "Signed out. Your scans stay in Drive, this phone can't see them until you sign in again.")
        }
    }

    fun setAutoBackup(enabled: Boolean) {
        backup.autoBackup = enabled
        _state.update { it.copy(autoBackup = enabled) }
    }

    fun backupNow() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Preparing…") }
            val result = withContext(Dispatchers.IO) {
                backup.backup { progress -> _state.update { it.copy(status = progress) } }
            }
            // A 403 usually means the cached token predates the fallback scope: drop it so the
            // next Connect asks Google again instead of repeating the same refusal.
            if (result.error?.contains("HTTP 403") == true) auth.invalidate()

            _state.update {
                it.copy(
                    busy = false,
                    status = null,
                    message = result.message,
                    connected = backup.signedIn,
                    lastBackupAt = backup.lastBackupAt
                )
            }
        }
    }

    fun restoreNow() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Looking in Drive…") }
            val result = withContext(Dispatchers.IO) {
                backup.restore { progress -> _state.update { it.copy(status = progress) } }
            }
            if (result.error?.contains("HTTP 403") == true) auth.invalidate()

            _state.update {
                it.copy(
                    busy = false,
                    status = null,
                    message = result.message,
                    connected = backup.signedIn,
                    lastBackupAt = backup.lastBackupAt,
                    location = backup.locationLabel
                )
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    /** Runs the token / API / folder check and shows the report. */
    fun diagnose() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Checking the connection…") }
            val report = withContext(Dispatchers.IO) { backup.diagnose() }
            _state.update { it.copy(busy = false, status = null, diagnostic = report) }
        }
    }

    fun dismissDiagnostic() {
        _state.update { it.copy(diagnostic = null) }
    }

    /**
     * Automatic, quiet backup: the library is watched, a change settles for [DEBOUNCE_MS], and
     * if the account is already connected the changed scans are uploaded. No account, no
     * prompt, no network traffic.
     */
    fun startAutoBackup(documents: Flow<List<DocumentEntity>>) {
        viewModelScope.launch {
            documents
                .map { list -> list.joinToString("|") { "${it.id}:${it.updatedAt}:${it.pageCount}" } }
                .distinctUntilChanged()
                .debounce(DEBOUNCE_MS)
                .collect {
                    if (autoRunning) return@collect
                    if (!backup.autoBackup || !backup.signedIn) return@collect

                    val outcome = withContext(Dispatchers.IO) { auth.authorize() }
                    if (outcome !is DriveAuth.Outcome.Token) return@collect

                    autoRunning = true
                    runCatching {
                        withContext(Dispatchers.IO) { backup.backup() }
                    }
                    autoRunning = false
                    _state.update { it.copy(lastBackupAt = backup.lastBackupAt, connected = true) }
                }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 8_000L
    }
}
