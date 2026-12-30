@file:OptIn(ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.crop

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.scan.ScanFilter
import com.pocketscan.app.ui.containerFactory

@Composable
fun CropFilterScreen(
    pageId: String,
    initialFilterId: String? = null,
    onDone: () -> Unit
) {
    val viewModel: CropFilterViewModel = viewModel(
        key = "crop-$pageId",
        factory = containerFactory<CropFilterViewModel> { container ->
            CropFilterViewModel(
                repository = container.repository,
                processor = container.processor,
                pageId = pageId,
                initialFilterId = initialFilterId
            )
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Crop & Filter") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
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
                            .padding(vertical = 12.dp)
                    ) {
                        when (state.mode) {
                            EditorMode.CROP -> CropControls(
                                autoDetected = state.autoDetected,
                                onRotate = viewModel::rotateClockwise,
                                onReset = viewModel::resetQuad,
                                onUseFull = viewModel::resetQuad
                            )

                            EditorMode.FILTER -> FilterRow(
                                selected = state.filter,
                                onSelect = viewModel::onFilterChange
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
        ) {
            ModeTabs(
                mode = state.mode,
                onModeChange = viewModel::setMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                val bitmap = if (state.mode == EditorMode.FILTER) {
                    state.processedPreview ?: state.originalPreview
                } else {
                    state.originalPreview
                }

                if (bitmap == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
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
                            if (state.mode == EditorMode.CROP) {
                                CropOverlay(
                                    quad = state.quad,
                                    onQuadChange = viewModel::onQuadChange,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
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
private fun ModeTabs(mode: EditorMode, onModeChange: (EditorMode) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ModeTab(
            label = "Crop",
            icon = { Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(18.dp)) },
            selected = mode == EditorMode.CROP,
            onClick = { onModeChange(EditorMode.CROP) },
            modifier = Modifier.weight(1f)
        )
        ModeTab(
            label = "Filter",
            icon = {
                Icon(
                    Icons.Filled.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            selected = mode == EditorMode.FILTER,
            onClick = { onModeChange(EditorMode.FILTER) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ModeTab(
    label: String,
    icon: @Composable () -> Unit,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = container,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            icon()
            Spacer(Modifier.size(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun CropControls(
    autoDetected: Boolean,
    onRotate: () -> Unit,
    onReset: () -> Unit,
    onUseFull: () -> Unit
) {
    Column {
        Text(
            text = if (autoDetected) {
                "Page edges detected — drag the corners to fine-tune"
            } else {
                "Drag the four corners to match the page edges"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
        ) {
            OutlinedButton(onClick = onRotate) {
                Icon(Icons.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Rotate")
            }
            OutlinedButton(onClick = onUseFull) {
                Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Full page")
            }
            TextButton(onClick = onReset) { Text("Reset") }
        }
    }
}

@Composable
private fun FilterRow(selected: ScanFilter, onSelect: (ScanFilter) -> Unit) {
    Column {
        Text(
            text = "Choose a look — applied to the cropped page",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ScanFilter.entries) { filter ->
                FilterChip(
                    selected = filter == selected,
                    onClick = { onSelect(filter) },
                    label = { Text(filter.label) }
                )
            }
        }
    }
}
