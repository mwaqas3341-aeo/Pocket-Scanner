package com.pocketscan.app.ui.sheets

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.backup.DriveApi
import com.pocketscan.app.backup.DriveAuth
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.ocr.OcrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Table → Google Sheets".
 *
 * The scan is read once for its word boxes, the boxes are grouped into a table, and the table
 * goes up to Drive as a spreadsheet. Nothing is written into the phone's own text — the scan
 * stays a scan, this is a copy for the sheet.
 */
class SheetExportViewModel(
    private val repository: DocumentRepository,
    private val engine: OcrEngine,
    private val auth: DriveAuth,
    private val driveApi: DriveApi,
    private val documentId: String,
    /** Uploads continue if the user leaves; see [DocumentViewModel] for the same reasoning. */
    private val workScope: CoroutineScope? = null
) : ViewModel() {

    private val scope: CoroutineScope get() = workScope ?: viewModelScope

    data class UiState(
        val loading: Boolean = true,
        val status: String = "Reading the page…",
        /** Preview of the first rows, so the user can see what is about to be uploaded. */
        val preview: List<List<String>> = emptyList(),
        val rows: Int = 0,
        val columns: Int = 0,
        val documentName: String = "",
        val busy: Boolean = false,
        val message: String? = null,
        val sheetUrl: String? = null,
        val sheetName: String? = null,
        /** True when Drive accepted the upload but kept it as CSV. */
        val asCsv: Boolean = false,
        val consentRequest: IntentSender? = null,
        /** Nothing tabular was found — the screen says so instead of uploading junk. */
        val noTable: Boolean = false
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var csvFile: java.io.File? = null

    init {
        analyze()
    }

    fun analyze() {
        scope.launch {
            _state.update { it.copy(loading = true, status = "Looking for a table…", noTable = false) }
            val result = withContext(Dispatchers.Default) {
                repository.extractTable(documentId, engine) { progress ->
                    _state.update { it.copy(status = progress.label) }
                }
            }
            if (result == null) {
                _state.update {
                    it.copy(
                        loading = false,
                        status = "",
                        noTable = true,
                        message = "No table found. A table needs at least two rows and two " +
                            "columns of text with clear gaps between them."
                    )
                }
                return@launch
            }
            csvFile = result.csv
            _state.update {
                it.copy(
                    loading = false,
                    status = "",
                    preview = result.table.preview(8),
                    rows = result.rows,
                    columns = result.columns,
                    documentName = result.documentName
                )
            }
        }
    }

    /** Creates the sheet, asking Google for consent first when the token has gone stale. */
    fun createSheet() {
        if (_state.value.busy) return
        val csv = csvFile
        if (csv == null) {
            _state.update { it.copy(message = "There is no CSV to upload yet") }
            return
        }
        scope.launch {
            _state.update { it.copy(busy = true, status = "Connecting to Google…") }
            when (val outcome = withContext(Dispatchers.IO) { auth.authorize() }) {
                is DriveAuth.Outcome.Token -> upload(csv)
                is DriveAuth.Outcome.NeedsConsent -> _state.update {
                    it.copy(busy = false, status = "", consentRequest = outcome.intentSender)
                }
                is DriveAuth.Outcome.Failed -> _state.update {
                    it.copy(busy = false, status = "", message = outcome.message)
                }
            }
        }
    }

    fun onConsentLaunched() = _state.update { it.copy(consentRequest = null) }

    fun onConsentResult(intent: android.content.Intent?) {
        scope.launch {
            when (val outcome = withContext(Dispatchers.IO) { auth.handleResolution(intent) }) {
                is DriveAuth.Outcome.Token -> {
                    val csv = csvFile
                    if (csv == null) {
                        _state.update { it.copy(message = "There is no CSV to upload yet") }
                    } else {
                        upload(csv)
                    }
                }
                is DriveAuth.Outcome.NeedsConsent -> _state.update {
                    it.copy(consentRequest = outcome.intentSender)
                }
                is DriveAuth.Outcome.Failed -> _state.update { it.copy(message = outcome.message) }
            }
        }
    }

    private suspend fun upload(csv: java.io.File) {
        _state.update { it.copy(busy = true, status = "Uploading to Google Drive…") }
        val name = _state.value.documentName.ifBlank { "PocketScan table" }
        val link = withContext(Dispatchers.IO) { driveApi.createSpreadsheet(name, csv) }
        if (link == null) {
            _state.update {
                it.copy(
                    busy = false,
                    status = "",
                    message = "Google Drive refused the upload. Check that Drive is " +
                        "connected on the Profile tab, then try again."
                )
            }
            return
        }
        _state.update {
            it.copy(
                busy = false,
                status = "",
                sheetUrl = link.url,
                sheetName = link.name,
                asCsv = !link.converted,
                message = if (link.converted) {
                    "Google Sheet created"
                } else {
                    "Uploaded as CSV — open it and Sheets will convert it"
                }
            )
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}
