@file:OptIn(ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.crop

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.scan.Adjustments
import com.pocketscan.app.scan.ScanFilter
import com.pocketscan.app.ui.containerFactory
import kotlin.math.roundToInt

/**
 * The page editor: crop and filter together on one screen.
 *
 * Most scanners walk through "crop" and then "enhance" as two steps; this screen
 * keeps the border handles and the filter strip on screen at the same time, so a preset can
 * be judged while the crop is being adjusted. It opens automatically after a capture or an
 * import, and hands off to the next uncropped page when saved.
 */
@Composable
fun CropFilterScreen(
    pageId: String,
    documentId: String? = null,
    chainNextPage: Boolean = false,
    initialFilterId: String? = null,
    onDone: (nextPageId: String?) -> Unit
) {
    val viewModel: CropFilterViewModel = viewModel(
        key = "crop-$pageId",
        factory = containerFactory<CropFilterViewModel> { container ->
            CropFilterViewModel(
                repository = container.repository,
                processor = container.processor,
                pageId = pageId,
                initialFilterId = initialFilterId,
                documentId = documentId,
                chainNextPage = chainNextPage,
                autoLogo = container.autoLogo,
                backgroundScope = container.appScope,
                ocrEngine = container.ocrEngine
            )
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()
    var showAdjust by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Crop & Filter") },
                navigationIcon = {
                    IconButton(onClick = { onDone(null) }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Button(
                        onClick = { viewModel.save(onDone) },
                        enabled = !state.saving && !state.loading,
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        if (state.saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text("Save")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (!state.loading) {
                Surface(tonalElevation = 3.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(top = 6.dp, bottom = 10.dp)
                    ) {
                        // Rotate / full page / reset, then the filter strip — both visible
                        // at the same time as the corners.
                        CropActions(
                            autoDetected = state.autoDetected,
                            onRotate = viewModel::rotateClockwise,
                            onReset = viewModel::resetQuad
                        )
                        Spacer(Modifier.height(6.dp))
                        FilterRow(
                            selected = state.filter,
                            previews = state.filterPreviews,
                            adjustments = state.adjustments,
                            onSelect = viewModel::onFilterChange,
                            onOpenAdjust = { showAdjust = true }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
        ) {
            val bitmap = state.filteredPreview ?: state.originalPreview

            if (bitmap == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
                    var width = maxWidth
                    var height = width / ratio
                    if (height > maxHeight) {
                        height = maxHeight
                        width = height * ratio
                    }

                    Box(
                        modifier = Modifier
                            .size(width, height)
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(6.dp))
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Page preview",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                        val loupeSource = remember(bitmap) { bitmap.asImageBitmap() }
                        CropOverlay(
                            quad = state.quad,
                            onQuadChange = viewModel::onQuadChange,
                            modifier = Modifier.fillMaxSize(),
                            image = loupeSource
                        )
                    }
                }
            }
        }
    }

    if (showAdjust) {
        ModalBottomSheet(onDismissRequest = { showAdjust = false }) {
            AdjustSheet(
                adjustments = state.adjustments,
                onBrightness = viewModel::onBrightnessChange,
                onContrast = viewModel::onContrastChange,
                onDetail = viewModel::onDetailChange,
                onReset = viewModel::resetAdjustments,
                onDone = { showAdjust = false }
            )
        }
    }

    state.error?.let { message ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = viewModel::clearError,
            title = { Text("Something went wrong") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::clearError) { Text("OK") }
            }
        )
    }
}

@Composable
private fun CropActions(
    autoDetected: Boolean,
    onRotate: () -> Unit,
    onReset: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (autoDetected) {
                "Edges detected — fine-tune a corner or a side dot"
            } else {
                "Drag a corner, or a side dot to move a whole edge"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onRotate) {
            Icon(Icons.Filled.RotateRight, contentDescription = "Rotate", modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onReset) {
            Icon(Icons.Filled.CropFree, contentDescription = "Full page", modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onReset) {
            Icon(Icons.Filled.RestartAlt, contentDescription = "Reset the detected edges", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun FilterRow(
    selected: ScanFilter,
    previews: Map<ScanFilter, Bitmap>,
    adjustments: Adjustments,
    onSelect: (ScanFilter) -> Unit,
    onOpenAdjust: () -> Unit
) {
    Column {
        Text(
            text = "Filters apply to the cropped page only",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, bottom = 4.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(ScanFilter.entries.toList(), key = { it.id }) { filter ->
                    FilterCard(
                        filter = filter,
                        preview = previews[filter],
                        selected = filter == selected,
                        onClick = { onSelect(filter) }
                    )
                }
            }

            // The equaliser entry point, next to the filter strip.
            Surface(
                onClick = onOpenAdjust,
                shape = RoundedCornerShape(10.dp),
                color = if (adjustments.isIdentity) {
                    MaterialTheme.colorScheme.surfaceVariant
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                modifier = Modifier
                    .padding(end = 16.dp)
                    .size(width = 56.dp, height = 96.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Adjust brightness, contrast and detail",
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Adjust",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                    if (!adjustments.isIdentity) {
                        Spacer(Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = selected.hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Start,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
    }
}

/**
 * One swatch in the filter strip: the page itself rendered through that preset, with
 * the preset's name written across the bottom of the thumbnail.
 */
@Composable
private fun FilterCard(
    filter: ScanFilter,
    preview: Bitmap?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val image = remember(preview) { preview?.asImageBitmap() }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 2.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(
            modifier = Modifier.size(width = 76.dp, height = 96.dp)
        ) {
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = filter.label,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                }
            }

            // Name plate on top of the thumbnail.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        if (selected) accent.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.58f)
                    )
                    .padding(vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = filter.label,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }

            if (selected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(16.dp)
                        .background(Color.White, CircleShape)
                )
            }
        }
    }
}

/**
 * Brightness / contrast / detail sliders — the "equaliser" panel. Changes are
 * applied to the preview live (debounced) and persisted per page on save.
 */
@Composable
private fun AdjustSheet(
    adjustments: Adjustments,
    onBrightness: (Int) -> Unit,
    onContrast: (Int) -> Unit,
    onDetail: (Int) -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Adjust",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            if (!adjustments.isIdentity) {
                TextButton(onClick = onReset) { Text("Reset") }
            }
            Button(onClick = onDone) { Text("Done") }
        }

        AdjustSlider(
            label = "Brightness",
            value = adjustments.brightness,
            range = -100..100,
            onChange = onBrightness
        )
        AdjustSlider(
            label = "Contrast",
            value = adjustments.contrast,
            range = -100..100,
            onChange = onContrast
        )
        AdjustSlider(
            label = "Detail",
            value = adjustments.detail,
            range = 0..100,
            onChange = onDetail
        )

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Applies to this page only, on top of the selected filter.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun AdjustSlider(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit
) {
    Column(modifier = Modifier.padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(
                text = when {
                    range.first < 0 && value > 0 -> "+$value"
                    else -> value.toString()
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = 0
        )
    }
}
