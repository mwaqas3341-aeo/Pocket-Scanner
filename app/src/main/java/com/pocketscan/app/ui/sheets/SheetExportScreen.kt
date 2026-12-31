package com.pocketscan.app.ui.sheets

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.Surface
import com.pocketscan.app.ui.containerFactory

/**
 * Shows the table that was found in a scan, then puts it in Google Sheets.
 *
 * The preview matters: OCR guessing at a table is exactly the kind of thing that should be
 * looked at before it goes anywhere, and a scan of prose can easily be two columns wide by
 * accident. Nothing uploads until the button is pressed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetExportScreen(
    documentId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val viewModel: SheetExportViewModel = viewModel(
        key = "sheets-$documentId",
        factory = containerFactory<SheetExportViewModel> { container ->
            SheetExportViewModel(
                repository = container.repository,
                engine = container.ocrEngine,
                auth = container.driveAuth,
                driveApi = container.driveApi,
                documentId = documentId,
                workScope = container.appScope
            )
        }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onConsentResult(
            if (result.resultCode == android.app.Activity.RESULT_OK) result.data else null
        )
    }

    LaunchedEffect(state.consentRequest) {
        state.consentRequest?.let { sender ->
            viewModel.onConsentLaunched()
            runCatching {
                consentLauncher.launch(
                    androidx.activity.result.IntentSenderRequest.Builder(sender).build()
                )
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    BackHandler(onBack = onBack)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Table to Google Sheets", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when {
                                state.loading -> state.status
                                state.noTable -> "Nothing tabular found"
                                else -> "${state.rows} rows · ${state.columns} columns"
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
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(16.dp)
                ) {
                    val link = state.sheetUrl
                    if (link != null) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(link))
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (state.asCsv) "Open the CSV in Sheets" else "Open in Google Sheets")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, state.sheetName.orEmpty() + "\n" + link)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Share the link"))
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Share the link") }
                    } else {
                        Button(
                            onClick = { viewModel.createSheet() },
                            enabled = !state.loading && !state.busy && !state.noTable,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (state.busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(state.status.ifBlank { "Working…" })
                            } else {
                                Icon(Icons.Filled.GridOn, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Create the Google Sheet")
                            }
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                state.loading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(state.status, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                state.noTable -> {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("No table found", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "This scan doesn't look tabular. A table needs at least two " +
                                    "rows and two columns, with a clear gap between the columns.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { viewModel.analyze() }) { Text("Look again") }
                        }
                    }
                }

                else -> {
                    Text(
                        "Check the preview before uploading",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Card(Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            Column {
                                state.preview.forEachIndexed { index, row ->
                                    Row(
                                        modifier = Modifier.background(
                                            if (index == 0) {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            }
                                        )
                                    ) {
                                        row.forEach { cell ->
                                            Text(
                                                text = cell.ifBlank { "—" },
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace
                                                ),
                                                modifier = Modifier
                                                    .width(124.dp)
                                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    HorizontalDivider()
                                }
                                if (state.rows > state.preview.size) {
                                    Text(
                                        "… and ${state.rows - state.preview.size} more rows",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "The sheet is created in the PocketScan folder of your Google Drive. " +
                            "The scan itself is not changed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
