package com.pocketscan.app.ui.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
import com.pocketscan.app.ui.update.UpdateAvailableDialog
import com.pocketscan.app.ui.update.UpdateCheckDialog
import com.pocketscan.app.update.UpdateViewModel

object Routes {
    const val LIBRARY = "library"
    const val CAPTURE = "capture?docId={docId}"
    const val DOCUMENT = "document/{docId}"
    const val CROP = "crop/{pageId}"
    const val OCR = "ocr/{docId}"

    fun capture(documentId: String? = null): String =
        if (documentId == null) "capture" else "capture?docId=$documentId"

    fun document(id: String): String = "document/$id"

    fun crop(pageId: String): String = "crop/$pageId"

    fun ocr(documentId: String): String = "ocr/$documentId"
}

@Composable
fun PocketScanNavHost() {
    val navController = rememberNavController()

    val updateViewModel: UpdateViewModel = viewModel(
        factory = containerFactory<UpdateViewModel> { container ->
            UpdateViewModel(container.context)
        }
    )
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { updateViewModel.checkIfDue() }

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
                    onCheckForUpdates = { updateViewModel.checkNow() }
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
                    onFinished = { documentId ->
                        if (existingDocumentId == null) {
                            navController.popBackStack()
                            navController.navigate(Routes.document(documentId))
                        } else {
                            navController.popBackStack()
                        }
                    }
                )
            }

            composable(Routes.DOCUMENT) { entry ->
                val documentId = entry.arguments?.getString("docId").orEmpty()
                DocumentScreen(
                    documentId = documentId,
                    onBack = { navController.popBackStack() },
                    onEditPage = { pageId -> navController.navigate(Routes.crop(pageId)) },
                    onExtractText = { navController.navigate(Routes.ocr(documentId)) },
                    onAddFromCamera = { navController.navigate(Routes.capture(documentId)) }
                )
            }

            composable(Routes.CROP) { entry ->
                val pageId = entry.arguments?.getString("pageId").orEmpty()
                CropFilterScreen(
                    pageId = pageId,
                    initialFilterId = null,
                    onDone = { navController.popBackStack() }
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
                onUpdateNow = { updateViewModel.startUpdate() },
                onOpenInBrowser = { updateViewModel.openInBrowser() },
                onLater = { updateViewModel.remindLater() }
            )
        }
    }
}
