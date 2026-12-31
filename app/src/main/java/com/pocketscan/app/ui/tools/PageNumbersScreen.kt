@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.ui.containerFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How the footer reads on each page. */
enum class PageNumberFormat(val label: String, val sample: String) {
    PAGE_OF("Page 1 of 7", "Page 1 of 7"),
    SLASH("1 / 7", "1 / 7"),
    BARE("1", "1"),
    PAGE_AND_DATE("Page 1 of 7 + date", "Page 1 of 7 \u00b7 30 Dec 2026");

    fun text(index: Int, total: Int, date: String): String = when (this) {
        PAGE_OF -> "Page ${index + 1} of $total"
        SLASH -> "${index + 1} / $total"
        BARE -> "${index + 1}"
        PAGE_AND_DATE -> "Page ${index + 1} of $total \u00b7 $date"
    }
}

class PageNumbersViewModel(private val repository: DocumentRepository) : ViewModel() {

    data class UiState(
        val format: PageNumberFormat = PageNumberFormat.PAGE_OF,
        val alignment: Int = 1,
        val sizeFraction: Float = 0.022f,
        val bold: Boolean = false,
        val busy: Boolean = false,
        val status: String? = null,
        val done: Boolean = false
    )

    val documents: StateFlow<List<DocumentEntity>> = repository.documents("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun setFormat(format: PageNumberFormat) = _state.update { it.copy(format = format) }
    fun setAlignment(alignment: Int) = _state.update { it.copy(alignment = alignment) }
    fun setSize(size: Float) = _state.update { it.copy(sizeFraction = size.coerceIn(0.010f, 0.06f)) }
    fun setBold(bold: Boolean) = _state.update { it.copy(bold = bold) }
    fun clearStatus() = _state.update { it.copy(status = null) }

    fun apply(documentId: String) {
        if (_state.value.busy) return
        val snapshot = _state.value
        val date = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date())

        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Numbering the pages\u2026") }
            val changed = withContext(Dispatchers.Default) {
                repository.addPageNumbers(
                    documentId = documentId,
                    buildText = { index, total -> snapshot.format.text(index, total, date) },
                    alignment = snapshot.alignment,
                    sizeFraction = snapshot.sizeFraction,
                    color = android.graphics.Color.BLACK,
                    bold = snapshot.bold
                ) { done, total ->
                    _state.update { it.copy(status = "Numbering page $done of $total") }
                }
            }
            _state.update {
                it.copy(
                    busy = false,
                    done = changed > 0,
                    status = if (changed > 0) "Numbers added to $changed page(s)" else "Nothing to number"
                )
            }
        }
    }
}

/**
 * Page numbers (and an optional date) in the footer of every page — the last thing missing
 * before a scan is a document you can print and staple.
 */
@Composable
fun PageNumbersScreen(onBack: () -> Unit, onApplied: (documentId: String) -> Unit) {
    val viewModel: PageNumbersViewModel = viewModel(
        key = "page-numbers",
        factory = containerFactory<PageNumbersViewModel> { container ->
            PageNumbersViewModel(container.repository)
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    var documentId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(documents) {
        if (documentId == null) documentId = documents.firstOrNull()?.id
    }
    LaunchedEffect(state.done) {
        if (state.done) documentId?.let(onApplied)
    }

    val selected = documents.firstOrNull { it.id == documentId }
    val date = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Page numbers", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "In the footer of every page",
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
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(14.dp)
                ) {
                    Button(
                        onClick = { documentId?.let(viewModel::apply) },
                        enabled = documentId != null && !state.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(state.status ?: "Working\u2026", maxLines = 1)
                        } else {
                            Icon(Icons.Filled.FormatListNumbered, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (documentId == null) {
                                    "Pick a scan first"
                                } else {
                                    "Number every page of ${selected?.name ?: "the scan"}"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text("Format", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PageNumberFormat.entries.toList(), key = { it.name }) { format ->
                    FilterChip(
                        selected = state.format == format,
                        onClick = { viewModel.setFormat(format) },
                        label = { Text(format.label) }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("Position", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Left" to 0, "Centre" to 1, "Right" to 2).forEach { (label, value) ->
                    FilterChip(
                        selected = state.alignment == value,
                        onClick = { viewModel.setAlignment(value) },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "Size \u2014 ${(state.sizeFraction * 1000).toInt() / 10f}% of the page width",
                style = MaterialTheme.typography.labelLarge
            )
            Slider(
                value = state.sizeFraction,
                onValueChange = { viewModel.setSize(it) },
                valueRange = 0.010f..0.06f
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bold", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = state.bold, onCheckedChange = { viewModel.setBold(it) })
            }

            Spacer(Modifier.height(12.dp))

            // A small page-shaped preview so the footer is judged where it will actually sit.
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Text(
                        text = state.format.text(0, 7, date),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (state.bold) FontWeight.Bold else FontWeight.Normal,
                        color = Color.Black,
                        textAlign = when (state.alignment) {
                            0 -> TextAlign.Start
                            2 -> TextAlign.End
                            else -> TextAlign.Center
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Scan", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(documents, key = { it.id }) { document ->
                    FilterChip(
                        selected = document.id == documentId,
                        onClick = { documentId = document.id },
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
                Spacer(Modifier.height(10.dp))
                ToolNotice("Scan something first — numbers need pages to sit on.")
            }

            state.status?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
