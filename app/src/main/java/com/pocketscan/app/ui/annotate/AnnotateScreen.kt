@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.annotate

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.scan.PageAnnotator
import com.pocketscan.app.scan.ShapeKind
import com.pocketscan.app.ui.containerFactory
import kotlin.math.min

/**
 * Add text / erase / watermark on one page.
 *
 * Text is placed by tapping where it should go — no drag handles to fight with on a phone —
 * and erasing samples the paper around the brush, so a removed mark leaves paper, not a white
 * patch.
 */
@Composable
fun AnnotateScreen(
    pageId: String,
    initialTool: AnnotateTool = AnnotateTool.TEXT,
    fatBrush: Boolean = false,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val viewModel: AnnotateViewModel = viewModel(
        key = "annotate-$pageId",
        factory = containerFactory<AnnotateViewModel> { container ->
            AnnotateViewModel(container.repository, pageId, container.appScope)
        }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var stroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var showTextDialog by remember { mutableStateOf(false) }
    var pendingPoint by remember { mutableStateOf<Offset?>(null) }
    var showWatermarkDialog by remember { mutableStateOf(false) }
    var brush by remember { mutableStateOf(if (fatBrush) 0.03f else 0.012f) }
    var shapeStart by remember { mutableStateOf<Offset?>(null) }

    androidx.compose.runtime.LaunchedEffect(Unit) { viewModel.setTool(initialTool) }

    val preview = state.preview

    // Anything added here is only a list of ops in memory until it is saved. Leaving with the
    // back arrow used to throw the lot away silently, which looked exactly like "my text
    // disappeared". Now leaving *saves*: the write runs on the app scope, so it survives the
    // screen being destroyed mid-save, and back only happens once the page is on disk.
    val dirty = state.canUndo || state.canRedo
    var leaving by remember { mutableStateOf(false) }

    fun leave() {
        if (!dirty || state.busy) {
            if (dirty && state.busy) return
            onBack()
            return
        }
        if (leaving) return
        leaving = true
        viewModel.save {
            leaving = false
            onSaved()
        }
    }

    BackHandler(onBack = ::leave)

    fun normalize(offset: Offset, clamp: Boolean): Offset? {
        val bitmap = preview ?: return null
        if (boxSize.width == 0 || boxSize.height == 0) return null
        val scale = min(
            boxSize.width.toFloat() / bitmap.width,
            boxSize.height.toFloat() / bitmap.height
        )
        val drawnWidth = bitmap.width * scale
        val drawnHeight = bitmap.height * scale
        val originX = (boxSize.width - drawnWidth) / 2f
        val originY = (boxSize.height - drawnHeight) / 2f
        var nx = (offset.x - originX) / drawnWidth
        var ny = (offset.y - originY) / drawnHeight
        if (!clamp && (nx < 0f || nx > 1f || ny < 0f || ny > 1f)) return null
        nx = nx.coerceIn(0f, 1f)
        ny = ny.coerceIn(0f, 1f)
        return Offset(nx, ny)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Edit page", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when (state.tool) {
                                AnnotateTool.TEXT -> "Tap the page where the text should go"
                                AnnotateTool.SHAPES -> "Drag to draw a " + state.shape.label.lowercase()
                                AnnotateTool.ERASE -> "Drag over what should disappear"
                                AnnotateTool.WATERMARK -> "Add a watermark across the page"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::leave, enabled = !leaving) {
                        if (leaving) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.undo() }, enabled = state.canUndo) {
                        Icon(Icons.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = { viewModel.redo() }, enabled = state.canRedo) {
                        Icon(Icons.Filled.Redo, contentDescription = "Redo")
                    }
                    IconButton(
                        onClick = {
                            viewModel.save {
                                onSaved()
                                android.widget.Toast
                                    .makeText(context, "Page updated", android.widget.Toast.LENGTH_SHORT)
                                    .show()
                            }
                        },
                        enabled = preview != null && !state.busy
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Check, contentDescription = "Save page")
                        }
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
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AnnotateTool.entries.forEach { tool ->
                            FilterChip(
                                selected = state.tool == tool,
                                onClick = { viewModel.setTool(tool) },
                                label = { Text(tool.label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    when (state.tool) {
                        AnnotateTool.TEXT -> {
                            OutlinedButton(
                                onClick = {
                                    // Default spot: the middle of the page, until the user taps.
                                    pendingPoint = Offset(0.5f, 0.5f)
                                    showTextDialog = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Type text\u2026") }
                        }

                        AnnotateTool.SHAPES -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ShapeKind.entries.forEach { kind ->
                                    FilterChip(
                                        selected = state.shape == kind,
                                        onClick = { viewModel.setShape(kind) },
                                        label = { Text(kind.label) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PageAnnotator.palette.forEach { argb ->
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .background(Color(argb), CircleShape)
                                            .border(
                                                width = if (argb == state.shapeColor) 3.dp else 1.dp,
                                                color = if (argb == state.shapeColor) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.outline
                                                },
                                                shape = CircleShape
                                            )
                                            .selectable(argb == state.shapeColor) {
                                                viewModel.setShapeColor(argb)
                                            }
                                    )
                                }
                            }
                            Text(
                                text = "Thickness",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = state.shapeThickness,
                                onValueChange = { viewModel.setShapeThickness(it) },
                                valueRange = 0.002f..0.04f
                            )
                        }

                        AnnotateTool.ERASE -> {
                            Text(
                                text = "Brush size",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = brush,
                                onValueChange = { brush = it },
                                valueRange = 0.005f..0.06f
                            )
                        }

                        AnnotateTool.WATERMARK -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Transparency", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = state.opacity,
                                        onValueChange = { viewModel.setOpacity(it) },
                                        valueRange = 0.08f..1f
                                    )
                                }
                                Column {
                                    Text("Tiled", style = MaterialTheme.typography.labelMedium)
                                    Switch(
                                        checked = state.tiled,
                                        onCheckedChange = { viewModel.setTiled(it) }
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { showWatermarkDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Watermark text\u2026") }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF101418))
        ) {
            if (preview == null) {
                if (state.loading) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                } else {
                    Text(
                        text = state.error ?: "Nothing to edit",
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }
            } else {
                val bitmap = preview
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { boxSize = it }
                        .pointerInput(state.tool, bitmap) {
                            when (state.tool) {
                                AnnotateTool.TEXT -> detectTapGestures { offset ->
                                    val point = normalize(offset, clamp = false) ?: return@detectTapGestures
                                    pendingPoint = point
                                    showTextDialog = true
                                }

                                AnnotateTool.SHAPES -> detectDragGestures(
                                    onDragStart = { offset ->
                                        stroke = listOf(offset)
                                        shapeStart = offset
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        stroke = stroke + change.position
                                    },
                                    onDragEnd = {
                                        val start = shapeStart
                                        val end = stroke.lastOrNull()
                                        stroke = emptyList()
                                        shapeStart = null
                                        if (start != null && end != null) {
                                            val from = normalize(start, clamp = true)
                                            val to = normalize(end, clamp = true)
                                            if (from != null && to != null) {
                                                viewModel.addShape(from.x, from.y, to.x, to.y)
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        stroke = emptyList()
                                        shapeStart = null
                                    }
                                )

                                else -> detectDragGestures(
                                    onDragStart = { offset ->
                                        stroke = listOf(offset)
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        stroke = stroke + change.position
                                    },
                                    onDragEnd = {
                                        val points = stroke.mapNotNull { point ->
                                            normalize(point, clamp = true)?.let { it.x to it.y }
                                        }
                                        stroke = emptyList()
                                        if (points.isNotEmpty()) {
                                            viewModel.eraseStroke(
                                                points = points,
                                                radiusFraction = brush,
                                                thorough = fatBrush
                                            )
                                        }
                                    },
                                    onDragCancel = { stroke = emptyList() }
                                )
                            }
                        }
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Page",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (stroke.isNotEmpty()) {
                        Canvas(Modifier.fillMaxSize()) {
                            for (index in 1 until stroke.size) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.65f),
                                    start = stroke[index - 1],
                                    end = stroke[index],
                                    strokeWidth = 12f
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTextDialog) {
        TextDialog(
            initialSize = if (fatBrush) 0.05f else 0.04f,
            onDismiss = { showTextDialog = false },
            onConfirm = { text, family, color, size, bold, italic ->
                val point = pendingPoint ?: Offset(0.5f, 0.5f)
                viewModel.addText(
                    text = text,
                    nx = point.x,
                    ny = point.y,
                    sizeFraction = size,
                    color = color,
                    family = family,
                    bold = bold,
                    italic = italic
                )
                showTextDialog = false
            }
        )
    }

    if (showWatermarkDialog) {
        WatermarkDialog(
            onDismiss = { showWatermarkDialog = false },
            onConfirm = { text, color ->
                viewModel.addWatermark(text = text, color = color)
                showWatermarkDialog = false
            }
        )
    }
}

/** Maps a system family name onto a Compose family, so the picker previews the real face. */
private fun composeFamily(family: String): androidx.compose.ui.text.font.FontFamily = when {
    family.startsWith("serif") -> androidx.compose.ui.text.font.FontFamily.Serif
    family == "monospace" -> androidx.compose.ui.text.font.FontFamily.Monospace
    family == "cursive" || family == "casual" ||
        family == "dancing-script" || family == "coming-soon" ->
        androidx.compose.ui.text.font.FontFamily.Cursive
    else -> androidx.compose.ui.text.font.FontFamily.SansSerif
}

@Composable
private fun TextDialog(
    initialSize: Float,
    onDismiss: () -> Unit,
    onConfirm: (text: String, family: String, color: Int, size: Float, bold: Boolean, italic: Boolean) -> Unit
) {
    var text by remember { mutableStateOf("") }
    var family by remember { mutableStateOf(AnnotateViewModel.FONTS.first()) }
    var colorArgb by remember { mutableStateOf(android.graphics.Color.BLACK) }
    var size by remember { mutableStateOf(initialSize) }
    var bold by remember { mutableStateOf(false) }
    var italic by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Text on the page") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("What to write") },
                    modifier = Modifier.fillMaxWidth()
                )

                // The four things people type on a form, one tap each.
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val today = remember {
                        java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
                            .format(java.util.Date())
                    }
                    listOf(today, "\u2713", "\u2717", "\u2713 \u2713").forEach { snippet ->
                        AssistChip(
                            onClick = { text = if (text.isBlank()) snippet else "$text $snippet" },
                            label = { Text(snippet) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                Text("Font", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AnnotateViewModel.FONTS.forEach { font ->
                        val selected = font == family
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .selectable(selected) { family = font }
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = AnnotateViewModel.fontLabel(font),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = composeFamily(font),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("Colour", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PageAnnotator.palette.forEach { argb ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(Color(argb), CircleShape)
                                .border(
                                    width = if (argb == colorArgb) 3.dp else 1.dp,
                                    color = if (argb == colorArgb) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                    shape = CircleShape
                                )
                                .selectable(argb == colorArgb) { colorArgb = argb }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Size", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = size,
                        onValueChange = { size = it },
                        valueRange = 0.015f..0.2f,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = bold, onClick = { bold = !bold }, label = { Text("Bold") })
                    FilterChip(selected = italic, onClick = { italic = !italic }, label = { Text("Italic") })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text, family, colorArgb, size, bold, italic) },
                enabled = text.isNotBlank()
            ) { Text("Place text") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun WatermarkDialog(
    onDismiss: () -> Unit,
    onConfirm: (text: String, color: Int) -> Unit
) {
    var text by remember { mutableStateOf("CONFIDENTIAL") }
    var colorArgb by remember { mutableStateOf(android.graphics.Color.BLACK) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Watermark") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Watermark text") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text("Colour", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PageAnnotator.palette.forEach { argb ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(Color(argb), CircleShape)
                                .border(
                                    width = if (argb == colorArgb) 3.dp else 1.dp,
                                    color = if (argb == colorArgb) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                    shape = CircleShape
                                )
                                .selectable(argb == colorArgb) { colorArgb = argb }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Transparency and tiling are set on the bar below the page.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text, colorArgb) },
                enabled = text.isNotBlank()
            ) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
