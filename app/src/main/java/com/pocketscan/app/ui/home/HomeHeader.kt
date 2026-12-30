package com.pocketscan.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pocketscan.app.ui.components.SectionCaption
import com.pocketscan.app.ui.components.ToolTile
import com.pocketscan.app.ui.tools.ToolCatalogue
import com.pocketscan.app.ui.tools.ToolId

/**
 * The top of the Home screen: the two things people actually come here to do (scan, import),
 * the tool strip, and then the scan list underneath.
 */
@Composable
fun HomeHeader(
    onScan: () -> Unit,
    onImport: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenTool: (ToolId) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ActionCard(
                icon = Icons.Filled.DocumentScanner,
                title = "Scan",
                subtitle = "Single or batch",
                filled = true,
                onClick = onScan,
                modifier = Modifier.weight(1f)
            )
            ActionCard(
                icon = Icons.Filled.PhotoLibrary,
                title = "Import",
                subtitle = "Photos or a PDF",
                filled = false,
                onClick = onImport,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionCaption("Tools")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onOpenTools) { Text("See all") }
        }

        LazyRow(
            contentPadding = PaddingValues(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(ToolCatalogue.homeStrip, key = { it.id.name }) { tool ->
                ToolTile(
                    icon = tool.icon,
                    title = tool.title,
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    onClick = { onOpenTool(tool.id) }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        SectionCaption("Recent scans", modifier = Modifier.padding(bottom = 2.dp))
    }
}

@Composable
private fun ActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = if (filled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val content = if (filled) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.background(container).padding(16.dp)) {
            Column {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            content.copy(alpha = 0.16f),
                            RoundedCornerShape(12.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = content
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = content.copy(alpha = 0.75f)
                )
            }
        }
    }
}
