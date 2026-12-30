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
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pocketscan.app.ui.capture.CaptureScreen
import com.pocketscan.app.ui.containerFactory
import com.pocketscan.app.ui.crop.CropFilterScreen
import com.pocketscan.app.ui.document.DocumentScreen
import com.pocketscan.app.ui.library.LibraryScreen
import com.pocketscan.app.ui.ocr.OcrScreen
import com.pocketscan.app.ui.currentContainer
import com.pocketscan.app.ui.backup.BackupScreen
import com.pocketscan.app.ui.backup.BackupViewModel
import com.pocketscan.app.ui.stamp.StampScreen
import com.pocketscan.app.ui.update.UpdateAvailableDialog
import com.pocketscan.app.ui.update.UpdateCheckDialog
import com.pocketscan.app.update.UpdateViewModel

object Routes {
    const val LIBRARY = "library"
    const val CAPTURE = "capture?docId={docId}"
    const val DOCUMENT = "document/{docId}"
    const val CROP = "crop/{pageId}?docId={docId}&chain={chain}"
    const val OCR = "ocr/{docId}"
    const val STAMP = "stamp/{pageId}?docId={docId}"
    const val BACKUP = "backup"

    fun capture(documentId: String? = null): String =
        if (documentId == null) "capture" else "capture?docId=$documentId"

    fun document(id: String): String = "document/$id"

    fun crop(pageId: String, documentId: String? = null, chain: Boolean = false): String =
        "crop/$pageId?docId=${documentId.orEmpty()}&chain=$chain"

    fun ocr(documentId: String): String = "ocr/$documentId"

    fun stamp(pageId: String, documentId: String): String =
        "stamp/$pageId?docId=$documentId"
}

@Composable
fun PocketScanNavHost() {
    val navController = rememberNavController()
    val container = currentContainer()
    val context = LocalContext.current

    val updateViewModel: UpdateViewModel = viewModel(
        factory = containerFactory<UpdateViewModel> { container ->
            UpdateViewModel(container.context)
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
        // Either way the download runs; the notification is only the visible part.
        updateViewModel.startUpdate()
        if (!granted) {
            Toast.makeText(
                context,
                "Allow notifications to see the download progress",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /**
     * Returns true when a permission dialog was launched (the caller must not start the update
     * yet — the launcher callback will).
     */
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

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(navController = navController, startDestination = Routes.LIBRARY) {

            composable(Routes.LIBRARY) {
                LibraryScreen(
                    onOpenDocument = { documentId ->
                        navController.navigate(Routes.document(documentId))
                    },
                    onNewScan = {
                        navController.navigate(Routes.capture())
                    },
                    onEditPage = { pageId, documentId ->
                        navController.navigate(Routes.crop(pageId, documentId, chain = true))
                    },
                    onCheckForUpdates = { updateViewModel.checkNow() },
                    onOpenBackup = { navController.navigate(Routes.BACKUP) }
                )
            }

            composable(
                route = Routes.CAPTURE,
                arguments = listOf(
                    navArgument("docId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                val existingDocumentId = entry.arguments?.getString("docId")
                CaptureScreen(
                    existingDocumentId = existingDocumentId,
                    onClose = { navController.popBackStack() },
                    onFinished = { documentId, firstPageId ->
                        navController.popBackStack()
                        if (existingDocumentId == null) {
                            // Document underneath, editor on top: back from the editor
                            // lands on the page grid, not on the camera.
                            navController.navigate(Routes.document(documentId))
                        }
                        if (firstPageId != null) {
                            // Go camera → border adjustment directly.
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
                    onAddFromCamera = { navController.navigate(Routes.capture(documentId)) },
                    onOpenStamp = { pageId ->
                        navController.navigate(Routes.stamp(pageId, documentId))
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
                            // Batch capture: walk through the remaining pages, replacing this
                            // editor so "back" doesn't bounce between them.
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
                onCancelDownload = { updateViewModel.cancelUpdate() }
            )
        }
    }
}
