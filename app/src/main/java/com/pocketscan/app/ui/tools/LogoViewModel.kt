package com.pocketscan.app.ui.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.backup.DriveBackupManager
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.stamp.Stamp
import com.pocketscan.app.stamp.StampKind
import com.pocketscan.app.stamp.StampPlacement
import com.pocketscan.app.stamp.StampPreparer
import com.pocketscan.app.stamp.StampStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Logo tool: keep a library of logos, then stamp one into the same corner of every page.
 *
 * A logo is a [Stamp] with [StampKind.LOGO], which is what makes it show up in Drive with the
 * signatures and stamps — one sync path, nothing extra to maintain.
 */
class LogoViewModel(
    private val repository: DocumentRepository,
    private val stampStore: StampStore,
    private val driveBackup: DriveBackupManager?,
    private val context: Context
) : ViewModel() {

    /** Where on the page the logo goes. */
    enum class Corner(val label: String) {
        TOP_LEFT("Top left"),
        TOP_RIGHT("Top right"),
        BOTTOM_LEFT("Bottom left"),
        BOTTOM_RIGHT("Bottom right"),
        CENTRE("Centre")
    }

    data class UiState(
        val logos: List<Stamp> = emptyList(),
        val selected: Stamp? = null,
        val mark: Bitmap? = null,
        val corner: Corner = Corner.BOTTOM_RIGHT,
        /** Logo width as a fraction of the page width. */
        val size: Float = 0.22f,
        /** Whether the **next** import should cut its background out. */
        val removeBackground: Boolean = true,
        val busy: Boolean = false,
        val status: String? = null,
        val error: String? = null,
        val canRemoveBackground: Boolean = false
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val documents: StateFlow<List<DocumentEntity>> = repository.documents("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        refreshLogos()
    }

    private fun refreshLogos() {
        viewModelScope.launch {
            val logos = withContext(Dispatchers.IO) {
                stampStore.list().filter { it.kind == StampKind.LOGO }
            }
            _state.update { current ->
                val stillThere = logos.firstOrNull { it.id == current.selected?.id }
                current.copy(
                    logos = logos,
                    selected = stillThere,
                    mark = stillThere?.let { loadMark(it) } ?: current.mark,
                    canRemoveBackground = stillThere?.let { stampStore.hasRaw(it) } ?: false
                )
            }
        }
    }

    private fun loadMark(stamp: Stamp): Bitmap? = stampStore.load(stamp)

    fun select(stamp: Stamp) {
        _state.update {
            it.copy(
                selected = stamp,
                mark = loadMark(stamp),
                canRemoveBackground = stampStore.hasRaw(stamp),
                error = null
            )
        }
    }

    fun setCorner(corner: Corner) = _state.update { it.copy(corner = corner) }

    fun setSize(size: Float) = _state.update { it.copy(size = size.coerceIn(0.08f, 0.6f)) }

    fun setRemoveBackground(enabled: Boolean) =
        _state.update { it.copy(removeBackground = enabled) }

    fun clearStatus() = _state.update { it.copy(status = null, error = null) }

    /** Imports a picture as a logo. The untouched source is kept for a later re-cut. */
    fun importLogo(uri: Uri) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Reading the picture\u2026", error = null) }

            val source = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }.getOrNull()
            }

            if (source == null) {
                _state.update {
                    it.copy(busy = false, status = null, error = "That picture could not be opened")
                }
                return@launch
            }

            val removeBg = _state.value.removeBackground
            _state.update { it.copy(status = if (removeBg) "Removing the background\u2026" else "Saving\u2026") }

            val prepared = withContext(Dispatchers.Default) {
                if (removeBg) StampPreparer.prepare(source, StampKind.LOGO) else source
            }

            val saved = withContext(Dispatchers.IO) {
                stampStore.save(
                    bitmap = prepared,
                    name = "Logo ${_state.value.logos.size + 1}",
                    kind = StampKind.LOGO,
                    raw = source
                )
            }

            if (saved == null) {
                _state.update {
                    it.copy(busy = false, status = null, error = "The logo could not be saved")
                }
                return@launch
            }

            _state.update {
                it.copy(
                    busy = false,
                    status = if (removeBg) {
                        "Logo saved with the background removed"
                    } else {
                        "Logo saved with its background"
                    },
                    selected = saved,
                    mark = prepared,
                    canRemoveBackground = true
                )
            }
            refreshLogos()
            pushToDrive()
        }
    }

    /**
     * Runs background removal again on the stored original — the option stays available after
     * the logo has been used, which is the whole point of keeping the source picture.
     */
    fun removeBackgroundAgain(stamp: Stamp) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Removing the background\u2026", error = null) }
            val updated = withContext(Dispatchers.IO) { stampStore.reprepare(stamp) }
            if (updated == null) {
                _state.update {
                    it.copy(
                        busy = false,
                        status = null,
                        error = "The original picture is no longer on this phone, so the background cannot be removed again"
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    busy = false,
                    status = "Background removed again",
                    selected = updated,
                    mark = loadMark(updated)
                )
            }
            refreshLogos()
            pushToDrive()
        }
    }

    fun delete(stamp: Stamp) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { stampStore.delete(stamp) }
            _state.update { current ->
                current.copy(
                    selected = if (current.selected?.id == stamp.id) null else current.selected,
                    mark = if (current.selected?.id == stamp.id) null else current.mark
                )
            }
            refreshLogos()
        }
    }

    /** Puts the chosen logo in the chosen corner of every page of [documentId]. */
    fun applyToDocument(documentId: String, onDone: (Int) -> Unit) {
        val stamp = _state.value.selected ?: return
        if (_state.value.busy) return

        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Adding the logo\u2026", error = null) }
            val changed = withContext(Dispatchers.Default) {
                repository.applyLogoToPages(
                    documentId = documentId,
                    stampPath = stamp.path,
                    placement = placement(_state.value.corner, _state.value.size)
                ) { done, total ->
                    _state.update { it.copy(status = "Adding the logo \u2014 page $done of $total") }
                }
            }
            _state.update {
                it.copy(
                    busy = false,
                    status = if (changed > 0) {
                        "Logo added to $changed page(s)"
                    } else {
                        null
                    },
                    error = if (changed == 0) "Nothing was changed — that scan has no readable pages" else null
                )
            }
            if (changed > 0) onDone(changed)
        }
    }

    /** Corner + size → the fractions [com.pocketscan.app.stamp.StampRenderer] works in. */
    fun placement(corner: Corner, size: Float): StampPlacement {
        val half = size / 2f
        val margin = (half + 0.035f).coerceAtMost(0.46f)
        return when (corner) {
            Corner.TOP_LEFT -> StampPlacement(
                centerX = margin,
                centerY = margin,
                widthFraction = size
            )

            Corner.TOP_RIGHT -> StampPlacement(
                centerX = 1f - margin,
                centerY = margin,
                widthFraction = size
            )

            Corner.BOTTOM_LEFT -> StampPlacement(
                centerX = margin,
                centerY = 1f - margin,
                widthFraction = size
            )

            Corner.BOTTOM_RIGHT -> StampPlacement(
                centerX = 1f - margin,
                centerY = 1f - margin,
                widthFraction = size
            )

            Corner.CENTRE -> StampPlacement(
                centerX = 0.5f,
                centerY = 0.5f,
                widthFraction = size
            )
        }
    }

    /** Logos travel with the signatures and stamps, so a new phone gets them back. */
    private suspend fun pushToDrive() {
        val manager = driveBackup ?: return
        runCatching { withContext(Dispatchers.IO) { manager.syncMarks() } }
    }
}
