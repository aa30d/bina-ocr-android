package ir.bina.ocr.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.bina.ocr.MainViewModel
import ir.bina.ocr.model.ArtifactState
import ir.bina.ocr.model.ArtifactStateKind
import ir.bina.ocr.model.DEFAULT_PAGE_SEPARATOR
import ir.bina.ocr.model.DocumentBuilder
import ir.bina.ocr.model.PageResult
import ir.bina.ocr.model.PageScale
import ir.bina.ocr.model.ReaderRole
import ir.bina.ocr.model.RoleChoice
import ir.bina.ocr.model.ThresholdMode
import ir.bina.ocr.util.formatBytes
import kotlin.math.roundToInt

private data class SeparatorPreset(val label: String, val template: String)

private val SEPARATOR_PRESETS = listOf(
    SeparatorPreset("Default", DEFAULT_PAGE_SEPARATOR),
    SeparatorPreset("Blank line", "\n\n"),
    SeparatorPreset("Rule", "\n\n---\n\n"),
    SeparatorPreset("Form feed", "\u000C"),
    SeparatorPreset("Page label", "\n\nPage \$PAGE of \$TOTAL\n\n"),
)

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val artifacts by vm.artifacts.collectAsStateWithLifecycle()
    var pendingReader by remember { mutableStateOf<ReaderRole?>(null) }
    var vocabImport by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    val readerImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val role = pendingReader
        pendingReader = null
        if (uri != null && role != null) vm.importReader(role, uri)
    }
    val vocabImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val wanted = vocabImport
        vocabImport = false
        if (uri != null && wanted) vm.importVocab(uri)
    }

    val installedReaders = ReaderRole.entries.count { artifacts[it.key]?.kind == ArtifactStateKind.INSTALLED }
    val totalBytes = artifacts.values
        .filter { it.kind == ArtifactStateKind.INSTALLED }
        .sumOf { it.totalBytes }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        ScreenHeader(
            title = "Settings",
            subtitle = "$installedReaders/5 readers · ${formatBytes(totalBytes)} on device",
            onBack = { vm.back() },
            actions = {
                IconButton(onClick = { showAbout = true }) {
                    Icon(Icons.Rounded.Info, contentDescription = "About")
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SectionCard(
                    title = "Reader",
                    supporting = "Which of the five CTC readers is used. Auto picks printed for PDF pages and body for photos.",
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RoleChoice.entries.forEach { choice ->
                            ChoiceChip(
                                label = choice.label,
                                selected = vm.options.role == choice,
                                onClick = { vm.updateOptions { options -> options.copy(role = choice) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val activeRoles = if (vm.options.role == RoleChoice.AUTO) {
                        listOf(ReaderRole.BODY, ReaderRole.PRINTED)
                    } else {
                        listOf(vm.options.role.resolve(emptyPage()))
                    }
                    activeRoles.forEach { role ->
                        val installed = artifacts[role.key]?.kind == ArtifactStateKind.INSTALLED
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Dot(
                                color = if (installed) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${role.title} — ${if (installed) "installed" else "not installed"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }

            item {
                SectionCard(
                    title = "Page separator",
                    supporting = "Inserted between pages. Tokens: \$PAGE (number of the page that follows), \$TOTAL, \$FILE. Escapes: \\n, \\t, \\f.",
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Insert between pages",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = vm.options.separatorEnabled,
                            onCheckedChange = { enabled -> vm.updateOptions { it.copy(separatorEnabled = enabled) } },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = vm.options.separatorTemplate,
                        onValueChange = { value -> vm.updateOptions { it.copy(separatorTemplate = value) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Separator template") },
                        enabled = vm.options.separatorEnabled,
                        maxLines = 3,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        shape = MaterialTheme.shapes.small,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SEPARATOR_PRESETS.forEach { preset ->
                            ChoiceChip(
                                label = preset.label,
                                selected = vm.options.separatorTemplate == preset.template,
                                onClick = { vm.updateOptions { it.copy(separatorTemplate = preset.template) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Preview",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    val preview = remember(vm.options) {
                        DocumentBuilder.build(
                            results = listOf(
                                PageResult("First page", "First page text", 1, 0f, 0L),
                                PageResult("Second page", "Second page text", 1, 0f, 0L),
                            ),
                            options = vm.options,
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = preview.ifBlank { "(nothing)" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(12.dp),
                            maxLines = 12,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row {
                        TextButton(onClick = { vm.resetSeparator() }) { Text("Reset to default") }
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "default: \$PAGE\\n\\n---\\n\\n",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                SectionCard(
                    title = "Preprocessing",
                    supporting = "How pages are cleaned up before line detection.",
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Auto-deskew", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Estimate the page tilt and rotate it straight. Costs a little time per page.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = vm.options.autoDeskew,
                            onCheckedChange = { enabled -> vm.updateOptions { it.copy(autoDeskew = enabled) } },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Threshold", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThresholdMode.entries.forEach { mode ->
                            ChoiceChip(
                                label = if (mode == ThresholdMode.SAUVOLA) "Local (Sauvola)" else "Global (Otsu)",
                                selected = vm.options.threshold == mode,
                                onClick = { vm.updateOptions { it.copy(threshold = mode) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Page resolution", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PageScale.entries.forEach { scale ->
                            ChoiceChip(
                                label = "${scale.label} · ${scale.maxSide}px",
                                selected = vm.options.pageScale == scale,
                                onClick = { vm.updateOptions { it.copy(pageScale = scale) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "CPU threads: ${vm.options.threads}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Slider(
                        value = vm.options.threads.toFloat(),
                        onValueChange = { value ->
                            vm.updateOptions { it.copy(threads = value.roundToInt().coerceIn(1, 4)) }
                        },
                        valueRange = 1f..4f,
                        steps = 2,
                    )
                }
            }

            item {
                SectionCard(
                    title = "Readers & vocabulary",
                    supporting = "Downloaded once from ${ir.bina.ocr.data.ModelStore.REPO_ID} (pinned revision), verified with SHA-256. Nothing is bundled in the APK.",
                ) {
                    Button(
                        onClick = { vm.downloadAll() },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Download all readers (≈ 105 MB)")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vocabImporter.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                            Text("Import vocab.json")
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { vm.refreshModels() }) { Text("Refresh") }
                    }

                    ArtifactRow(
                        title = "vocab.json",
                        subtitle = "CTC alphabet shared by all readers (${formatBytes(20_007L)})",
                        state = artifacts[MainViewModel.VOCAB_KEY] ?: ArtifactState(),
                        onDownload = { vm.downloadVocab() },
                        onDelete = { vm.deleteVocab() },
                        onImport = {
                            vocabImport = true
                            vocabImporter.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                    )

                    ReaderRole.entries.forEach { role ->
                        ArtifactRow(
                            title = role.title,
                            subtitle = role.blurb,
                            state = artifacts[role.key] ?: ArtifactState(),
                            onDownload = { vm.downloadReader(role) },
                            onDelete = { vm.deleteReader(role) },
                            onImport = {
                                pendingReader = role
                                readerImporter.launch(arrayOf("application/octet-stream", "*/*"))
                            },
                        )
                    }
                }
            }

            item {
                SectionCard(
                    title = "About",
                    supporting = "Bina OCR reads images and PDFs with the Bina 0.4 Rizeh readers on this device.",
                ) {
                    TextButton(onClick = { showAbout = true }) { Text("Attribution & licenses") }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("Attribution") },
            text = {
                Column {
                    Text(
                        "Reader weights: Bina 0.4 Rizeh by Reza2kn, released under CC BY-NC 4.0. " +
                            "The LiteRT INT4 conversion and its validation are part of the same release. " +
                            "Detector/layout components of the original pipeline derive from Surya.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "This app runs only the five line readers. Line detection, reading order and bidi " +
                            "conversion are re-implemented locally; the model card's page-pipeline caveats still apply.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Models are not redistributed here. They are downloaded from " +
                            "huggingface.co/Reza2kn/Bina-0.4-Rizeh-LiteRT-INT4 at revision 00d4fa4a.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text("Close") }
            },
        )
    }
}

private fun emptyPage() = ir.bina.ocr.model.PageItem(
    id = -1L,
    uri = android.net.Uri.EMPTY,
    isPdf = false,
    pdfPageIndex = 0,
    label = "",
    sourceName = "",
    thumbnail = null,
)

@Composable
private fun ArtifactRow(
    title: String,
    subtitle: String,
    state: ArtifactState,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onImport: () -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                val status = when (state.kind) {
                    ArtifactStateKind.INSTALLED -> "Installed · ${formatBytes(state.totalBytes)}"
                    ArtifactStateKind.DOWNLOADING -> {
                        val progress = state.progress
                        if (progress != null) {
                            "Downloading · ${(progress * 100f).roundToInt()}%"
                        } else {
                            "Downloading…"
                        }
                    }
                    ArtifactStateKind.FAILED -> state.message ?: "Download failed"
                    ArtifactStateKind.ABSENT -> "Not installed · ${formatBytes(state.totalBytes)}"
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = when (state.kind) {
                        ArtifactStateKind.INSTALLED -> MaterialTheme.colorScheme.tertiary
                        ArtifactStateKind.FAILED -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            when (state.kind) {
                ArtifactStateKind.DOWNLOADING -> CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(26.dp),
                )
                ArtifactStateKind.INSTALLED -> IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete $title")
                }
                else -> IconButton(onClick = onDownload) {
                    Icon(Icons.Rounded.Download, contentDescription = "Download $title")
                }
            }
        }
        if (state.kind == ArtifactStateKind.DOWNLOADING) {
            Spacer(Modifier.height(8.dp))
            ThinProgress(state.progress)
        }
        TextButton(onClick = onImport) {
            Text("Import file…", style = MaterialTheme.typography.labelMedium)
        }
    }
}
