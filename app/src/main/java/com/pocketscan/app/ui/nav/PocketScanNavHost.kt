package com.pocketscan.app.ui.nav

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pocketscan.app.ui.annotate.AnnotateScreen
import com.pocketscan.app.ui.annotate.AnnotateTool
import com.pocketscan.app.ui.backup.BackupScreen
import com.pocketscan.app.ui.backup.BackupViewModel
import com.pocketscan.app.ui.capture.CaptureMode
import com.pocketscan.app.ui.capture.CaptureScreen
import com.pocketscan.app.ui.components.HomeTab
import com.pocketscan.app.ui.containerFactory
import com.pocketscan.app.ui.crop.CropFilterScreen
import com.pocketscan.app.ui.drive.DriveFilesScreen
import com.pocketscan.app.ui.profile.NamingScreen
import com.pocketscan.app.ui.currentContainer
import com.pocketscan.app.ui.document.DocumentScreen
import com.pocketscan.app.ui.document.PageViewerScreen
import com.pocketscan.app.ui.library.TrashScreen
import com.pocketscan.app.ui.library.LibraryScreen
import com.pocketscan.app.ui.ocr.OcrScreen
import com.pocketscan.app.ui.profile.ProfileScreen
import com.pocketscan.app.ui.sheets.SheetExportScreen
import com.pocketscan.app.ui.stamp.StampScreen
import com.pocketscan.app.ui.tools.ExtractPagesScreen
import com.pocketscan.app.ui.tools.IdCardScreen
import com.pocketscan.app.ui.tools.SplitSpreadScreen
import com.pocketscan.app.ui.tools.LogoScreen
import com.pocketscan.app.ui.tools.PageNumbersScreen
import com.pocketscan.app.ui.tools.RecentTools
import com.pocketscan.app.ui.tools.MergeScreen
import com.pocketscan.app.ui.tools.PagePickerScreen
import com.pocketscan.app.ui.tools.PdfImportScreen
import com.pocketscan.app.ui.tools.ToolId
import com.pocketscan.app.ui.tools.ToolsScreen
import com.pocketscan.app.ui.update.UpdateAvailableDialog
import com.pocketscan.app.ui.update.UpdateCheckDialog
import com.pocketscan.app.update.UpdateViewModel

object Routes {
    const val HOME = "home"
    const val DRIVE_FILES = "drive"
    const val TOOLS = "tools"
    const val PROFILE = "profile"
    const val NAMING = "naming"
    const val MERGE = "merge"
    const val PDF = "pdf"
    const val CAPTURE = "capture?docId={docId}&mode={mode}"
    const val DOCUMENT = "document/{docId}"
    const val CROP = "crop/{pageId}?docId={docId}&chain={chain}"
    const val OCR = "ocr/{docId}"
    const val SHEETS = "sheets/{docId}"
    const val STAMP = "stamp/{pageId}?docId={docId}"
    const val ANNOTATE = "annotate/{pageId}?tool={tool}&fat={fat}"
    const val PICK = "pick/{tool}"
    const val LOGO = "logo"
    const val TRASH = "trash"
    const val PAGE_NUMBERS = "page-numbers"
    const val EXTRACT_PAGES = "extract-pages"
    const val ID_CARD = "id-card"
    const val SPLIT_SPREAD = "split-spread"
    const val VIEWER = "viewer/{docId}?start={start}"
    const val BACKUP = "backup"

    fun capture(documentId: String? = null, batch: Boolean = true): String {
        val mode = if (batch) CaptureMode.BATCH.id else CaptureMode.SINGLE.id
        return if (documentId == null) "capture?mode=$mode" else "capture?docId=$documentId&mode=$mode"
    }

    fun document(id: String): String = "document/$id"

    fun trash(): String = TRASH

    /**
     * The reader, optionally starting on a page. The page *id* is handed over so the pager can
     * open on it; unknown ids simply start at the first page.
     */
    fun viewer(documentId: String, pageId: String? = null): String =
        "viewer/$documentId?start=${pageId.orEmpty()}"

    fun crop(pageId: String, documentId: String? = null, chain: Boolean = false): String =
        "crop/$pageId?docId=${documentId.orEmpty()}&chain=$chain"

    fun ocr(documentId: String): String = "ocr/$documentId"

    fun sheets(documentId: String): String = "sheets/$documentId"

    fun stamp(pageId: String, documentId: String): String =
        "stamp/$pageId?docId=$documentId"

    fun annotate(pageId: String, tool: AnnotateTool, fat: Boolean): String =
        "annotate/$pageId?tool=${tool.name}&fat=$fat"

    fun pick(tool: ToolId): String = "pick/${tool.name}"
}

@Composable
fun PocketScanNavHost() {
    val navController = rememberNavController()
    val container = currentContainer()
    val context = LocalContext.current

    val updateViewModel: UpdateViewModel = viewModel(
        factory = containerFactory<UpdateViewModel> { container ->
            UpdateViewModel(container.context, container.updatePreferences)
        }
    )
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { updateViewModel.checkIfDue() }

    // Automatic Drive backup lives here, at the app shell, so it keeps watching the library
    // whichever screen is open. It stays silent unless an account is already connected.
    val backupViewModel: BackupViewModel = viewModel(
        key = "backup-auto",
        factory = containerFactory<BackupViewModel> { container ->
            BackupViewModel(container.driveAuth, container.driveBackup)
        }
    )
    LaunchedEffect(Unit) {
        backupViewModel.startAutoBackup(container.repository.documents(""))
    }

    // Also look for a new release whenever the app comes back to the foreground — that is
    // when users expect the "update available" popup to appear.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) updateViewModel.checkIfDue()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Android 13+ hides notifications unless they are allowed — and the background download
    // shows its progress in one, so ask once, at the moment the user asks to update.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        updateViewModel.startUpdate()
        if (!granted) {
            Toast.makeText(
                context,
                "Allow notifications to see the download progress",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun startUpdateAfterNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return false
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        return true
    }

    fun selectTab(tab: HomeTab) {
        val route = when (tab) {
            HomeTab.HOME -> Routes.HOME
            HomeTab.DRIVE -> Routes.DRIVE_FILES
            HomeTab.TOOLS -> Routes.TOOLS
            HomeTab.PROFILE -> Routes.PROFILE
        }
        navigateToTab(navController, route)
    }

    /** Opens whatever a Tools tile (or the Home strip) points at. */
    fun openTool(tool: ToolId) {
        RecentTools.record(context, tool)
        when (tool) {
            ToolId.SIGNATURE, ToolId.STAMP,
            ToolId.TEXT, ToolId.MARKS, ToolId.ERASE,
            ToolId.WATERMARK, ToolId.REMOVE_WATERMARK -> navController.navigate(Routes.pick(tool))

            ToolId.LOGO -> navController.navigate(Routes.LOGO)
            ToolId.PAGE_NUMBERS -> navController.navigate(Routes.PAGE_NUMBERS)
            ToolId.EXTRACT_PAGES -> navController.navigate(Routes.EXTRACT_PAGES)
            ToolId.ID_CARD -> navController.navigate(Routes.ID_CARD)
            ToolId.TABLE_SHEETS -> navController.navigate(Routes.pick(tool))
            ToolId.SPLIT_SPREAD -> navController.navigate(Routes.SPLIT_SPREAD)

            ToolId.MERGE -> navController.navigate(Routes.MERGE)
            ToolId.EXTRACT_PDF -> navController.navigate(Routes.PDF)
            ToolId.DRIVE -> navController.navigate(Routes.DRIVE_FILES)
            ToolId.UPDATE -> updateViewModel.checkNow()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(navController = navController, startDestination = Routes.HOME) {

            composable(Routes.HOME) {
                LibraryScreen(
                    onOpenDocument = { documentId ->
                        navController.navigate(Routes.document(documentId))
                    },
                    onNewScan = { batch -> navController.navigate(Routes.capture(batch = batch)) },
                    onEditPage = { pageId, documentId ->
                        navController.navigate(Routes.crop(pageId, documentId, chain = true))
                    },
                    onCheckForUpdates = { updateViewModel.checkNow() },
                    onOpenBackup = { navController.navigate(Routes.BACKUP) },
                    onOpenTool = { tool -> openTool(tool) },
                    onOpenTools = { selectTab(HomeTab.TOOLS) },
                    onSelectTab = { tab -> selectTab(tab) },
                    onImportPdf = { navController.navigate(Routes.PDF) },
                    onOpenTrash = { navController.navigate(Routes.TRASH) }
                )
            }

            composable(Routes.TOOLS) {
                ToolsScreen(
                    onOpenTool = { tool -> openTool(tool) },
                    onSelectTab = { tab -> selectTab(tab) }
                )
            }

            composable(Routes.PROFILE) {
                ProfileScreen(
                    onOpenBackup = { navController.navigate(Routes.BACKUP) },
                    onCheckForUpdates = { updateViewModel.checkNow() },
                    onOpenNaming = { navController.navigate(Routes.NAMING) },
                    onOpenDriveFiles = { selectTab(HomeTab.DRIVE) },
                    onSelectTab = { tab -> selectTab(tab) }
                )
            }

            composable(Routes.NAMING) {
                NamingScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.DRIVE_FILES) {
                DriveFilesScreen(
                    onOpenBackup = { navController.navigate(Routes.BACKUP) },
                    onSelectTab = { tab -> selectTab(tab) }
                )
            }

            composable(Routes.MERGE) {
                MergeScreen(
                    onBack = { navController.popBackStack() },
                    onMerged = { documentId ->
                        navController.popBackStack()
                        navController.navigate(Routes.document(documentId))
                    }
                )
            }

            composable(Routes.LOGO) {
                LogoScreen(
                    onBack = { navController.popBackStack() },
                    onApplied = { documentId, _ ->
                        navController.popBackStack()
                        navController.navigate(Routes.document(documentId))
                    }
                )
            }

            composable(Routes.PDF) {
                PdfImportScreen(
                    onBack = { navController.popBackStack() },
                    onImported = { documentId, firstPageId ->
                        navController.popBackStack()
                        navController.navigate(Routes.document(documentId))
                        if (firstPageId != null) {
                            navController.navigate(Routes.crop(firstPageId, documentId, chain = true))
                        }
                    }
                )
            }

            composable(
                route = Routes.PICK,
                arguments = listOf(navArgument("tool") { type = NavType.StringType })
            ) { entry ->
                val toolName = entry.arguments?.getString("tool").orEmpty()
                val tool = ToolId.entries.firstOrNull { it.name == toolName } ?: ToolId.TEXT
                PagePickerScreen(
                    title = titleFor(tool),
                    subtitle = "Pick the page this applies to",
                    onBack = { navController.popBackStack() },
                    onPick = { pageId, documentId ->
                        when (tool) {
                            ToolId.SIGNATURE, ToolId.STAMP ->
                                navController.navigate(Routes.stamp(pageId, documentId))

                            ToolId.TABLE_SHEETS ->
                                navController.navigate(Routes.sheets(documentId))

                            else -> navController.navigate(
                                Routes.annotate(
                                    pageId = pageId,
                                    tool = tool.annotateTool(),
                                    fat = tool == ToolId.REMOVE_WATERMARK
                                )
                            )
                        }
                    }
                )
            }

            composable(
                route = Routes.ANNOTATE,
                arguments = listOf(
                    navArgument("pageId") { type = NavType.StringType },
                    navArgument("tool") {
                        type = NavType.StringType
                        defaultValue = AnnotateTool.TEXT.name
                    },
                    navArgument("fat") {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                )
            ) { entry ->
                val pageId = entry.arguments?.getString("pageId").orEmpty()
                val toolName = entry.arguments?.getString("tool").orEmpty()
                val tool = AnnotateTool.entries.firstOrNull { it.name == toolName } ?: AnnotateTool.TEXT
                AnnotateScreen(
                    pageId = pageId,
                    initialTool = tool,
                    fatBrush = entry.arguments?.getBoolean("fat") ?: false,
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.CAPTURE,
                arguments = listOf(
                    navArgument("docId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("mode") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = CaptureMode.BATCH.id
                    }
                )
            ) { entry ->
                val existingDocumentId = entry.arguments?.getString("docId")
                val mode = CaptureMode.fromId(entry.arguments?.getString("mode"))
                CaptureScreen(
                    existingDocumentId = existingDocumentId,
                    mode = mode,
                    onClose = { navController.popBackStack() },
                    onFinished = { documentId, firstPageId ->
                        navController.popBackStack()
                        if (existingDocumentId == null) {
                            navController.navigate(Routes.document(documentId))
                        }
                        if (firstPageId != null) {
                            navController.navigate(Routes.crop(firstPageId, documentId, chain = true))
                        }
                    }
                )
            }

            composable(Routes.DOCUMENT) { entry ->
                val documentId = entry.arguments?.getString("docId").orEmpty()
                DocumentScreen(
                    documentId = documentId,
                    onBack = { navController.popBackStack() },
                    onEditPage = { pageId -> navController.navigate(Routes.crop(pageId, documentId)) },
                    onExtractText = { navController.navigate(Routes.ocr(documentId)) },
                    onAddFromCamera = {
                        navController.navigate(Routes.capture(documentId, batch = true))
                    },
                    onOpenStamp = { pageId ->
                        navController.navigate(Routes.stamp(pageId, documentId))
                    },
                    onViewPage = { pageId -> navController.navigate(Routes.viewer(documentId, pageId)) },
                    onExportTable = { navController.navigate(Routes.sheets(documentId)) }
                )
            }

            composable(
                route = Routes.SHEETS,
                arguments = listOf(navArgument("docId") { type = NavType.StringType })
            ) { entry ->
                val documentId = entry.arguments?.getString("docId").orEmpty()
                SheetExportScreen(
                    documentId = documentId,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.PAGE_NUMBERS) {
                PageNumbersScreen(
                    onBack = { navController.popBackStack() },
                    onApplied = { documentId ->
                        navController.popBackStack()
                        navController.navigate(Routes.document(documentId))
                    }
                )
            }

            composable(Routes.EXTRACT_PAGES) {
                ExtractPagesScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDocument = { documentId ->
                        navController.popBackStack()
                        navController.navigate(Routes.document(documentId))
                    }
                )
            }

            composable(Routes.ID_CARD) {
                IdCardScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDocument = { documentId ->
                        navController.popBackStack()
                        navController.navigate(Routes.document(documentId))
                    }
                )
            }

            composable(Routes.SPLIT_SPREAD) {
                SplitSpreadScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDocument = { documentId ->
                        navController.popBackStack()
                        navController.navigate(Routes.document(documentId))
                    }
                )
            }

            composable(Routes.TRASH) {
                TrashScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.VIEWER,
                arguments = listOf(
                    navArgument("docId") { type = NavType.StringType },
                    navArgument("start") {
                        type = NavType.StringType
                        defaultValue = ""
                    }
                )
            ) { entry ->
                val documentId = entry.arguments?.getString("docId").orEmpty()
                val startPageId = entry.arguments?.getString("start").orEmpty()
                PageViewerScreen(
                    documentId = documentId,
                    startPageId = startPageId,
                    onBack = { navController.popBackStack() },
                    onEditPage = { pageId ->
                        navController.navigate(Routes.crop(pageId, documentId))
                    }
                )
            }

            composable(Routes.BACKUP) {
                BackupScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.STAMP,
                arguments = listOf(
                    navArgument("pageId") { type = NavType.StringType },
                    navArgument("docId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                StampScreen(
                    pageId = entry.arguments?.getString("pageId").orEmpty(),
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.CROP,
                arguments = listOf(
                    navArgument("pageId") { type = NavType.StringType },
                    navArgument("docId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("chain") {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                )
            ) { entry ->
                val pageId = entry.arguments?.getString("pageId").orEmpty()
                val documentId = entry.arguments?.getString("docId")?.takeIf { it.isNotBlank() }
                val chain = entry.arguments?.getBoolean("chain") ?: false
                val cropDestination = entry.destination.id

                CropFilterScreen(
                    pageId = pageId,
                    documentId = documentId,
                    chainNextPage = chain,
                    initialFilterId = null,
                    onDone = { nextPageId ->
                        if (nextPageId != null) {
                            navController.navigate(Routes.crop(nextPageId, documentId, chain = true)) {
                                popUpTo(cropDestination) { inclusive = true }
                            }
                        } else if (documentId != null) {
                            navController.navigate(Routes.document(documentId)) {
                                popUpTo(cropDestination) { inclusive = true }
                            }
                        } else {
                            navController.popBackStack()
                        }
                    }
                )
            }

            composable(Routes.OCR) { entry ->
                val documentId = entry.arguments?.getString("docId").orEmpty()
                OcrScreen(
                    documentId = documentId,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        // The "what happened" dialog for a manual check — only when there is no update
        // dialog to show, otherwise the two would stack on top of each other.
        if (updateState.available == null) {
            updateState.manualReport?.let { report ->
                UpdateCheckDialog(
                    report = report,
                    onCopy = { updateViewModel.copyReport() },
                    onDismiss = { updateViewModel.dismissReport() }
                )
            }
        }

        updateState.available?.let { info ->
            UpdateAvailableDialog(
                info = info,
                installedVersion = updateState.installedVersion,
                download = updateState.download,
                onUpdateNow = {
                    if (!startUpdateAfterNotificationPermission()) {
                        updateViewModel.startUpdate()
                    }
                },
                onOpenInBrowser = { updateViewModel.openInBrowser() },
                onLater = { updateViewModel.remindLater() },
                onCancelDownload = { updateViewModel.cancelUpdate() },
                onAllowMobileData = { updateViewModel.allowMobileData() }
            )
        }
    }
}

/** Bottom-bar navigation: always returns to the tabs rather than stacking them. */
private fun navigateToTab(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(Routes.HOME) { inclusive = route == Routes.HOME }
        launchSingleTop = true
    }
}

private fun titleFor(tool: ToolId): String = when (tool) {
    ToolId.SIGNATURE -> "Signature \u2014 which page?"
    ToolId.STAMP -> "Stamp \u2014 which page?"
    ToolId.TEXT -> "Add text \u2014 which page?"
    ToolId.ERASE -> "Erase \u2014 which page?"
    ToolId.WATERMARK -> "Watermark \u2014 which page?"
    ToolId.REMOVE_WATERMARK -> "Remove watermark \u2014 which page?"
    ToolId.TABLE_SHEETS -> "Table to Sheets \u2014 which scan?"
    else -> "Which page?"
}

/** Which editor tab a tile opens. */
private fun ToolId.annotateTool(): AnnotateTool = when (this) {
    ToolId.MARKS -> AnnotateTool.SHAPES
    ToolId.ERASE, ToolId.REMOVE_WATERMARK -> AnnotateTool.ERASE
    ToolId.WATERMARK -> AnnotateTool.WATERMARK
    else -> AnnotateTool.TEXT
}
