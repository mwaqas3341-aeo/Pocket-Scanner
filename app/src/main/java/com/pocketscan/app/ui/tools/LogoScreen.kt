@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.pocketscan.app.ui.tools

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.logo.LogoCorner
import com.pocketscan.app.stamp.Stamp
import com.pocketscan.app.ui.components.FileImage
import com.pocketscan.app.ui.containerFactory

/**
 * Logo: keep your logo once, then drop it into the same corner of every page of a scan.
 *
 * The picture the logo was cut from is kept, so "Remove background" can be run again at any
 * time — including long after the logo has been used.
 */
@Composable
fun LogoScreen(
    onBack: () -> Unit,
    onApplied: (documentId: String, pageCount: Int) -> Unit
) {
    val viewModel: LogoViewModel = viewModel(
        key = "logo",
        factory = containerFactory<LogoViewModel> { container ->
            LogoViewModel(
                repository = container.repository,
                stampStore = container.stampStore,
                driveBackup = container.driveBackup,
                logoPreferences = container.logoPreferences,
                context = container.context
            )
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    var documentId by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importLogo(uri)
    }

    LaunchedEffect(Unit) {
        // Default to the newest scan — that is almost always the one being finalised.
        if (documentId == null) documentId = documents.firstOrNull()?.id
    }
    LaunchedEffect(documents) {
        if (documentId == null) documentId = documents.firstOrNull()?.id
    }

    val selectedDocument = documents.firstOrNull { it.id == documentId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Logo", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Same corner on every page",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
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
                        .padding(14.dp)
                ) {
                    Button(
                        onClick = {
                            documentId?.let { id ->
                                viewModel.applyToDocument(id) { pages ->
                                    onApplied(id, pages)
                                }
                            }
                        },
                        enabled = state.selected != null &&
                            documentId != null &&
                            !state.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(state.status ?: "Working\u2026", maxLines = 1)
                        } else {
                            Icon(Icons.Filled.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (documentId == null) {
                                    "Pick a scan first"
                                } else {
                                    "Add logo to every page of ${selectedDocument?.name ?: "the scan"}"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // ---- the logo shelf
            Text("Your logos", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))

            LazyRow(
                contentPadding = PaddingValues(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "add") {
                    Column(
                        modifier = Modifier
                            .size(78.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .combinedClickable(onClick = { picker.launch("image/*") }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add a logo")
                        Text("Add logo", style = MaterialTheme.typography.labelSmall)
                    }
                }

                items(state.logos, key = { it.id }) { logo ->
                    val isSelected = state.selected?.id == logo.id
                    Box(
                        modifier = Modifier
                            .size(78.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = RoundedCornerShape(14.dp)
                            )
                            .combinedClickable(
                                onClick = { viewModel.select(logo) },
                                onLongClick = { viewModel.delete(logo) }
                            )
                    ) {
                        FileImage(
                            path = logo.path,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Remove the background when adding", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Cuts the paper, desk or wall out of the picture, leaving just the logo",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.removeBackground,
                    onCheckedChange = { viewModel.setRemoveBackground(it) }
                )
            }

            state.selected?.let { logo ->
                Spacer(Modifier.height(12.dp))
                LogoCard(
                    logo = logo,
                    canRemoveBackground = state.canRemoveBackground,
                    busy = state.busy,
                    onRemoveBackground = { viewModel.removeBackgroundAgain(logo) },
                    onDelete = { viewModel.delete(logo) }
                )
            }

            state.status?.let { message ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            state.error?.let { message ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(20.dp))

            // ---- where it goes
            Text("Corner", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LogoCorner.entries.take(3).forEach { corner ->
                    FilterChip(
                        selected = state.corner == corner,
                        onClick = { viewModel.setCorner(corner) },
                        label = { Text(corner.label) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LogoCorner.entries.drop(3).forEach { corner ->
                    FilterChip(
                        selected = state.corner == corner,
                        onClick = { viewModel.setCorner(corner) },
                        label = { Text(corner.label) }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "Size \u2014 ${(state.size * 100).toInt()}% of the page width",
                style = MaterialTheme.typography.labelLarge
            )
            Slider(
                value = state.size,
                onValueChange = { viewModel.setSize(it) },
                valueRange = 0.08f..0.6f
            )

            // ---- remembered setting
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (state.autoApply) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Add it automatically to every new scan",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (state.autoApply) {
                                "Saved: ${state.corner.label} \u00b7 ${(state.size * 100).toInt()}% of the " +
                                    "page width \u2014 every page gets it the moment its crop is saved"
                            } else {
                                "Off \u2014 pages only get a logo when you press the button below"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.autoApply,
                        onCheckedChange = { viewModel.setAutoApply(it) }
                    )
                }
            }

            // ---- schematic preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(14.dp)
                    )
                    .padding(10.dp)
            ) {
                val mark = state.mark
                if (mark != null) {
                    Image(
                        bitmap = mark.asImageBitmap(),
                        contentDescription = "Logo preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(state.size)
                            .align(state.corner.alignment())
                    )
                } else {
                    Text(
                        text = "Pick or add a logo to see where it lands",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ---- which scan
            Text("Scan", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(documents, key = { it.id }) { document ->
                    FilterChip(
                        selected = document.id == documentId,
                        onClick = { documentId = document.id },
                        label = {
                            Text(
                                text = "${document.name} \u00b7 ${document.pageCount}p",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(150.dp)
                            )
                        }
                    )
                }
            }

            if (documents.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                ToolNotice("Scan something first, then come back — a logo needs pages to go on.")
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LogoCard(
    logo: Stamp,
    canRemoveBackground: Boolean,
    busy: Boolean,
    onRemoveBackground: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    FileImage(path = logo.path, contentScale = ContentScale.Fit)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = logo.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (canRemoveBackground) {
                            "Original picture kept \u2014 background can be removed again"
                        } else {
                            "No original picture on this phone"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete logo",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onRemoveBackground,
                enabled = canRemoveBackground && !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Remove background again")
            }
        }
    }
}

private fun LogoCorner.alignment(): Alignment = when (this) {
    LogoCorner.TOP_LEFT -> Alignment.TopStart
    LogoCorner.TOP_RIGHT -> Alignment.TopEnd
    LogoCorner.BOTTOM_LEFT -> Alignment.BottomStart
    LogoCorner.BOTTOM_RIGHT -> Alignment.BottomEnd
    LogoCorner.CENTRE -> Alignment.Center
}
