package com.pocketscan.app.ui.tools

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Merge files: pick scans, they are joined **in the order picked**, which is why the list
 * shows 1, 2, 3 next to the ticks instead of a plain checkbox.
 */
class MergeViewModel(private val repository: DocumentRepository) : ViewModel() {

    val documents: StateFlow<List<DocumentEntity>> = repository.documents("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selected = MutableStateFlow<List<String>>(emptyList())
    val selected: StateFlow<List<String>> = _selected.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun toggle(documentId: String) {
        _selected.update { current ->
            if (current.contains(documentId)) current - documentId else current + documentId
        }
    }

    fun clearSelection() {
        _selected.value = emptyList()
    }

    fun clearMessage() {
        _message.value = null
    }

    fun merge(name: String, keepOriginals: Boolean, onDone: (String) -> Unit) {
        val ids = _selected.value
        if (ids.size < 2 || _busy.value) return

        viewModelScope.launch {
            _busy.value = true
            val created = repository.mergeDocuments(
                sourceIds = ids,
                name = name.takeIf { it.isNotBlank() },
                deleteSources = !keepOriginals
            )
            _busy.value = false
            if (created == null) {
                _message.value = "The scans could not be merged — one of them has no readable pages."
            } else {
                _selected.value = emptyList()
                onDone(created.documentId)
            }
        }
    }
}
