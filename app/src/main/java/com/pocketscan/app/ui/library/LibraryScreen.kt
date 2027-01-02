@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.pocketscan.app.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.AssistChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.BuildConfig
import com.pocketscan.app.data.TagCodec
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.scan.ShareQuality
import com.pocketscan.app.ui.share.ShareQualityDialog
import com.pocketscan.app.data.db.PageMatch
import com.pocketscan.app.ui.components.FileImage
import com.pocketscan.app.ui.components.TagDialog
import com.pocketscan.app.ui.components.HomeTab
import com.pocketscan.app.ui.components.NewScanSheet
import com.pocketscan.app.ui.components.PocketScanBottomBar
import com.pocketscan.app.ui.containerFactory
import com.pocketscan.app.ui.home.HomeHeader
import com.pocketscan.app.ui.tools.ToolId
import com.pocketscan.app.util.formatDate

@Composable
fun LibraryScreen(
    onOpenDocument: (String) -> Unit,
    onNewScan: (batch: Boolean) -> Unit,
    onEditPage: (pageId: String, documentId: String) -> Unit,
    onCheckForUpdates: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenTool: (ToolId) -> Unit = {},
    onOpenTools: () -> Unit = {},
    onSelectTab: (HomeTab) -> Unit = {},
    onImportPdf: () -> Unit = {},
    onOpenTrash: () -> Unit = {}
) {
    val viewModel: LibraryViewModel = viewModel(
        factory = containerFactory<LibraryViewModel> { container ->
            LibraryViewModel(
                repository = container.repository,
                context = container.context,
                ocrEngine = container.ocrEngine,
                driveBackup = container.driveBackup
            )
        }
    )

    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val pageMatches by viewModel.pageMatches.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchActive by viewModel.searchActive.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selection.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val activeFolder by viewModel.activeFolder.collectAsStateWithLifecycle()
    val activeTag by viewModel.activeTag.collectAsStateWithLifecycle()
    val allTags by viewModel.allTags.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var showSourceSheet by remember { mutableStateOf(false) }
    var appMenuOpen by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    // Which output the Good / Best / Excellent question is being asked for.
    var pendingExport by remember { mutableStateOf<PendingExport?>(null) }
    var showDeleteSelected by remember { mutableStateOf(false) }
    var showMoveToFolder by remember { mutableStateOf(false) }
    // Which scans the tag dialog is editing: one id from a row, many from a selection.
    var tagTarget by remember { mutableStateOf<List<String>?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    // Shown once, ever: a first-run card that explains the app in three lines.
    val introPrefs = remember {
        appContext.getSharedPreferences("pocketscan_onboarding", android.content.Context.MODE_PRIVATE)
    }
    var showIntro by remember { mutableStateOf(!introPrefs.getBoolean("seen", false)) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        viewModel.importImages(uris) { documentId, firstPageId ->
            // Straight into the crop editor for the first imported page.
            if (firstPageId != null) onEditPage(firstPageId, documentId) else onOpenDocument(documentId)
        }
    }

    // Single-image import: same pipeline, one page instead of thirty.
    val singleImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importImages(listOf(uri)) { documentId, firstPageId ->
                if (firstPageId != null) {
                    onEditPage(firstPageId, documentId)
                } else {
                    onOpenDocument(documentId)
                }
            }
        }
    }

    // Messages, plus an Undo button whenever the last thing that happened was a deletion —
    // deleting is now a move to the trash, so putting it back is one tap.
    val trashedIds = uiState.trashedIds
    LaunchedEffect(uiState.trashEvent) {
        val message = uiState.message ?: return@LaunchedEffect
        viewModel.clearMessage()
        if (trashedIds.isEmpty()) {
            snackbarHostState.showSnackbar(message)
        } else {
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Undo",
                withDismissAction = true,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.undoTrash()
        }
    }

    LaunchedEffect(uiState.message) {
        // Any message that did not come with a deletion still deserves to be seen.
        val message = uiState.message ?: return@LaunchedEffect
        if (uiState.trashedIds.isNotEmpty()) return@LaunchedEffect
        viewModel.clearMessage()
        snackbarHostState.showSnackbar(message)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectedIds.isNotEmpty()) {
                TopAppBar(
                    title = {
                        Text(
                            "${selectedIds.size} selected",
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    actions = {
                        IconButton(onClick = { tagTarget = selectedIds.toList() }) {
                            Icon(Icons.Filled.Label, contentDescription = "Tag the selection")
                        }
                        IconButton(onClick = { showMoveToFolder = true }) {
                            Icon(Icons.Filled.DriveFileMove, contentDescription = "Move to folder")
                        }
                        IconButton(onClick = { viewModel.selectAll(documents.map { it.id }) }) {
                            Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                        }
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                        }
                    }
                )
            } else if (searchActive) {
                // A plain Surface is not a TopAppBar, so it does not know about the status bar
                // or a camera cutout on its own — without this padding the search field slides
                // up underneath the notch.
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                viewModel.onQueryChange(it)
                            },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Search scans and text") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) }
                        )
                        IconButton(onClick = {
                            searchQuery = ""
                            viewModel.setSearchActive(false)
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close search")
                        }
                    }
                }
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text("PocketScan", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "Scan · crop · OCR",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.setSearchActive(true) }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                        Box {
                            IconButton(onClick = { appMenuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(
                                expanded = appMenuOpen,
                                onDismissRequest = { appMenuOpen = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Google Drive backup") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.CloudUpload, contentDescription = null)
                                    },
                                    onClick = {
                                        appMenuOpen = false
                                        onOpenBackup()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Trash") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Delete, contentDescription = null)
                                    },
                                    onClick = {
                                        appMenuOpen = false
                                        onOpenTrash()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Check for updates") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Refresh, contentDescription = null)
                                    },
                                    onClick = {
                                        appMenuOpen = false
                                        onCheckForUpdates()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("About · v${BuildConfig.VERSION_NAME}") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Info, contentDescription = null)
                                    },
                                    onClick = {
                                        appMenuOpen = false
                                        showAbout = true
                                    }
                                )
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (selectedIds.isEmpty()) {
                PocketScanBottomBar(current = HomeTab.HOME, onSelect = onSelectTab)
            }
            if (selectedIds.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (selectedIds.size == 1) {
                            OutlinedButton(
                                onClick = {
                                    renameTarget = documents.firstOrNull {
                                        it.id == selectedIds.first()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !uiState.busy
                            ) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Rename")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                pendingExport = PendingExport(
                                    kind = PendingExportKind.SHARE,
                                    ids = selectedIds.toList()
                                )
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !uiState.busy
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingExport = PendingExport(
                                    kind = PendingExportKind.GALLERY,
                                    ids = selectedIds.toList()
                                )
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !uiState.busy
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Gallery")
                        }
                        OutlinedButton(
                            onClick = { showDeleteSelected = true },
                            modifier = Modifier.weight(1f),
                            enabled = !uiState.busy
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (selectedIds.isEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { showSourceSheet = true },
                    icon = { Icon(Icons.Filled.DocumentScanner, contentDescription = null) },
                    text = { Text("Scan") }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (uiState.busy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                )
            }

            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!searchActive) {
                    item(key = "home-header") {
                        HomeHeader(
                            onScan = { showSourceSheet = true },
                            onImport = { showSourceSheet = true },
                            onOpenTools = onOpenTools,
                            onOpenTool = onOpenTool
                        )
                    }
                }

                if (!searchActive && showIntro) {
                    item(key = "intro") {
                        IntroCard(
                            onDismiss = {
                                showIntro = false
                                introPrefs.edit().putBoolean("seen", true).apply()
                            }
                        )
                    }
                }

                if (!searchActive && (folders.isNotEmpty() || documents.isNotEmpty())) {
                    item(key = "folder-chips") {
                        FolderChipRow(
                            folders = folders,
                            activeFolder = activeFolder,
                            onSelect = { viewModel.setFolder(it) },
                            onNewFolder = { showMoveToFolder = true }
                        )
                    }
                }

                // Only once something is tagged: an empty strip would be a puzzle, not a filter.
                if (!searchActive && allTags.isNotEmpty()) {
                    item(key = "tag-chips") {
                        TagChipRow(
                            tags = allTags,
                            activeTag = activeTag,
                            onSelect = { viewModel.setTag(it) }
                        )
                    }
                }

                if (documents.isEmpty() && !uiState.busy && !searchActive) {
                    item(key = "empty") {
                        EmptyLibrary(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp)
                        )
                    }
                }
                    if (pageMatches.isNotEmpty()) {
                        item(key = "matches-header") {
                            Text(
                                text = "Pages containing “$searchQuery”",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                        items(pageMatches, key = { it.page.id }) { match ->
                            PageMatchRow(
                                match = match,
                                query = searchQuery,
                                onClick = { onOpenDocument(match.page.documentId) }
                            )
                        }
                        item(key = "documents-header") {
                            Text(
                                text = "Documents",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
                            )
                        }
                    }

                    items(documents, key = { it.id }) { document ->
                        DocumentRow(
                            document = document,
                            selectionMode = selectedIds.isNotEmpty(),
                            selected = selectedIds.contains(document.id),
                            onClick = {
                                if (selectedIds.isNotEmpty()) {
                                    viewModel.toggleSelection(document.id)
                                } else {
                                    onOpenDocument(document.id)
                                }
                            },
                            onLongClick = { viewModel.toggleSelection(document.id) },
                            onRename = { renameTarget = document },
                            onEditTags = { tagTarget = listOf(document.id) },
                            onSharePdf = {
                                pendingExport = PendingExport(
                                    kind = PendingExportKind.SHARE,
                                    ids = listOf(document.id)
                                )
                            },
                            onDelete = { deleteTarget = document }
                        )
                    }
                }

                if (uiState.busy && uiState.status != null) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            tonalElevation = 6.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    uiState.status.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
        }
    }

    if (showSourceSheet) {
        NewScanSheet(
            onDismiss = { showSourceSheet = false },
            onCamera = { batch ->
                showSourceSheet = false
                onNewScan(batch)
            },
            onGallery = { multiple ->
                showSourceSheet = false
                if (multiple) {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                } else {
                    singleImageLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            },
            onPdf = {
                showSourceSheet = false
                onImportPdf()
            }
        )
    }

    tagTarget?.let { ids ->
        // Edited from a row: start from that scan's tags. From a selection: start from the first
        // one's, because every scan in the selection is about to get the same list anyway.
        val startingPoint = documents.firstOrNull { document -> ids.contains(document.id) }
            ?.let { document -> TagCodec.parse(document.tags) }
            .orEmpty()
        TagDialog(
            title = if (ids.size == 1) "Tags on this scan" else "Tags for ${ids.size} scans",
            initialTags = startingPoint,
            suggestions = allTags,
            onDismiss = { tagTarget = null },
            onSave = { tags ->
                viewModel.setTags(ids, tags)
                tagTarget = null
            }
        )
    }

    renameTarget?.let { target ->
        RenameDialog(
            initialName = target.name,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                viewModel.rename(target, newName)
                // A rename picked from the multi-select bar leaves the selection behind.
                viewModel.clearSelection()
                renameTarget = null
            }
        )
    }

    // --- file size question (share / gallery), for one scan or several ---------------
    pendingExport?.let { request ->
        ShareQualityDialog(
            title = when (request.kind) {
                PendingExportKind.SHARE ->
                    if (request.ids.size == 1) "PDF file size" else "PDF file size (${request.ids.size} scans)"
                PendingExportKind.GALLERY -> "Gallery image size"
            },
            confirmLabel = when (request.kind) {
                PendingExportKind.SHARE -> "Share"
                PendingExportKind.GALLERY -> "Save to gallery"
            },
            onDismiss = { pendingExport = null },
            onPick = { quality ->
                pendingExport = null
                when (request.kind) {
                    PendingExportKind.SHARE -> viewModel.shareDocuments(request.ids, quality)
                    PendingExportKind.GALLERY ->
                        viewModel.saveDocumentsToGallery(request.ids, quality)
                }
            }
        )
    }

    if (showMoveToFolder) {
        MoveToFolderDialog(
            folders = folders,
            selectionCount = selectedIds.size,
            onDismiss = { showMoveToFolder = false },
            onPick = { folderId ->
                viewModel.moveSelectedToFolder(folderId)
                showMoveToFolder = false
            },
            onCreate = { name ->
                viewModel.createFolderAndMove(name, selectedIds.toList()) { newId ->
                    // Nothing was selected: show the new, empty folder.
                    if (selectedIds.isEmpty()) viewModel.setFolder(newId)
                }
                showMoveToFolder = false
            }
        )
    }

    if (showDeleteSelected) {
        AlertDialog(
            onDismissRequest = { showDeleteSelected = false },
            title = { Text("Delete ${selectedIds.size} scan(s)?") },
            text = { Text("They will be removed from this device. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteSelected = false
                    viewModel.deleteSelected()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelected = false }) { Text("Cancel") }
            }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("PocketScan") },
            text = {
                Text(
                    "Version ${BuildConfig.VERSION_NAME}\n\n" +
                        "PocketScan's own toolkit:\n" +
                        "\u2022 camera or gallery \u2192 auto edge detection \u2192 crop + filters on one screen\n" +
                        "\u2022 seven scan filters, brightness / contrast / detail per page\n" +
                        "\u2022 multi-page documents: reorder, rename, re-crop any page\n" +
                        "\u2022 on-device OCR with editable text that updates the document\n" +
                        "\u2022 searchable PDF (invisible text layer) and searchable JPGs\n" +
                        "\u2022 library search that returns the exact page\n\n" +
                        "Scans, PDFs and recognised text never leave this device. " +
                        "PocketScan now and then asks the developer's release page whether a newer " +
                        "version exists, and always asks before updating.\n\n" +
                        "Use \u22EE \u2192 Check for updates at any time."
                )
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text("Close") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete this scan?") },
            text = { Text("\"${target.name}\" and its ${target.pageCount} page(s) will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(target)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DocumentRow(
    document: DocumentEntity,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onEditTags: () -> Unit,
    onSharePdf: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = if (selected) 4.dp else 1.dp,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                FileImage(path = document.thumbnailPath, contentDescription = document.name)
            }

            Spacer(Modifier.width(14.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = document.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${document.pageCount} page${if (document.pageCount == 1) "" else "s"} · ${formatDate(document.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val tags = TagCodec.parse(document.tags)
                if (tags.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tags.joinToString("  ") { "#$it" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!document.ocrText.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Text searchable",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (selectionMode) {
                // A tick, not a checkbox: tapping anywhere on the row toggles it.
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            } else Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Tags") },
                        leadingIcon = { Icon(Icons.Filled.Label, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onEditTags()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Share as PDF") },
                        leadingIcon = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onSharePdf()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete") },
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

@Composable
private fun PageMatchRow(match: PageMatch, query: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                FileImage(path = match.page.displayPath, contentDescription = null)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${match.documentName} · page ${match.page.position + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = snippet(match.page.ocrText, query),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** A short window of text around the first hit. */
private fun snippet(text: String?, query: String): String {
    if (text.isNullOrBlank()) return ""
    val index = text.indexOf(query, ignoreCase = true)
    if (index < 0) return text.replace('\n', ' ').take(90)
    val start = (index - 28).coerceAtLeast(0)
    val end = (index + query.length + 48).coerceAtMost(text.length)
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < text.length) "…" else ""
    return (prefix + text.substring(start, end).replace('\n', ' ') + suffix).trim()
}

@Composable
private fun EmptyLibrary(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.DocumentScanner,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Text("No scans yet", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Tap Scan to capture a page, or import photos from your gallery.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
internal fun RenameDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename scan") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Name") }
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** What the size question is for, and which scans it applies to. */
private data class PendingExport(val kind: PendingExportKind, val ids: List<String>)

private enum class PendingExportKind { SHARE, GALLERY }

/** The folder strip above the list: "All", then one chip per folder, then "New folder". */
@Composable
private fun FolderChipRow(
    folders: List<com.pocketscan.app.data.db.FolderEntity>,
    activeFolder: String?,
    onSelect: (String?) -> Unit,
    onNewFolder: () -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        item(key = "all") {
            FilterChip(
                selected = activeFolder == null,
                onClick = { onSelect(null) },
                label = { Text("All") }
            )
        }
        items(folders, key = { it.id }) { folder ->
            FilterChip(
                selected = activeFolder == folder.id,
                onClick = { onSelect(if (activeFolder == folder.id) null else folder.id) },
                label = { Text(folder.name) },
                leadingIcon = {
                    Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            )
        }
        item(key = "new") {
            AssistChip(
                onClick = onNewFolder,
                label = { Text("New folder") },
                leadingIcon = {
                    Icon(
                        Icons.Filled.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            )
        }
    }
}

/** The tag strip: one chip per tag in use, plus "Any tag" to clear the filter. */
@Composable
private fun TagChipRow(
    tags: List<String>,
    activeTag: String?,
    onSelect: (String?) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        item(key = "any-tag") {
            FilterChip(
                selected = activeTag == null,
                onClick = { onSelect(null) },
                label = { Text("Any tag") }
            )
        }
        items(tags, key = { it }) { tag ->
            val selected = activeTag != null && activeTag.equals(tag, ignoreCase = true)
            FilterChip(
                selected = selected,
                onClick = { onSelect(if (selected) null else tag) },
                label = { Text(tag) },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Label,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            )
        }
    }
}

/**
 * Move the selected scans into a folder, or make a new folder and put them straight in it.
 * With nothing selected it simply creates a folder.
 */
@Composable
private fun MoveToFolderDialog(
    folders: List<com.pocketscan.app.data.db.FolderEntity>,
    selectionCount: Int,
    onDismiss: () -> Unit,
    onPick: (folderId: String?) -> Unit,
    onCreate: (name: String) -> Unit
) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (selectionCount > 0) {
                    "Move $selectionCount scan(s) to"
                } else {
                    "New folder"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (selectionCount > 0) {
                    TextButton(onClick = { onPick(null) }, modifier = Modifier.fillMaxWidth()) {
                        Text("No folder (unfiled)")
                    }
                    folders.forEach { folder ->
                        TextButton(
                            onClick = { onPick(folder.id) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(folder.name, modifier = Modifier.weight(1f))
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("New folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onCreate(name.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text(if (selectionCount > 0) "Create and move" else "Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** Three lines that explain PocketScan the first time it is opened. Dismissed for good. */
@Composable
private fun IntroCard(onDismiss: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = "Welcome \u2014 three things to know",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            listOf(
                "Scan or import a page, then drag its corners and pick a filter.",
                "Everything else lives in Tools \u2014 text, stamps, your logo, page numbers.",
                "Profile \u2192 Google Drive keeps a copy, and your folders appear there too."
            ).forEach { line ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text("\u2022 ", style = MaterialTheme.typography.bodySmall)
                    Text(line, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text("Got it")
            }
        }
    }
}
