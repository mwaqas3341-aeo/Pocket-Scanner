@file:OptIn(ExperimentalMaterial3Api::class)

package com.pocketscan.app.ui.ocr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.foundation.shape.RoundedCornerShape
import com.pocketscan.app.ocr.OcrModel
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketscan.app.ui.containerFactory
import com.pocketscan.app.util.ShareUtils
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Editable OCR text. Each page gets its own text field; whatever the user types is written
 * back to the page, so the document itself changes — library search, the PDF text layer and
 * the .txt export all use the corrected wording.
 */
@Composable
fun OcrScreen(
    documentId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val viewModel: OcrViewModel = viewModel(
        key = "ocr-$documentId",
        factory = containerFactory<OcrViewModel> { container ->
            OcrViewModel(
                repository = container.repository,
                engine = container.ocrEngine,
                documentId = documentId,
                // Writes outlive this screen: tapping back must not cancel the last edit.
                backgroundScope = container.appScope
            )
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()
    var tipVisible by remember { mutableStateOf(true) }
    var showRerunWarning by remember { mutableStateOf(false) }
    // The model lives in Play services now; while it is arriving we say so instead of letting
    // an empty result look like a failed scan.
    val ocrScript = remember { com.pocketscan.app.data.OcrLanguagePreferences.current(context) }
    val modelReady = remember { OcrModel.isReady(context, ocrScript) }

    if (showRerunWarning) {
        AlertDialog(
            onDismissRequest = { showRerunWarning = false },
            title = { Text("Read the pages again?") },
            text = {
                Text(
                    "This replaces the text on every page with a fresh reading of the scan, " +
                        "including anything you typed or corrected by hand."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRerunWarning = false
                    viewModel.rerun()
                }) { Text("Read again") }
            },
            dismissButton = {
                TextButton(onClick = { showRerunWarning = false }) { Text("Keep my text") }
            }
        )
    }

    // Leaving with unsaved keystrokes must not throw them away.
    fun leave() {
        viewModel.saveNow()
        onBack()
    }
    BackHandler(onBack = ::leave)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Extracted text", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when {
                                state.saving -> "Saving…"
                                state.dirty -> "Unsaved changes"
                                else -> "${state.engineName} · tap the text to edit"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::leave) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.dirty || state.saving) {
                        IconButton(onClick = { viewModel.saveNow() }) {
                            Icon(Icons.Filled.Save, contentDescription = "Save changes")
                        }
                    }
                    IconButton(onClick = { showRerunWarning = true }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Run OCR again")
                    }
                }
            )
        },
        bottomBar = {
            if (!state.loading && state.pages.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.saveNow()
                                clipboard.setText(AnnotatedString(state.text))
                                scope.launch {
                                    android.widget.Toast
                                        .makeText(context, "Copied to clipboard", android.widget.Toast.LENGTH_SHORT)
                                        .show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.saveNow {
                                    viewModel.saveAsTextFile { file ->
                                        if (file != null) {
                                            ShareUtils.shareFile(context, file, "text/plain", "Share text")
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(".txt")
                        }
                        Button(
                            onClick = {
                                viewModel.saveNow()
                                ShareUtils.shareText(context, state.text, "Share text")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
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
        ) {
            if (!modelReady) {
                // Information, not a question. The download is already queued and will happen
                // on Wi-Fi by itself; saying so is the whole interaction.
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Filled.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = OcrModel.waitingMessage(ocrScript),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            when {
                state.loading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text(state.status, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                state.pages.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Filled.TextSnippet,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = state.error ?: "No text found",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { viewModel.rerun() }) { Text("Try again") }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                    ) {
                        if (tipVisible) {
                            TipCard(
                                text = "Correct any misread words right here. Your edits are saved into " +
                                    "the document, so search, the searchable PDF and the .txt export use them.",
                                onDismiss = { tipVisible = false }
                            )
                        }

                        state.pages.forEachIndexed { index, page ->
                            PageEditor(
                                label = if (state.pages.size == 1) {
                                    "Recognised text"
                                } else {
                                    "Page ${index + 1} of ${state.pages.size}"
                                },
                                text = page.text,
                                emptyHint = "Nothing was recognised on this page — you can type the text yourself.",
                                onTextChange = { viewModel.onPageTextChange(page.pageId, it) }
                            )
                        }

                        if (state.error != null) {
                            Text(
                                text = state.error.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                            )
                        }

                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TipCard(text: String, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Got it") }
            }
        }
    }
}

@Composable
private fun PageEditor(
    label: String,
    text: String,
    emptyHint: String,
    onTextChange: (String) -> Unit
) {
    Column(modifier = Modifier.padding(top = 14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(
                text = "${text.trim().length} characters",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(emptyHint, style = MaterialTheme.typography.bodySmall)
            },
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                lineHeight = 21.sp
            ),
            minLines = 8,
            maxLines = 40,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences
            )
        )
    }
}
