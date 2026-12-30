package com.pocketscan.app.ui.stamp

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.backup.DriveBackupManager
import com.pocketscan.app.stamp.Stamp
import com.pocketscan.app.stamp.StampKind
import com.pocketscan.app.stamp.StampPlacement
import com.pocketscan.app.stamp.StampPreparer
import com.pocketscan.app.stamp.StampRenderer
import com.pocketscan.app.stamp.StampStore
import com.pocketscan.app.util.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.net.Uri

/**
 * The stamp / signature screen: keep a library of transparent marks, then drop one onto the
 * page being edited.
 *
 * Adding a new mark always goes through [StampPreparer], so what is stored is already
 * background-free — the paper the signature was photographed on never reaches the page.
 */
class StampViewModel(
    private val repository: DocumentRepository,
    private val stampStore: StampStore,
    private val context: Context,
    private val pageId: String,
    /** Used to push a freshly saved mark to Drive, so the next phone has it too. */
    private val driveBackup: DriveBackupManager? = null
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val page: Bitmap? = null,
        val stamps: List<Stamp> = emptyList(),
        val selected: Stamp? = null,
        val mark: Bitmap? = null,
        val placement: StampPlacement = StampPlacement(),
        val busy: Boolean = false,
        val status: String? = null,
        val error: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val page = withContext(Dispatchers.IO) {
                repository.loadPageBitmap(
                    repository.page(pageId) ?: return@withContext null,
                    PREVIEW_DIMENSION
                )
            }
            val stamps = withContext(Dispatchers.IO) { stampStore.list() }
            _state.update {
                it.copy(
                    loading = false,
                    page = page,
                    stamps = stamps,
                    error = if (page == null) "This page's image is missing" else null
                )
            }
            // Nothing selected yet? Offer the most recent mark so the screen isn't empty.
            stamps.firstOrNull()?.let { select(it) }
        }
    }

    fun select(stamp: Stamp) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) { stampStore.load(stamp) }
            _state.update { it.copy(selected = stamp, mark = bitmap) }
        }
    }

    /** Adds a mark from the gallery / camera, cleaning its background first. */
    fun importMark(uri: Uri, kind: StampKind) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Removing the background…") }
            val source = withContext(Dispatchers.IO) { ImageUtils.loadFromUri(context, uri, 2000) }
            if (source == null) {
                _state.update { it.copy(busy = false, status = "That image could not be opened") }
                return@launch
            }

            val prepared = withContext(Dispatchers.Default) {
                StampPreparer.prepare(source, kind)
            }
            if (!withContext(Dispatchers.Default) { StampPreparer.hasInk(prepared) }) {
                _state.update {
                    it.copy(
                        busy = false,
                        status = "No ${kind.label.lowercase()} found — try a clearer, brighter photo"
                    )
                }
                return@launch
            }

            val saved = withContext(Dispatchers.IO) {
                stampStore.save(prepared, defaultName(kind), kind)
            }
            if (saved == null) {
                _state.update { it.copy(busy = false, status = "Couldn't save that mark") }
                return@launch
            }

            _state.update {
                it.copy(
                    busy = false,
                    stamps = stampStore.list(),
                    selected = saved,
                    mark = prepared,
                    status = "Background removed and saved — reuse it on any page"
                )
            }

            // Copy the new mark to Drive right away, so a new phone gets it without having to
            // scan something first. Silent when no account is connected.
            driveBackup?.let { manager ->
                runCatching { withContext(Dispatchers.IO) { manager.syncMarks() } }
            }
        }
    }

    fun delete(stamp: Stamp) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { stampStore.delete(stamp) }
            val remaining = withContext(Dispatchers.IO) { stampStore.list() }
            _state.update {
                val nextSelected = if (it.selected?.id == stamp.id) null else it.selected
                it.copy(
                    stamps = remaining,
                    selected = nextSelected,
                    mark = if (nextSelected == null) null else it.mark,
                    status = "Removed ${stamp.name}"
                )
            }
        }
    }

    fun updatePlacement(placement: StampPlacement) {
        _state.update { it.copy(placement = StampRenderer.clamp(placement)) }
    }

    fun nudge(deltaX: Float = 0f, deltaY: Float = 0f, scale: Float = 1f, rotate: Float = 0f) {
        _state.update { current ->
            val p = current.placement
            current.copy(
                placement = StampRenderer.clamp(
                    p.copy(
                        centerX = p.centerX + deltaX,
                        centerY = p.centerY + deltaY,
                        widthFraction = p.widthFraction * scale,
                        rotationDegrees = p.rotationDegrees + rotate
                    )
                )
            )
        }
    }

    fun apply(onDone: () -> Unit) {
        val current = _state.value
        val stamp = current.selected ?: return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Applying…") }
            val ok = withContext(Dispatchers.Default) {
                repository.applyStamp(pageId, stamp.path, current.placement)
            }
            _state.update {
                it.copy(
                    busy = false,
                    status = if (ok) "Added to the page" else "Couldn't apply it to this page"
                )
            }
            if (ok) onDone()
        }
    }

    fun clearStatus() {
        _state.update { it.copy(status = null) }
    }

    private fun defaultName(kind: StampKind): String {
        val existing = _state.value.stamps.count { it.kind == kind }
        return "${kind.label} ${existing + 1}"
    }

    private companion object {
        const val PREVIEW_DIMENSION = 1600
    }
}
