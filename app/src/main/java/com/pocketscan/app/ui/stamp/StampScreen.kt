@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.pocketscan.app.ui.stamp

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.stamp.Stamp
import com.pocketscan.app.stamp.StampKind
import com.pocketscan.app.ui.containerFactory
import com.pocketscan.app.util.ImageUtils
import java.io.File
import kotlin.math.max

/**
 * Drop a stamp or signature onto a page.
 *
 * The preview is drawn with **exactly** the matrix that gets baked into the saved page
 * (`StampRenderer`), so what you line up on screen is what you get in the export. Drag to move,
 * pinch to resize and rotate; the buttons underneath do the same thing in small steps for when
 * a finger is too coarse.
 */
@Composable
fun StampScreen(
    pageId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val viewModel: StampViewModel = viewModel(
        key = "stamp-$pageId",
        factory = containerFactory<StampViewModel> { container ->
            StampViewModel(
                repository = container.repository,
                stampStore = container.stampStore,
                context = container.context,
                pageId = pageId,
                driveBackup = container.driveBackup
            )
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()
    var pendingKind by remember { mutableStateOf<StampKind?>(null) }
    var deleteTarget by remember { mutableStateOf<Stamp?>(null) }
    var cameraTarget by remember { mutableStateOf<File?>(null) }
    var activeKind by remember { mutableStateOf(StampKind.SIGNATURE) }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { viewModel.importMark(it, activeKind) } }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved ->
        val file = cameraTarget
        if (saved && file != null) {
            viewModel.importMark(Uri.fromFile(file), activeKind)
        }
    }

    LaunchedEffect(state.status) {
        state.status?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatus()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Stamp & signature", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Background is removed automatically",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.apply(onBack) },
                        enabled = state.selected != null && !state.busy
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = "Apply to page")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                pendingKind = StampKind.STAMP
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Add stamp") }
                        OutlinedButton(
                            onClick = {
                                pendingKind = StampKind.SIGNATURE
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Add signature") }
                    }

                    Spacer(Modifier.height(8.dp))

                    if (state.stamps.isEmpty()) {
                        Text(
                            text = "No marks yet — photograph a stamp or a signature on plain paper",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    } else {
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(state.stamps, key = { it.id }) { stamp ->
                                MarkThumb(
                                    stamp = stamp,
                                    selected = state.selected?.id == stamp.id,
                                    onClick = { viewModel.select(stamp) },
                                    onLongClick = { deleteTarget = stamp }
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            when {
                state.loading -> CircularProgressIndicator()

                state.page == null -> Text(
                    text = state.error ?: "Nothing to show",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                else -> {
                    val page = state.page!!
                    val ratio = page.width.toFloat() / max(1, page.height)

                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(ratio)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .pointerInput(page) {
                                        detectTransformGestures { _, pan, zoom, rotation ->
                                            val dx = pan.x / size.width
                                            val dy = pan.y / size.height
                                            viewModel.nudge(
                                                deltaX = dx,
                                                deltaY = dy,
                                                scale = zoom,
                                                rotate = rotation
                                            )
                                        }
                                    }
                            ) {
                                Image(
                                    bitmap = page.asImageBitmap(),
                                    contentDescription = "Page",
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )
                                state.mark?.let { mark ->
                                    MarkOverlay(
                                        page = page,
                                        mark = mark,
                                        placement = state.placement,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }

                        // Fine adjustment row: no pinch needed for a small nudge.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            SmallStep("↺") { viewModel.nudge(rotate = -8f) }
                            SmallStep("−") { viewModel.nudge(scale = 0.92f) }
                            SmallStep("＋") { viewModel.nudge(scale = 1.08f) }
                            SmallStep("↻") { viewModel.nudge(rotate = 8f) }
                            SmallStep("\u2191") { viewModel.nudge(deltaY = -0.02f) }
                            SmallStep("\u2193") { viewModel.nudge(deltaY = 0.02f) }
                        }

                        state.selected?.let { stamp ->
                            Text(
                                text = "${stamp.name} · drag to move, pinch to resize",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            if (state.busy) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
            }
        }
    }

    // "What are you adding?" — decides how the background gets cleaned.
    pendingKind?.let { kind ->
        AlertDialog(
            onDismissRequest = { pendingKind = null },
            title = { Text(if (kind == StampKind.SIGNATURE) "Add a signature" else "Add a stamp") },
            text = {
                Text(
                    if (kind == StampKind.SIGNATURE) {
                        "Photograph your signature on plain paper. The paper is removed and the " +
                            "ink is kept, then saved in the app so you can sign any page."
                    } else {
                        "Photograph the stamp on plain paper. The paper is removed and the ink " +
                            "is kept, then saved in the app so you can stamp any page."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    activeKind = kind
                    pendingKind = null
                    galleryLauncher.launch("image/*")
                }) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("From gallery")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    activeKind = kind
                    pendingKind = null
                    val file = File(context.cacheDir, "stamp_capture.jpg")
                    cameraTarget = file
                    val uri = runCatching {
                        FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file
                        )
                    }.getOrNull()
                    if (uri != null) cameraLauncher.launch(uri)
                }) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Take photo")
                }
            }
        )
    }

    deleteTarget?.let { stamp ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove ${stamp.name}?") },
            text = { Text("It will be deleted from this device. Pages it was already added to keep it.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(stamp)
                    deleteTarget = null
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

/** Renders the mark with the same matrix [com.pocketscan.app.stamp.StampRenderer] will use. */
@Composable
private fun MarkOverlay(
    page: Bitmap,
    mark: Bitmap,
    placement: com.pocketscan.app.stamp.StampPlacement,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val widthFraction = placement.widthFraction.coerceIn(0.05f, 0.95f)
        val targetWidth = size.width * widthFraction
        val scale = targetWidth / max(1, mark.width)
        val centerX = size.width * placement.centerX
        val centerY = size.height * placement.centerY

        val matrix = Matrix().apply {
            postTranslate(-mark.width / 2f, -mark.height / 2f)
            postScale(scale, scale)
            postRotate(placement.rotationDegrees)
            postTranslate(centerX, centerY)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawBitmap(mark, matrix, paint)
        }
    }
}

@Composable
private fun MarkThumb(
    stamp: Stamp,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val bitmap = remember(stamp.path) {
        runCatching {
            android.graphics.BitmapFactory.decodeFile(stamp.path)
        }.getOrNull()
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(84.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = stamp.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(6.dp)
                )
            }
        }
        Text(
            text = stamp.name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun SmallStep(glyph: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.size(44.dp)
    ) {
        TextButton(onClick = onClick, modifier = Modifier.fillMaxSize()) {
            Text(glyph, style = MaterialTheme.typography.titleMedium)
        }
    }
}
