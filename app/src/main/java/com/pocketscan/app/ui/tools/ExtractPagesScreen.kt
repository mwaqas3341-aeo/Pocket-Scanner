@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.data.db.PageEntity
import com.pocketscan.app.ui.components.FileImage
import com.pocketscan.app.ui.containerFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Extract pages: pick a scan, tick the pages you want, and they become a new scan of their own.
 *
 * This is the reverse of the Tools tab's PDF import: instead of building a document out of a
 * file, it takes pages out of one. The ticks are per page, so "pages 3 and 4 only" is two taps
 * rather than a range syntax to learn.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ExtractPagesViewModel(private val repository: DocumentRepository) : ViewModel() {

    data class UiState(
        val documentId: String? = null,
        val selected: Set<String> = emptySet(),
        val removeFromSource: Boolean = false,
        val busy: Boolean = false,
        val status: String? = null,
        val error: String? = null,
        val createdDocumentId: String? = null
    )

    val documents: StateFlow<List<DocumentEntity>> = repository.documents("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** The pages of whichever scan is selected — they change with the selection. */
    val pages: StateFlow<List<PageEntity>> = _state
        .flatMapLatest { current ->
            current.documentId?.let { id -> repository.pages(id) } ?: flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectDocument(documentId: String) =
        _state.update { it.copy(documentId = documentId, selected = emptySet(), error = null) }

    fun togglePage(pageId: String) = _state.update { current ->
        val next = if (pageId in current.selected) current.selected - pageId else current.selected + pageId
        current.copy(selected = next, error = null)
    }

    fun selectAll(pageIds: List<String>) = _state.update { it.copy(selected = pageIds.toSet()) }
    fun clear() = _state.update { it.copy(selected = emptySet()) }

    fun setRemoveFromSource(remove: Boolean) = _state.update { it.copy(removeFromSource = remove) }

    fun extract() {
        val current = _state.value
        val documentId = current.documentId ?: return
        if (current.selected.isEmpty() || current.busy) return
        val ordered = pages.value.filter { it.id in current.selected }.map { it.id }

        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Extracting ${ordered.size} page(s)\u2026") }
            val created = withContext(Dispatchers.IO) {
                repository.extractPagesToNewDocument(
                    documentId = documentId,
                    pageIds = ordered,
                    removeFromSource = current.removeFromSource
                )
            }
            _state.update {
                it.copy(
                    busy = false,
                    status = if (created != null) "New scan created with ${ordered.size} page(s)" else null,
                    error = if (created == null) "Those pages could not be extracted" else null,
                    createdDocumentId = created
                )
            }
        }
    }

    fun consumeCreated() = _state.update { it.copy(createdDocumentId = null) }
}

@Composable
fun ExtractPagesScreen(onBack: () -> Unit, onOpenDocument: (String) -> Unit) {
    val viewModel: ExtractPagesViewModel = viewModel(
        key = "extract-pages",
        factory = containerFactory<ExtractPagesViewModel> { container ->
            ExtractPagesViewModel(container.repository)
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val pages by viewModel.pages.collectAsStateWithLifecycle()

    LaunchedEffect(documents) {
        if (state.documentId == null) documents.firstOrNull()?.let { viewModel.selectDocument(it.id) }
    }
    LaunchedEffect(state.createdDocumentId) {
        val created = state.createdDocumentId
        if (created != null) {
            viewModel.consumeCreated()
            onOpenDocument(created)
        }
    }

    val selectedDocument = documents.firstOrNull { it.id == state.documentId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Extract pages", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (state.selected.isEmpty()) {
                                "Tick the pages to pull out"
                            } else {
                                "${state.selected.size} of ${pages.size} page(s) picked"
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
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (state.removeFromSource) {
                                "Pages are moved out of ${selectedDocument?.name ?: "the scan"}"
                            } else {
                                "The original scan is left as it is"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = state.removeFromSource,
                        onCheckedChange = { viewModel.setRemoveFromSource(it) }
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = viewModel::extract,
                        enabled = state.selected.isNotEmpty() && !state.busy
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Filled.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Extract")
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(documents, key = { it.id }) { document ->
                    FilterChip(
                        selected = document.id == state.documentId,
                        onClick = { viewModel.selectDocument(document.id) },
                        label = {
                            Text(
                                text = "${document.name} \u00b7 ${document.pageCount}p",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(150.dp)
                            )
                        }
                    )
                }
            }

            if (documents.isEmpty()) {
                Box(Modifier.padding(16.dp)) {
                    ToolNotice("Scan something first — there are no pages to take out yet.")
                }
                return@Column
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.TextButton(
                    onClick = { viewModel.selectAll(pages.map { it.id }) }
                ) { Text("Select all") }
                androidx.compose.material3.TextButton(
                    onClick = viewModel::clear,
                    enabled = state.selected.isNotEmpty()
                ) { Text("Clear") }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                    val picked = page.id in state.selected
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.72f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { viewModel.togglePage(page.id) }
                    ) {
                        FileImage(path = page.displayPath, contentScale = ContentScale.Crop)
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                                .background(
                                    if (picked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                    RoundedCornerShape(50)
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (picked) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (picked) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    state.error?.let { message ->
        LaunchedEffect(message) { }
        Box(Modifier.padding(16.dp)) { Text(message, color = MaterialTheme.colorScheme.error) }
    }
}
