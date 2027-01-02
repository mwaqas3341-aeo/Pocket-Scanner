@file:OptIn(ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.document

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.data.db.PageEntity
import com.pocketscan.app.ui.components.FileImage
import com.pocketscan.app.ui.components.TagDialog
import com.pocketscan.app.ui.components.ScanSourceSheet
import com.pocketscan.app.ui.containerFactory
import com.pocketscan.app.ui.library.RenameDialog
import com.pocketscan.app.ui.share.ShareQualityDialog
import com.pocketscan.app.scan.ShareQuality
import com.pocketscan.app.util.GallerySaver
import com.pocketscan.app.util.formatDateTime

@Composable
fun DocumentScreen(
    documentId: String,
    onBack: () -> Unit,
    onEditPage: (String) -> Unit,
    onExtractText: () -> Unit,
    onAddFromCamera: () -> Unit,
    onOpenStamp: (String) -> Unit = {},
    /** "Table → Google Sheets": reads the scan for a table and uploads it as a spreadsheet. */
    onExportTable: () -> Unit = {},
    /** Opens the plain reader (swipe + zoom) rather than the crop editor. */
    onViewPage: (pageId: String) -> Unit = {}
) {
    val viewModel: DocumentViewModel = viewModel(
        key = "document-$documentId",
        factory = containerFactory<DocumentViewModel> { container ->
            DocumentViewModel(
                repository = container.repository,
                context = container.context,
                ocrEngine = container.ocrEngine,
                documentId = documentId,
                workScope = container.appScope
            )
        }
    )

    val document by viewModel.document.collectAsStateWithLifecycle()
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val allTags by viewModel.allTags.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showSourceSheet by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showStampPages by remember { mutableStateOf(false) }
    var showReorder by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    // Which export is waiting for the Good / Best / Excellent answer.
    var pendingExport by remember { mutableStateOf<PendingExport?>(null) }
    // Android 9 and older need WRITE_EXTERNAL_STORAGE before the gallery insert.
    var pendingGalleryQuality by remember { mutableStateOf<ShareQuality?>(null) }

    val galleryPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val quality = pendingGalleryQuality
        pendingGalleryQuality = null
        if (granted && quality != null) {
            viewModel.saveToGallery(quality)
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Storage permission is needed to save to the gallery")
            }
        }
    }

    fun saveToGallery(quality: ShareQuality) {
        if (GallerySaver.needsPermission) {
            pendingGalleryQuality = quality
            galleryPermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.saveToGallery(quality)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        viewModel.importPages(uris) { firstPageId ->
            // Imported pages go straight to the crop editor, like a fresh capture does.
            if (firstPageId != null) onEditPage(firstPageId)
        }
    }

    uiState.message?.let { message ->
        LaunchedEffect(message) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = document?.name ?: "Scan",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        document?.let {
                            val tags = com.pocketscan.app.data.TagCodec.parse(it.tags)
                            Text(
                                text = "${it.pageCount} page${if (it.pageCount == 1) "" else "s"} · " +
                                    formatDateTime(it.updatedAt) +
                                    if (tags.isEmpty()) "" else " · " + tags.joinToString(", "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { pendingExport = PendingExport.PDF }) {
                        Icon(Icons.Filled.Share, contentDescription = "Share searchable PDF")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    showRename = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Tags") },
                                leadingIcon = { Icon(Icons.Filled.Label, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    showTags = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Searchable PDF") },
                                leadingIcon = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    pendingExport = PendingExport.PDF
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Protect PDF with a password") },
                                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    showPassword = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Images + text (JPG)") },
                                leadingIcon = { Icon(Icons.Filled.PhotoLibrary, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    pendingExport = PendingExport.IMAGES
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Word document (.docx)") },
                                leadingIcon = { Icon(Icons.Filled.Description, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.exportWord()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("One long image (JPG)") },
                                leadingIcon = { Icon(Icons.Filled.Image, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    pendingExport = PendingExport.LONG_IMAGE
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Save pages to gallery (JPG)") },
                                leadingIcon = { Icon(Icons.Filled.PhotoLibrary, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    pendingExport = PendingExport.GALLERY
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Reorder pages") },
                                leadingIcon = { Icon(Icons.Filled.SwapVert, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    showReorder = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Stamp or signature") },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    showStampPages = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Extract text") },
                                leadingIcon = { Icon(Icons.Filled.TextSnippet, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onExtractText()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Table → Google Sheets") },
                                leadingIcon = { Icon(Icons.Filled.TableChart, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onExportTable()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete scan") },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    showDelete = true
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showSourceSheet = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add")
                    }
                    OutlinedButton(
                        onClick = { pendingExport = PendingExport.PDF },
                        modifier = Modifier.weight(1f),
                        enabled = pages.isNotEmpty()
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("PDF")
                    }
                    Button(
                        onClick = onExtractText,
                        modifier = Modifier.weight(1f),
                        enabled = pages.isNotEmpty()
                    ) {
                        Icon(Icons.Filled.TextSnippet, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Text")
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (uiState.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            if (pages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Outlined.DocumentScanner,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("No pages yet", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Add your first page from the camera or your gallery.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                        PageCard(
                            page = page,
                            index = index,
                            canMoveUp = index > 0,
                            canMoveDown = index < pages.lastIndex,
                            onEdit = { onEditPage(page.id) },
                            onView = { onViewPage(page.id) },
                            onInsertBlank = { viewModel.insertBlankAfter(page.id) },
                            onDuplicate = { viewModel.duplicatePage(page.id) },
                            onMoveUp = { viewModel.movePage(page.id, -1) },
                            onMoveDown = { viewModel.movePage(page.id, 1) },
                            onDelete = { viewModel.deletePage(page.id) }
                        )
                    }
                }
            }

            if (uiState.busy && uiState.status != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(14.dp))
                            Text(uiState.status.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    if (showReorder) {
        ModalBottomSheet(onDismissRequest = { showReorder = false }) {
            ReorderSheet(
                pages = pages,
                onDismiss = { showReorder = false },
                onConfirm = { orderedIds ->
                    viewModel.reorder(orderedIds)
                    showReorder = false
                    scope.launch { snackbarHostState.showSnackbar("Page order saved") }
                }
            )
        }
    }

    if (showPassword) {
        PasswordDialog(
            onDismiss = { showPassword = false },
            onConfirm = { password ->
                showPassword = false
                viewModel.exportProtectedPdf(password)
            }
        )
    }

    if (showSourceSheet) {
        ScanSourceSheet(
            onDismiss = { showSourceSheet = false },
            onCamera = onAddFromCamera,
            onGallery = {
                galleryLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        )
    }

    if (showTags) {
        TagDialog(
            title = "Tags on this scan",
            initialTags = com.pocketscan.app.data.TagCodec.parse(document?.tags),
            suggestions = allTags,
            onDismiss = { showTags = false },
            onSave = { tags ->
                viewModel.setTags(tags)
                showTags = false
            }
        )
    }

    if (showRename) {
        RenameDialog(
            initialName = document?.name.orEmpty(),
            onDismiss = { showRename = false },
            onConfirm = { newName ->
                viewModel.rename(newName)
                showRename = false
            }
        )
    }

    // --- file size question, asked before anything leaves the app -------------------
    pendingExport?.let { target ->
        ShareQualityDialog(
            title = when (target) {
                PendingExport.PDF -> "PDF file size"
                PendingExport.IMAGES -> "JPG file size"
                PendingExport.GALLERY -> "Gallery image size"
                PendingExport.LONG_IMAGE -> "Long image width"
            },
            confirmLabel = if (target == PendingExport.GALLERY) "Save to gallery" else "Share",
            onDismiss = { pendingExport = null },
            onPick = { quality ->
                pendingExport = null
                when (target) {
                    PendingExport.PDF -> viewModel.exportSearchablePdf(quality)
                    PendingExport.IMAGES -> viewModel.exportSearchableImages(quality)
                    PendingExport.GALLERY -> saveToGallery(quality)
                    PendingExport.LONG_IMAGE -> viewModel.exportLongImage(quality)
                }
            }
        )
    }

    // --- which page gets the stamp --------------------------------------------------
    if (showStampPages) {
        AlertDialog(
            onDismissRequest = { showStampPages = false },
            title = { Text("Add stamp or signature to…") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    pages.forEachIndexed { index, page ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showStampPages = false
                                    onOpenStamp(page.id)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileImage(
                                path = page.displayPath,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Text("Page ${index + 1}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStampPages = false }) { Text("Cancel") }
            }
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete this scan?") },
            text = { Text("This removes the document and all of its pages from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    viewModel.deleteDocument(onBack)
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PageCard(
    page: PageEntity,
    index: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEdit: () -> Unit,
    onView: () -> Unit,
    onInsertBlank: () -> Unit,
    onDuplicate: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        onClick = onEdit,
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp
    ) {
        Box {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                FileImage(path = page.displayPath, contentDescription = "Page ${index + 1}")
            }

            Box(
                modifier = Modifier
                    .padding(8.dp)
                    .size(24.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${index + 1}",
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            if (page.hasFreshOcr) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.TextFields,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = "text",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "Page options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("View full screen") },
                        leadingIcon = { Icon(Icons.Filled.Visibility, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onView()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Crop & filter") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Insert blank page after") },
                        leadingIcon = { Icon(Icons.Filled.NoteAdd, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onInsertBlank()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Duplicate page") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onDuplicate()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Move earlier") },
                        leadingIcon = { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null) },
                        enabled = canMoveUp,
                        onClick = {
                            menuOpen = false
                            onMoveUp()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Move later") },
                        leadingIcon = { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null) },
                        enabled = canMoveDown,
                        onClick = {
                            menuOpen = false
                            onMoveDown()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete page") },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

/** Which output the size question is for. */
private enum class PendingExport { PDF, IMAGES, GALLERY, LONG_IMAGE }

/**
 * Asks for the password that will lock the exported PDF. Two fields, because a password typed
 * once on a phone with no way to read it back is a password nobody knows.
 */
@Composable
private fun PasswordDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    val matches = password.isNotBlank() && password == repeat
    val mismatch = repeat.isNotBlank() && password != repeat

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Protect the PDF") },
        text = {
            Column {
                Text(
                    text = "Whoever opens the file will need this password.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = if (visible) {
                        androidx.compose.ui.text.input.VisualTransformation.None
                    } else {
                        androidx.compose.ui.text.input.PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { visible = !visible }) {
                            Text(if (visible) "Hide" else "Show")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = repeat,
                    onValueChange = { repeat = it },
                    label = { Text("Type it again") },
                    singleLine = true,
                    isError = mismatch,
                    modifier = Modifier.fillMaxWidth()
                )
                if (mismatch) {
                    Text(
                        text = "The two passwords do not match",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password) }, enabled = matches) {
                Text("Lock and share")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
