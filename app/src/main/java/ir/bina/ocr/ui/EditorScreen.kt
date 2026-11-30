package ir.bina.ocr.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.bina.ocr.MainViewModel
import ir.bina.ocr.model.PageResult
import ir.bina.ocr.util.TextExport
import ir.bina.ocr.util.formatCount
import ir.bina.ocr.util.formatDuration
import ir.bina.ocr.util.formatPercent
import ir.bina.ocr.util.suggestedFileName
import ir.bina.ocr.util.wordCount

@Composable
fun EditorScreen(vm: MainViewModel) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var showSaveSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showRebuild by remember { mutableStateOf(false) }

    val txtSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val ok = TextExport.writeToUri(context, uri, vm.documentText)
            vm.report(if (ok) "Saved as plain text" else "Could not write the file")
        }
    }
    val mdSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) {
            val ok = TextExport.writeToUri(context, uri, vm.documentText)
            vm.report(if (ok) "Saved as Markdown" else "Could not write the file")
        }
    }

    val text = vm.documentText
    val pageCount = vm.results.size
    val subtitle = buildString {
        append(formatCount(text.length)).append(" characters")
        append(" · ").append(formatCount(wordCount(text))).append(" words")
        if (pageCount > 0) append(" · $pageCount pages")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        ScreenHeader(
            title = "Result",
            subtitle = subtitle,
            onBack = { vm.back() },
            actions = {
                IconButton(onClick = {
                    TextExport.copyToClipboard(context, vm.documentText)
                    vm.report("Copied to clipboard")
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy")
                }
                IconButton(onClick = { showSaveSheet = true }) {
                    Icon(Icons.Rounded.Save, contentDescription = "Save")
                }
                IconButton(onClick = { showShareSheet = true }) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share")
                }
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip(label = "Document", selected = tab == 0, onClick = { tab = 0 })
            if (pageCount > 0) {
                ChoiceChip(label = "Pages", selected = tab == 1, onClick = { tab = 1 })
            }
        }

        if (tab == 0 || pageCount == 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { vm.updateDocument(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 8.dp),
                    placeholder = {
                        Text("Recognised text appears here. Fix typos, then save or share.")
                    },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.25f),
                    shape = MaterialTheme.shapes.large,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { showSaveSheet = true },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp),
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save")
                    }
                    Button(
                        onClick = { showShareSheet = true },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share")
                    }
                    if (pageCount > 0) {
                        IconButton(
                            onClick = { showRebuild = true },
                            modifier = Modifier.size(54.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Apply page separator again")
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(count = vm.results.size) { index ->
                    val result = vm.results[index]
                    PageResultCard(
                        result = result,
                        onCopy = {
                            TextExport.copyToClipboard(context, result.text)
                            vm.report("Page text copied")
                        },
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        TextButton(onClick = { showRebuild = true }) {
                            Text("Rebuild document with the current separator")
                        }
                    }
                }
            }
        }
    }

    if (showSaveSheet) {
        AlertDialog(
            onDismissRequest = { showSaveSheet = false },
            title = { Text("Save document") },
            text = { Text("Pick a format. The file is written wherever you choose, so it stays yours.") },
            confirmButton = {
                TextButton(onClick = {
                    showSaveSheet = false
                    txtSaver.launch(suggestedFileName("txt"))
                }) { Text("Plain text (.txt)") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSaveSheet = false
                    mdSaver.launch(suggestedFileName("md"))
                }) { Text("Markdown (.md)") }
            },
        )
    }

    if (showShareSheet) {
        AlertDialog(
            onDismissRequest = { showShareSheet = false },
            title = { Text("Share document") },
            text = { Text("Send the text itself, or a .txt attachment.") },
            confirmButton = {
                TextButton(onClick = {
                    showShareSheet = false
                    TextExport.shareText(context, vm.documentText, "Bina OCR text")
                }) { Text("Share text") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showShareSheet = false
                    val ok = TextExport.shareTextFile(
                        context = context,
                        text = vm.documentText,
                        fileName = suggestedFileName("txt"),
                        subject = "Bina OCR text",
                    )
                    if (!ok) vm.report("Could not share the file")
                }) { Text("Share .txt file") }
            },
        )
    }

    if (showRebuild) {
        AlertDialog(
            onDismissRequest = { showRebuild = false },
            title = { Text("Rebuild the document?") },
            text = { Text("This replaces your current text with the page results and the separator template from Settings. Manual edits are lost.") },
            confirmButton = {
                TextButton(onClick = {
                    showRebuild = false
                    vm.rebuildDocument()
                }) { Text("Rebuild") }
            },
            dismissButton = {
                TextButton(onClick = { showRebuild = false }) { Text("Keep my edits") }
            },
        )
    }
}

@Composable
private fun PageResultCard(result: PageResult, onCopy: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    text = result.label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onCopy) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy page text")
                }
            }
            Text(
                text = if (result.error != null) {
                    "Failed: ${result.error}"
                } else {
                    "${result.lineCount} lines · ${formatPercent(result.confidence)} mean confidence · ${formatDuration(result.millis)}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (result.error != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (result.text.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = result.text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
