package com.pocketscan.app.ui.capture

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.scan.NormQuad
import com.pocketscan.app.ui.components.FileImage
import com.pocketscan.app.ui.containerFactory
import java.io.File

@Composable
fun CaptureScreen(
    existingDocumentId: String?,
    mode: CaptureMode = CaptureMode.BATCH,
    onClose: () -> Unit,
    onFinished: (documentId: String, firstPageId: String?) -> Unit
) {
    val context = LocalContext.current

    val viewModel: CaptureViewModel = viewModel(
        key = "capture-$existingDocumentId",
        factory = containerFactory<CaptureViewModel> { container ->
            CaptureViewModel(container.repository, container.context, existingDocumentId)
        }
    )

    val captured by viewModel.captured.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableStateOf(1f) }
    // Single or batch is chosen before the camera opens, but it is also a switch in the
    // viewfinder: the mode changes the shutter, so it has to be reachable without backing out
    // to a menu and losing the page you are standing over.
    var captureMode by remember(mode) { mutableStateOf(mode) }
    // Live border guide: the detector's outline, and the frame it was measured on.
    // On by default — "point it at the paper and the app shows you the paper" is the
    // behaviour people expect from a scanner, not a hidden toggle.
    var edgeMode by remember { mutableStateOf(true) }
    var edgeQuad by remember { mutableStateOf<NormQuad?>(null) }
    var edgeAspect by remember { mutableStateOf(0f) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    val edgeAnalyzer = remember {
        LiveEdgeAnalyzer { quad, aspect ->
            edgeQuad = quad
            edgeAspect = aspect
        }
    }
    // Set while a corner has been touched, so the focus ring can be shown and then fade away.
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var autoMode by remember { mutableStateOf(false) }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val haptics = LocalHapticFeedback.current

    fun triggerCapture() {
        val useCase = imageCapture ?: return
        if (capturing || saving) return
        // A shutter you can feel: without it people tap twice, because nothing happened.
        runCatching { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
        capturing = true

        val file = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        useCase.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                    capturing = false
                    viewModel.addCapture(file.absolutePath)
                    if (captureMode == CaptureMode.SINGLE) {
                        // Single page: shoot once, then go straight to crop — no second tap.
                        viewModel.finish(onFinished)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                }
            }
        )
    }

    // Always-fresh reference to the trigger, read from the analysis thread.
    val captureAction = rememberUpdatedState<() -> Unit>({ triggerCapture() })

    val analyzer = remember(autoMode, edgeMode) {
        // One analysis stream only: the border guide and the auto-shutter are both greedy,
        // and running them at the same time would halve the frame rate of both.
        if (edgeMode) {
            edgeAnalyzer
        } else if (!autoMode) {
            null
        } else {
            AutoShutterAnalyzer {
                mainHandler.post { captureAction.value() }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (hasPermission) {
            CameraPreview(
                modifier = Modifier.fillMaxSize(),
                analyzer = analyzer,
                onReady = { captureUseCase, boundCamera ->
                    imageCapture = captureUseCase
                    camera = boundCamera
                }
            )
        } else {
            PermissionPrompt(
                onRequest = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Live border guide: the sheet the detector found, drawn where it actually is.
        if (edgeMode) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { previewSize = it }
            ) {
                val viewWidth = size.width
                val viewHeight = size.height
                if (viewWidth <= 0f || viewHeight <= 0f) return@Canvas

                val quad = edgeQuad
                if (quad == null || edgeAspect <= 0f) {
                    // Nothing found yet: show the frame a page should fill, so the guide is
                    // something to aim with rather than a line that appears after the fact.
                    drawFrameGuide(viewWidth, viewHeight)
                    return@Canvas
                }

                // The preview is FILL_CENTER: the picture is scaled to cover the view and
                // centre-cropped, so a point's position is the centre-crop maths below.
                val viewAspect = viewWidth / viewHeight
                val pictureWidth: Float
                val pictureHeight: Float
                if (edgeAspect > viewAspect) {
                    pictureHeight = viewHeight
                    pictureWidth = viewHeight * edgeAspect
                } else {
                    pictureWidth = viewWidth
                    pictureHeight = viewWidth / edgeAspect
                }
                val offsetX = (viewWidth - pictureWidth) / 2f
                val offsetY = (viewHeight - pictureHeight) / 2f

                fun x(norm: Float) = offsetX + norm * pictureWidth
                fun y(norm: Float) = offsetY + norm * pictureHeight

                val path = Path().apply {
                    moveTo(x(quad.tlX), y(quad.tlY))
                    lineTo(x(quad.trX), y(quad.trY))
                    lineTo(x(quad.brX), y(quad.brY))
                    lineTo(x(quad.blX), y(quad.blY))
                    close()
                }

                drawPath(path, Color.Black.copy(alpha = 0.45f), style = Stroke(width = 9f))
                drawPath(path, Color(0xFF60A5FA), style = Stroke(width = 4f))
            }
        }

        // Pinch to zoom, tap to focus — drawn over the preview, never blocking the buttons
        // because they sit above it in the layout.
        if (hasPermission) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(camera) {
                        detectTransformGestures(panZoomLock = true) { _, _, zoom, _ ->
                            val control = camera?.cameraControl ?: return@detectTransformGestures
                            val state = camera?.cameraInfo?.zoomState?.value
                            val min = state?.minZoomRatio ?: 1f
                            val max = state?.maxZoomRatio ?: 4f
                            val next = ((state?.zoomRatio ?: zoomRatio) * zoom).coerceIn(min, max)
                            zoomRatio = next
                            runCatching { control.setZoomRatio(next) }
                        }
                    }
                    .pointerInput(camera) {
                        detectTapGestures { offset ->
                            val control = camera?.cameraControl ?: return@detectTapGestures
                            focusPoint = offset
                            runCatching {
                                val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
                                val point = factory.createPoint(
                                    offset.x / size.width.coerceAtLeast(1),
                                    offset.y / size.height.coerceAtLeast(1)
                                )
                                control.startFocusAndMetering(
                                    FocusMeteringAction.Builder(point).build()
                                )
                            }
                        }
                    }
            )

            focusPoint?.let { point ->
                LaunchedEffect(point) {
                    delay(900)
                    focusPoint = null
                }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (point.x - 34f).toInt(),
                                (point.y - 34f).toInt()
                            )
                        }
                        .size(68.dp)
                        .border(1.dp, Color.White.copy(alpha = 0.9f), CircleShape)
                )
            }

            if (zoomRatio > 1.05f) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 130.dp),
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = "${"%.1f".format(zoomRatio)}×  · tap to reset",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clickable {
                                zoomRatio = 1f
                                camera?.cameraControl?.setZoomRatio(1f)
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                edgeMode = !edgeMode
                if (!edgeMode) edgeQuad = null else autoMode = false
            }) {
                Icon(
                    imageVector = Icons.Filled.CropFree,
                    contentDescription = if (edgeMode) "Hide the border guide" else "Show the border guide",
                    tint = if (edgeMode) Color(0xFF60A5FA) else Color.White
                )
            }
            IconButton(onClick = { autoMode = !autoMode; if (autoMode) edgeMode = false }) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = if (autoMode) "Turn off auto capture" else "Turn on auto capture",
                    tint = if (autoMode) Color(0xFF60A5FA) else Color.White
                )
            }
            IconButton(
                onClick = {
                    val control = camera?.cameraControl ?: return@IconButton
                    torchOn = !torchOn
                    control.enableTorch(torchOn)
                },
                enabled = camera?.cameraInfo?.hasFlashUnit() == true
            ) {
                Icon(
                    imageVector = if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                    contentDescription = "Torch",
                    tint = if (camera?.cameraInfo?.hasFlashUnit() == true) Color.White else Color.Gray
                )
            }
        }

        // Single or batch, right where the picture is: the one setting that changes what the
        // shutter does, so it must not be behind a menu.
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 56.dp),
            color = Color.Black.copy(alpha = 0.5f),
            shape = RoundedCornerShape(50)
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModePill(
                    label = "Single page",
                    selected = captureMode == CaptureMode.SINGLE,
                    onClick = { captureMode = CaptureMode.SINGLE }
                )
                ModePill(
                    label = if (captured.isEmpty()) "Batch" else "Batch \u00b7 ${captured.size}",
                    selected = captureMode == CaptureMode.BATCH,
                    onClick = { captureMode = CaptureMode.BATCH }
                )
            }
        }

        if (autoMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 112.dp),
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    text = "Auto — hold steady over a page",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        // Bottom controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .navigationBarsPadding()
                .padding(vertical = 14.dp)
        ) {
            if (captured.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    items(captured, key = { it }) { path ->
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        ) {
                            FileImage(path = path)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                                    .clickable { viewModel.removeCapture(path) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Remove page",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(72.dp))

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    ShutterButton(
                        enabled = hasPermission && !saving && !capturing,
                        onClick = { triggerCapture() }
                    )
                }

                Box(
                    modifier = Modifier.width(96.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (captured.isNotEmpty()) {
                        Button(
                            onClick = { viewModel.finish(onFinished) },
                            enabled = !saving
                        ) {
                            if (saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Text("Done", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        error?.let { message ->
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(32.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { viewModel.clearError() }) { Text("OK") }
                }
            }
        }
    }
}

@Composable
private fun ShutterButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(76.dp)
            .border(3.dp, Color.White.copy(alpha = if (enabled) 0.9f else 0.4f), CircleShape)
            .padding(6.dp)
            .clip(CircleShape)
            .background(if (enabled) Color.White else Color.White.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.PhotoCamera,
            contentDescription = "Capture",
            tint = Color.Black.copy(alpha = 0.75f),
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
private fun PermissionPrompt(onRequest: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.PhotoCamera,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Camera access is needed to scan pages",
            color = Color.White,
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRequest) { Text("Allow camera") }
    }
}

/**
 * The aiming frame shown before the detector has found anything: a quiet rectangle with four
 * corner brackets, the same visual language as the detected outline that replaces it.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFrameGuide(
    viewWidth: Float,
    viewHeight: Float
) {
    val left = viewWidth * 0.08f
    val right = viewWidth * 0.92f
    val top = viewHeight * 0.20f
    val bottom = viewHeight * 0.78f
    val dim = Color.White.copy(alpha = 0.55f)
    val thin = 3f

    // The rectangle itself, faint, then heavier corners — corners read as "aim here".
    drawLine(dim.copy(alpha = 0.25f), Offset(left, top), Offset(right, top), thin)
    drawLine(dim.copy(alpha = 0.25f), Offset(right, top), Offset(right, bottom), thin)
    drawLine(dim.copy(alpha = 0.25f), Offset(right, bottom), Offset(left, bottom), thin)
    drawLine(dim.copy(alpha = 0.25f), Offset(left, bottom), Offset(left, top), thin)

    val armX = (right - left) * 0.16f
    val armY = (bottom - top) * 0.16f
    val strong = 6f
    // Top-left
    drawLine(dim, Offset(left, top), Offset(left + armX, top), strong)
    drawLine(dim, Offset(left, top), Offset(left, top + armY), strong)
    // Top-right
    drawLine(dim, Offset(right, top), Offset(right - armX, top), strong)
    drawLine(dim, Offset(right, top), Offset(right, top + armY), strong)
    // Bottom-left
    drawLine(dim, Offset(left, bottom), Offset(left + armX, bottom), strong)
    drawLine(dim, Offset(left, bottom), Offset(left, bottom - armY), strong)
    // Bottom-right
    drawLine(dim, Offset(right, bottom), Offset(right - armX, bottom), strong)
    drawLine(dim, Offset(right, bottom), Offset(right, bottom - armY), strong)
}

/** One half of the Single / Batch switch. */
@Composable
private fun ModePill(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) Color(0xFF60A5FA) else Color.Transparent,
        shape = RoundedCornerShape(50),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}
