@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class
)

package com.pocketscan.app.ui.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ID card: both sides of a card on **one A4 page**, cropped to card proportions.
 *
 * Every copy shop and every HR form wants this, and doing it by hand means two scans, two crops
 * and a photo editor. Here it is two taps and a page that is already the right shape.
 */
class IdCardViewModel(private val repository: DocumentRepository) : ViewModel() {

    data class UiState(
        val documentId: String? = null,
        val frontId: String? = null,
        val backId: String? = null,
        val busy: Boolean = false,
        val status: String? = null,
        val error: String? = null,
        val createdDocumentId: String? = null
    )

    val documents: StateFlow<List<DocumentEntity>> = repository.documents("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val pages: StateFlow<List<PageEntity>> = _state
        .flatMapLatest { current ->
            current.documentId?.let { repository.pages(it) } ?: flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectDocument(id: String) = _state.update {
        it.copy(documentId = id, frontId = null, backId = null, error = null)
    }

    /** First tap marks the front, second the back; tapping a chosen page again clears it. */
    fun pickPage(pageId: String) = _state.update { current ->
        when {
            current.frontId == pageId -> current.copy(frontId = null)
            current.backId == pageId -> current.copy(backId = null)
            current.frontId == null -> current.copy(frontId = pageId, error = null)
            current.backId == null -> current.copy(backId = pageId, error = null)
            else -> current.copy(frontId = current.backId, backId = pageId)
        }
    }

    fun create(alsoCleanUp: Boolean = false) {
        val current = _state.value
        val frontId = current.frontId ?: return
        if (current.busy) return

        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Laying the card out\u2026", error = null) }
            val created = withContext(Dispatchers.Default) {
                val frontPage = pages.value.firstOrNull { it.id == frontId } ?: return@withContext null
                val backPage = current.backId?.let { id -> pages.value.firstOrNull { it.id == id } }

                val front = repository.loadPageBitmap(frontPage, ID_SOURCE_DIM)
                    ?: return@withContext null
                val back = backPage?.let { repository.loadPageBitmap(it, ID_SOURCE_DIM) }

                val sheet = composeCardSheet(front, back)
                front.recycle()
                back?.recycle()

                val name = "ID card ${java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date())}"
                val id = repository.createDocumentWithPages(name, listOf(sheet)).documentId
                sheet.recycle()

                if (alsoCleanUp && backPage != null) {
                    // Only when the user asked: remove the two originals after the sheet exists.
                    runCatching { repository.deleteDocument(frontPage.documentId) }
                }
                id
            }
            _state.update {
                it.copy(
                    busy = false,
                    status = if (created != null) "One A4 page created with both sides" else null,
                    error = if (created == null) "Those pages could not be read" else null,
                    createdDocumentId = created
                )
            }
        }
    }

    fun consumeCreated() = _state.update { it.copy(createdDocumentId = null) }

    /** A4 at 200 dpi, portrait; the two cards are centre-cropped to the real 85.6 × 54 mm ratio. */
    private fun composeCardSheet(front: Bitmap, back: Bitmap?): Bitmap {
        val width = 1654
        val height = 2339
        val sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.parseColor("#B0B7BF")
        }

        val cardWidth = width * 0.80f
        val cardHeight = cardWidth / CARD_RATIO
        val left = (width - cardWidth) / 2f
        val gap = height * 0.06f
        val totalHeight = if (back == null) cardHeight else cardHeight * 2 + gap
        var top = (height - totalHeight) / 2f

        listOfNotNull(front, back).forEach { card ->
            val target = RectF(left, top, left + cardWidth, top + cardHeight)
            val source = centerCropRect(card.width, card.height, CARD_RATIO)
            canvas.drawBitmap(card, source, target, paint)
            canvas.drawRect(target, frame)
            top += cardHeight + gap
        }
        return sheet
    }

    /**
     * The largest centred rectangle of [ratio] that fits inside the source picture.
     * Anything outside it is cropped away — that is what makes a phone snapshot of a card
     * come out looking like the card itself.
     */
    private fun centerCropRect(width: Int, height: Int, ratio: Float): Rect {
        if (width <= 0 || height <= 0) return Rect(0, 0, 1, 1)
        val sourceRatio = width.toFloat() / height
        return if (sourceRatio > ratio) {
            val targetWidth = (height * ratio).toInt().coerceIn(1, width)
            val left = (width - targetWidth) / 2
            Rect(left, 0, left + targetWidth, height)
        } else {
            val targetHeight = (width / ratio).toInt().coerceIn(1, height)
            val top = (height - targetHeight) / 2
            Rect(0, top, width, top + targetHeight)
        }
    }

    private companion object {
        const val ID_SOURCE_DIM = 1600
        /** 85.6 mm / 54 mm. */
        const val CARD_RATIO = 1.586f
    }
}

/**
 * Book spread: one photo of an open book becomes two pages, split down the middle.
 *
 * The overlap slider handles the case where the two halves share a few millimetres at the
 * spine — each half keeps a little of the other side instead of losing the inner word.
 */
class SplitSpreadViewModel(private val repository: DocumentRepository) : ViewModel() {

    data class UiState(
        val documentId: String? = null,
        val overlap: Float = 0.02f,
        val replaceSource: Boolean = false,
        val busy: Boolean = false,
        val status: String? = null,
        val error: String? = null,
        val createdDocumentId: String? = null
    )

    val documents: StateFlow<List<DocumentEntity>> = repository.documents("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val pages: StateFlow<List<PageEntity>> = _state
        .flatMapLatest { current ->
            current.documentId?.let { repository.pages(it) } ?: flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectDocument(id: String) = _state.update { it.copy(documentId = id, error = null) }
    fun setOverlap(value: Float) = _state.update { it.copy(overlap = value.coerceIn(0f, 0.08f)) }
    fun setReplaceSource(replace: Boolean) = _state.update { it.copy(replaceSource = replace) }
    fun consumeCreated() = _state.update { it.copy(createdDocumentId = null) }

    fun split() {
        val current = _state.value
        val documentId = current.documentId ?: return
        if (current.busy) return

        viewModelScope.launch {
            _state.update { it.copy(busy = true, status = "Splitting the spreads\u2026", error = null) }
            val created = withContext(Dispatchers.Default) {
                val ordered = pages.value
                if (ordered.isEmpty()) return@withContext null

                val halves = ArrayList<Bitmap>()
                ordered.forEachIndexed { index, page ->
                    val bitmap = repository.loadPageBitmap(page, ID_SOURCE_DIM)
                        ?: return@forEachIndexed
                    _state.update { it.copy(status = "Splitting page ${index + 1} of ${ordered.size}") }
                    halves += splitInTwo(bitmap, current.overlap)
                    bitmap.recycle()
                }
                if (halves.isEmpty()) return@withContext null

                val name = "Split ${java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()).format(java.util.Date())}"
                val id = repository.createDocumentWithPages(name, halves).documentId
                halves.forEach { it.recycle() }
                if (current.replaceSource) runCatching { repository.deleteDocument(documentId) }
                id
            }
            _state.update {
                it.copy(
                    busy = false,
                    status = if (created != null) "Split into ${pages.value.size * 2} pages" else null,
                    error = if (created == null) "Nothing could be split" else null,
                    createdDocumentId = created
                )
            }
        }
    }

    private fun splitInTwo(source: Bitmap, overlap: Float): List<Bitmap> {
        val half = source.width / 2
        val overlapPx = (source.width * overlap).toInt().coerceIn(0, half / 2)

        val leftWidth = (half + overlapPx).coerceAtMost(source.width)
        val rightStart = (half - overlapPx).coerceAtLeast(0)
        val rightWidth = (source.width - rightStart).coerceAtMost(source.width)

        val left = Bitmap.createBitmap(source, 0, 0, leftWidth, source.height)
        val right = Bitmap.createBitmap(source, rightStart, 0, rightWidth, source.height)
        return listOf(left, right)
    }

    private companion object {
        const val ID_SOURCE_DIM = 2400
    }
}

// ----------------------------------------------------------------------------- screens

@Composable
fun IdCardScreen(onBack: () -> Unit, onOpenDocument: (String) -> Unit) {
    val viewModel: IdCardViewModel = viewModel(
        key = "id-card",
        factory = containerFactory<IdCardViewModel> { container ->
            IdCardViewModel(container.repository)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ID card", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Both sides on one A4 page",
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
                    Text(
                        text = when {
                            state.frontId == null -> "Tap the front of the card"
                            state.backId == null -> "Now tap the back (or press Create for one side)"
                            else -> "Front and back chosen"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = { viewModel.create() },
                        enabled = state.frontId != null && !state.busy,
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
                            Icon(Icons.Filled.Badge, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Create the card page")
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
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
                    ToolNotice("Scan the card first (one page per side), then come back.")
                }
                return@Column
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                    val isFront = page.id == state.frontId
                    val isBack = page.id == state.backId
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.72f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                width = if (isFront || isBack) 3.dp else 1.dp,
                                color = when {
                                    isFront -> MaterialTheme.colorScheme.primary
                                    isBack -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = RoundedCornerShape(10.dp)
                            )
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { viewModel.pickPage(page.id) }
                    ) {
                        FileImage(path = page.displayPath, contentScale = ContentScale.Crop)
                        Surface(
                            color = when {
                                isFront -> MaterialTheme.colorScheme.primary
                                isBack -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                        ) {
                            Text(
                                text = when {
                                    isFront -> "FRONT"
                                    isBack -> "BACK"
                                    else -> "${index + 1}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isFront || isBack) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SplitSpreadScreen(onBack: () -> Unit, onOpenDocument: (String) -> Unit) {
    val viewModel: SplitSpreadViewModel = viewModel(
        key = "split-spread",
        factory = containerFactory<SplitSpreadViewModel> { container ->
            SplitSpreadViewModel(container.repository)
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

    val selected = documents.firstOrNull { it.id == state.documentId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Split spread", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "One photo of two pages \u2192 two pages",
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
                        onClick = { viewModel.split() },
                        enabled = state.documentId != null && pages.isNotEmpty() && !state.busy,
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
                            Icon(Icons.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Split ${selected?.name ?: "the scan"} into ${pages.size * 2} pages",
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
            Text("Scan", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                Spacer(Modifier.height(10.dp))
                ToolNotice("Scan an open book or a two-page spread first.")
                return@Column
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "Spine overlap \u2014 ${(state.overlap * 1000).toInt() / 10f}% of the width kept on each side",
                style = MaterialTheme.typography.labelLarge
            )
            Slider(
                value = state.overlap,
                onValueChange = { viewModel.setOverlap(it) },
                valueRange = 0f..0.08f
            )
            Text(
                text = "Increase it if the inner edge of the text is being cut off.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Remove the original after splitting", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "The spreads are deleted once the new pages exist",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                androidx.compose.material3.Switch(
                    checked = state.replaceSource,
                    onCheckedChange = { viewModel.setReplaceSource(it) }
                )
            }

            Spacer(Modifier.height(12.dp))
            state.error?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
            }

            Text(
                text = "${pages.size} page(s) will become ${pages.size * 2}.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
