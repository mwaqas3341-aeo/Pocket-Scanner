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
        val location: String = "",
        /** What is in the backup folder right now — the list with the delete buttons. */
        /** The Google account signed in, so the app can name it instead of "connected". */
        val accountEmail: String = "",
        val accountName: String = "",
        val remote: List<DriveBackupManager.RemoteBackup> = emptyList(),
        val loadingRemote: Boolean = false,
        val remoteError: String? = null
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

    init {
        // The access token lives in memory; the "connected" flag is persisted. After a restart
        // those disagree, so ask Google for a token quietly before the screen trusts the flag.
        viewModelScope.launch {
            val authorized = ensureToken(promptOnConsent = false)
            _state.update {
                it.copy(
                    accountEmail = backup.accountEmail,
                    accountName = backup.accountName
                )
            }
            if (authorized) refreshAccountEmail()
        }
    }

    /** Which Gmail address this phone backs up to — asked once, then remembered. */
    private suspend fun refreshAccountEmail() {
        val email = withContext(Dispatchers.IO) { backup.refreshAccount() }
        _state.update {
            it.copy(accountEmail = email, accountName = backup.accountName)
        }
    }

    /**
     * Guarantees a usable access token before anything touches Drive.
     *
     * Returns false when Google needs the user (consent) or the account refused — in both cases
     * the reason is already in [UiState], and the caller must not continue.
     */
    private suspend fun ensureToken(promptOnConsent: Boolean): Boolean =
        when (val outcome = withContext(Dispatchers.IO) { auth.authorize() }) {
            is DriveAuth.Outcome.Token -> {
                backup.markSignedIn()
                _state.update { it.copy(connected = true) }
                refreshAccountEmail()
                true
            }

            is DriveAuth.Outcome.NeedsConsent -> {
                _state.update { current ->
                    current.copy(
                        connected = false,
                        consentRequest = if (promptOnConsent) outcome.intentSender else null
                    )
                }
                false
            }

            is DriveAuth.Outcome.Failed -> {
                _state.update { it.copy(connected = false, message = outcome.message) }
                false
            }
        }

    fun connect() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Contacting Google…") }
            val ok = ensureToken(promptOnConsent = true)
            _state.update {
                it.copy(
                    busy = false,
                    status = null,
                    message = if (ok) "Google Drive connected" else it.message
                )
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
            _state.update { it.copy(busy = true, status = "Signing in to Google…") }
            if (!ensureToken(promptOnConsent = true)) {
                _state.update { it.copy(busy = false, status = null) }
                return@launch
            }
            _state.update { it.copy(status = "Preparing…") }
            val result = withContext(Dispatchers.IO) {
                backup.backup { progress -> _state.update { it.copy(status = progress) } }
            }
            // A 403 usually means the cached token predates the fallback scope: drop it so the
            // next Connect asks Google again instead of repeating the same refusal.
            val needsReconsent = result.error?.contains("HTTP 403") == true
            if (needsReconsent) auth.invalidate()

            _state.update {
                it.copy(
                    busy = false,
                    status = null,
                    message = result.message,
                    connected = if (needsReconsent) false else backup.signedIn,
                    lastBackupAt = backup.lastBackupAt
                )
            }
        }
    }

    fun restoreNow() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Signing in to Google…") }
            if (!ensureToken(promptOnConsent = true)) {
                _state.update { it.copy(busy = false, status = null) }
                return@launch
            }
            _state.update { it.copy(status = "Looking in Drive…") }
            val result = withContext(Dispatchers.IO) {
                backup.restore { progress -> _state.update { it.copy(status = progress) } }
            }
            val needsReconsent = result.error?.contains("HTTP 403") == true
            if (needsReconsent) auth.invalidate()

            _state.update {
                it.copy(
                    busy = false,
                    status = null,
                    message = result.message,
                    connected = if (needsReconsent) false else backup.signedIn,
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
            _state.update { it.copy(busy = true, status = "Signing in to Google…") }
            if (!ensureToken(promptOnConsent = true)) {
                // Say plainly why there is nothing to check, instead of pretending to diagnose.
                _state.update {
                    it.copy(
                        busy = false,
                        status = null,
                        diagnostic = "Not signed in to Google Drive — \"Connect Google Drive\" was " +
                            "not completed. Tap it and finish the Google screen, then run this check."
                    )
                }
                return@launch
            }
            _state.update { it.copy(status = "Checking the connection…") }
            val report = withContext(Dispatchers.IO) { backup.diagnose() }
            _state.update { it.copy(busy = false, status = null, diagnostic = report) }
        }
    }

    fun dismissDiagnostic() {
        _state.update { it.copy(diagnostic = null) }
    }

    /** Reads the backup folder so the screen can list (and delete) what is in Drive. */
    fun refreshRemote() {
        if (_state.value.loadingRemote) return
        viewModelScope.launch {
            _state.update { it.copy(loadingRemote = true, remoteError = null) }
            if (!ensureToken(promptOnConsent = false)) {
                _state.update {
                    it.copy(
                        loadingRemote = false,
                        remoteError = if (it.connected) null else "Connect Google Drive to see what is backed up"
                    )
                }
                return@launch
            }
            val result = withContext(Dispatchers.IO) { backup.listRemote() }
            _state.update {
                it.copy(
                    loadingRemote = false,
                    remote = result.items,
                    remoteError = result.error
                )
            }
        }
    }

    /** Removes one scan from Drive — the fix for "the wrong file went up". */
    fun deleteRemote(documentId: String) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Deleting from Drive\u2026") }
            if (!ensureToken(promptOnConsent = true)) {
                _state.update { it.copy(busy = false, status = null) }
                return@launch
            }
            val message = withContext(Dispatchers.IO) { backup.deleteRemote(documentId) }
            val result = withContext(Dispatchers.IO) { backup.listRemote() }
            _state.update {
                it.copy(
                    busy = false,
                    status = null,
                    message = message,
                    remote = result.items,
                    remoteError = result.error
                )
            }
        }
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
