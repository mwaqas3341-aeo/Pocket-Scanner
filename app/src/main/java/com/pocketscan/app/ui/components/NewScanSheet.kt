@file:OptIn(ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * "Scan" — and the only question the camera actually needs answered: **one page or many?**
 *
 * Two options, in the biggest type on the sheet, because that is the whole decision. The camera
 * repeats the same two choices as a switch at the top of the viewfinder, so this sheet is a
 * shortcut rather than a gate: pick one, or pick the other from inside the camera without coming
 * back here.
 *
 * The old sheet had five rows — camera single, camera batch, gallery one, gallery several, PDF —
 * which mixed two different intentions ("take a photo" and "use something I already have") and
 * made a one-tap decision into a menu. Scanning and importing are now separate buttons, and each
 * one asks only what it needs (see [ImportSheet]).
 */
@Composable
fun ScanModeSheet(
    onDismiss: () -> Unit,
    onSingle: () -> Unit,
    onBatch: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
        ) {
            Text(
                text = "Scan",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "One page, or a whole document? You can switch inside the camera too.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))

            ModeCard(
                icon = Icons.Filled.PhotoCamera,
                title = "Single page",
                subtitle = "One photo, then straight to cropping",
                onClick = onSingle
            )
            Spacer(Modifier.height(10.dp))
            ModeCard(
                icon = Icons.Filled.Collections,
                title = "Batch",
                subtitle = "Keep shooting — one document, many pages",
                onClick = onBatch
            )
        }
    }
}

/**
 * "Import" — the two things that actually exist on a phone: photos, or a PDF.
 *
 * Photos are always multi-select: the picker lets somebody take one, three or thirty, and asking
 * which before opening it was a question with only downside. A single PDF is imported as pages
 * through the same reader the Tools tab uses.
 */
@Composable
fun ImportSheet(
    onDismiss: () -> Unit,
    onPhotos: () -> Unit,
    onPdf: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
        ) {
            Text(
                text = "Import",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Bring in something you already have.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))

            ModeCard(
                icon = Icons.Filled.PhotoLibrary,
                title = "Photos",
                subtitle = "Choose one or several pictures from the gallery",
                onClick = onPhotos
            )
            Spacer(Modifier.height(10.dp))
            ModeCard(
                icon = Icons.Filled.PictureAsPdf,
                title = "PDF file",
                subtitle = "Turn an existing PDF into scan pages you can crop and search",
                onClick = onPdf
            )
        }
    }
}

/** A big, tappable row: icon, title, one line of explanation. */
@Composable
private fun ModeCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.contentColorFor(
                    MaterialTheme.colorScheme.secondaryContainer
                ),
                modifier = Modifier.size(23.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Small caption used above grouped blocks on the Home screen. */
@Composable
fun SectionCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

/** Rounded tile used in the Home tools strip and the Tools grid. */
@Composable
fun ToolTile(
    icon: ImageVector,
    title: String,
    container: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(container, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.contentColorFor(container),
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2
        )
    }
}
