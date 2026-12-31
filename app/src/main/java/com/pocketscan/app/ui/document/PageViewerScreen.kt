@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.pocketscan.app.ui.document

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.ui.components.FileImage
import com.pocketscan.app.ui.containerFactory

/**
 * A plain reader: swipe through the pages full screen, pinch to zoom, double-tap to fit.
 *
 * The crop editor is for *changing* a page; this is for looking at one, which is what people
 * want nine times out of ten after a scan.
 */
@Composable
fun PageViewerScreen(
    documentId: String,
    startPageId: String? = null,
    onBack: () -> Unit,
    onEditPage: (pageId: String) -> Unit
) {
    val viewModel: DocumentViewModel = viewModel(
        key = "document-$documentId",
        factory = containerFactory<DocumentViewModel> { container ->
            DocumentViewModel(
                repository = container.repository,
                context = container.context,
                ocrEngine = container.ocrEngine,
                documentId = documentId
            )
        }
    )

    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val document by viewModel.document.collectAsStateWithLifecycle()

    // The pager is built before the pages have loaded, so it starts at 0 and jumps once they
    // arrive; without this the reader always opened on page one.
    val startIndex = pages.indexOfFirst { it.id == startPageId }.coerceAtLeast(0)
    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { pages.size }
    )

    LaunchedEffect(startIndex, pages.size) {
        if (pages.isNotEmpty() && pagerState.currentPage != startIndex) {
            pagerState.scrollToPage(startIndex.coerceIn(0, pages.lastIndex))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = document?.name ?: "Pages",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                        Text(
                            text = if (pages.isEmpty()) {
                                "No pages"
                            } else {
                                "Page ${pagerState.currentPage + 1} of ${pages.size}"
                            },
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
                    val current = pages.getOrNull(pagerState.currentPage)
                    if (current != null) {
                        IconButton(onClick = { onEditPage(current.id) }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Crop this page")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black)
        ) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
                val page = pages.getOrNull(index) ?: return@HorizontalPager
                ZoomablePage(path = page.displayPath)
            }

            if (pages.size > 1) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp)
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${pages.size}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

/**
 * One page with pinch-zoom and pan. Double-tap toggles between fit and 2.2×.
 *
 * The transform lives in Compose state, so swiping to another page resets it — a zoomed page
 * you swiped away from should come back at fit, not still cropped in.
 */
@Composable
private fun ZoomablePage(path: String?) {
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offsetX by remember(path) { mutableFloatStateOf(0f) }
    var offsetY by remember(path) { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(path) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    if (scale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            }
            .pointerInput(path) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.2f
                        }
                    }
                )
            }
    ) {
        FileImage(
            path = path,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                )
        )
    }
}
