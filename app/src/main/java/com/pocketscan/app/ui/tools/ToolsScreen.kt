@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pocketscan.app.ui.components.HomeTab
import com.pocketscan.app.ui.components.PocketScanBottomBar

/**
 * The toolbox.
 *
 * Every tile does something — there are no "coming soon" entries — and each one starts by
 * asking which page or which documents it applies to, so a non-technical user never has to
 * guess where a tool lives.
 */
@Composable
fun ToolsScreen(
    onOpenTool: (ToolId) -> Unit,
    onSelectTab: (HomeTab) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Tools", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Everything you can do to a page",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            PocketScanBottomBar(current = HomeTab.TOOLS, onSelect = onSelectTab)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val recent = androidx.compose.runtime.remember { RecentTools.read(context) }
            if (recent.isNotEmpty()) {
                Text(
                    text = "Recent",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    recent.forEach { id ->
                        Box(Modifier.weight(1f)) { ToolCard(id, onOpenTool) }
                    }
                    repeat(3 - recent.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(18.dp))
            }

            ToolGroup(title = "Write on the page") {
                ToolRow(ToolId.SIGNATURE, ToolId.STAMP, onOpenTool)
                ToolRow(ToolId.TEXT, ToolId.MARKS, onOpenTool)
                ToolRow(ToolId.WATERMARK, ToolId.ERASE, onOpenTool)
                ToolRow(ToolId.REMOVE_WATERMARK, null, onOpenTool)
                ToolRow(ToolId.LOGO, ToolId.PAGE_NUMBERS, onOpenTool)

            }

            Spacer(Modifier.height(18.dp))

            ToolGroup(title = "Rearrange files") {
                ToolRow(ToolId.MERGE, ToolId.EXTRACT_PDF, onOpenTool)
                ToolRow(ToolId.EXTRACT_PAGES, ToolId.ID_CARD, onOpenTool)
                ToolRow(ToolId.SPLIT_SPREAD, null, onOpenTool)
            }

            Spacer(Modifier.height(18.dp))

            ToolGroup(title = "Backup and app") {
                ToolRow(ToolId.DRIVE, ToolId.UPDATE, onOpenTool)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ToolGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
    content()
}

@Composable
private fun ToolRow(
    left: ToolId,
    right: ToolId?,
    onOpenTool: (ToolId) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ToolCard(left, onOpenTool, Modifier.weight(1f))
        if (right != null) {
            ToolCard(right, onOpenTool, Modifier.weight(1f))
        } else {
            Spacer(Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun ToolCard(
    id: ToolId,
    onOpenTool: (ToolId) -> Unit,
    modifier: Modifier = Modifier
) {
    val info = ToolCatalogue.info(id)
    Surface(
        onClick = { onOpenTool(id) },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier.size(38.dp),
                contentAlignment = Alignment.Center
            ) {
                ToolIcon(info.icon)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = info.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = info.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun ToolIcon(icon: ImageVector) {
    androidx.compose.material3.Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(26.dp)
    )
}
