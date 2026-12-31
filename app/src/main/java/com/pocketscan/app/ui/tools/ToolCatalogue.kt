package com.pocketscan.app.ui.tools

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.ui.graphics.vector.ImageVector

/** Every tool the app offers, in one place, so Home and the Tools tab never disagree. */
enum class ToolId {
    SIGNATURE,
    STAMP,
    LOGO,
    PAGE_NUMBERS,
    EXTRACT_PAGES,
    ID_CARD,
    SPLIT_SPREAD,
    TABLE_SHEETS,
    TEXT,
    MARKS,
    ERASE,
    WATERMARK,
    REMOVE_WATERMARK,
    MERGE,
    EXTRACT_PDF,
    DRIVE,
    UPDATE
}

data class ToolInfo(
    val id: ToolId,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
)

object ToolCatalogue {

    val all: List<ToolInfo> = listOf(
        ToolInfo(
            ToolId.SIGNATURE,
            "Signature",
            "Add your saved signature to a page",
            Icons.Filled.BorderColor
        ),
        ToolInfo(
            ToolId.STAMP,
            "Stamp",
            "Company stamp, seal or mark",
            Icons.Filled.Verified
        ),
        ToolInfo(
            ToolId.ID_CARD,
            "ID card",
            "Front and back on one A4 page",
            Icons.Filled.Badge
        ),
        ToolInfo(
            ToolId.SPLIT_SPREAD,
            "Split spread",
            "A photo of two pages becomes two pages",
            Icons.Filled.MenuBook
        ),
        ToolInfo(
            ToolId.MARKS,
            "Highlight & marks",
            "Highlight, arrows, boxes and circles",
            Icons.Filled.Highlight
        ),
        ToolInfo(
            ToolId.PAGE_NUMBERS,
            "Page numbers",
            "\"Page 1 of 7\" in the footer of every page",
            Icons.Filled.FormatListNumbered
        ),
        ToolInfo(
            ToolId.EXTRACT_PAGES,
            "Extract pages",
            "Pull pages out into a new scan",
            Icons.Filled.ContentCut
        ),
        ToolInfo(
            ToolId.LOGO,
            "Logo",
            "Your logo in a corner of every page",
            Icons.Filled.Business
        ),
        ToolInfo(
            ToolId.TABLE_SHEETS,
            "Table to Sheets",
            "Turn a scanned table into a Google Sheet",
            Icons.Filled.TableChart
        ),
        ToolInfo(
            ToolId.TEXT,
            "Add text",
            "Type on the page \u2014 any font, any colour",
            Icons.Filled.TextFields
        ),
        ToolInfo(
            ToolId.ERASE,
            "Erase",
            "Rub out a stain, a hand or a smudge",
            Icons.Filled.Backspace
        ),
        ToolInfo(
            ToolId.WATERMARK,
            "Watermark",
            "Tiled or single text across the page",
            Icons.Filled.BrandingWatermark
        ),
        ToolInfo(
            ToolId.REMOVE_WATERMARK,
            "Remove watermark",
            "Erase a watermark and rebuild the paper",
            Icons.Filled.WaterDrop
        ),
        ToolInfo(
            ToolId.MERGE,
            "Merge files",
            "Join several scans into one document",
            Icons.Filled.CallMerge
        ),
        ToolInfo(
            ToolId.EXTRACT_PDF,
            "Extract PDF pages",
            "Pull pages out of a PDF into a scan",
            Icons.Filled.PictureAsPdf
        ),
        ToolInfo(
            ToolId.DRIVE,
            "Google Drive",
            "Back up, restore, delete online copies",
            Icons.Filled.CloudUpload
        ),
        ToolInfo(
            ToolId.UPDATE,
            "Updates",
            "Check for a newer version",
            Icons.Filled.Refresh
        )
    )

    /** The short strip on Home: the tools a person reaches for while scanning. */
    val homeStrip: List<ToolInfo> = listOf(
        ToolId.SIGNATURE,
        ToolId.STAMP,
        ToolId.LOGO,
        ToolId.TEXT,
        ToolId.ERASE,
        ToolId.WATERMARK,
        ToolId.MERGE,
        ToolId.EXTRACT_PDF,
        ToolId.DRIVE
    ).mapNotNull { id -> all.firstOrNull { it.id == id } }

    fun info(id: ToolId): ToolInfo = all.first { it.id == id }
}
