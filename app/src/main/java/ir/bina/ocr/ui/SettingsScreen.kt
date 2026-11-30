package ir.bina.ocr.ui

import android.os.Build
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
import androidx.compose.material.icons.rounded.FolderOpen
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
import ir.bina.ocr.data.ModelAsset
import ir.bina.ocr.data.ModelAssets
import ir.bina.ocr.model.ArtifactState
import ir.bina.ocr.model.ArtifactStateKind
import ir.bina.ocr.model.DEFAULT_PAGE_SEPARATOR
import ir.bina.ocr.model.DocumentBuilder
import ir.bina.ocr.model.PageResult
import ir.bina.ocr.model.PageScale
import ir.bina.ocr.model.ThresholdMode
import ir.bina.ocr.util.formatBytes
import kotlin.math.roundToInt

private data class SeparatorPreset(val label: String, val labelFa: String, val template: String)

private val SEPARATOR_PRESETS = listOf(
    SeparatorPreset("Default", "پیش‌فرض", DEFAULT_PAGE_SEPARATOR),
    SeparatorPreset("Blank line", "خط خالی", "\n\n"),
    SeparatorPreset("Rule", "خط جداکننده", "\n\n---\n\n"),
    SeparatorPreset("Form feed", "فید فرم", "\u000C"),
    SeparatorPreset("Page label", "برچسب صفحه", "\n\nPage \$PAGE of \$TOTAL\n\n"),
)

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val artifacts by vm.artifacts.collectAsStateWithLifecycle()
    var showAbout by remember { mutableStateOf(false) }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.loadModelsFromStorage(uris)
    }

    val stateOf: (ModelAsset) -> ArtifactState = { asset ->
        artifacts[asset.key] ?: ArtifactState(ArtifactStateKind.ABSENT, 0L, asset.bytes)
    }

    val installed = ModelAssets.all.count { stateOf(it).kind == ArtifactStateKind.INSTALLED }
    val installedBytes = ModelAssets.all
        .filter { stateOf(it).kind == ArtifactStateKind.INSTALLED }
        .sumOf { it.bytes }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        ScreenHeader(
            title = tr("Settings", "تنظیمات"),
            subtitle = tr(
                "$installed/${ModelAssets.all.size} model files · ${formatBytes(installedBytes)} on device",
                "$installed از ${ModelAssets.all.size} فایل مدل · ${formatBytes(installedBytes)} روی دستگاه",
            ),
            onBack = { vm.back() },
            actions = {
                IconButton(onClick = { showAbout = true }) {
                    Icon(Icons.Rounded.Info, contentDescription = tr("About", "درباره"))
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
                    title = tr("Appearance", "ظاهر"),
                    supporting = tr(
                        "Language and colours of the app itself.",
                        "زبان و رنگ‌های خود برنامه.",
                    ),
                ) {
                    Text(tr("Language", "زبان"), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppLanguage.entries.forEach { language ->
                            ChoiceChip(
                                label = when (language) {
                                    AppLanguage.SYSTEM -> tr("System", "سیستم")
                                    AppLanguage.ENGLISH -> "English"
                                    AppLanguage.PERSIAN -> "فارسی"
                                },
                                selected = vm.language == language,
                                onClick = { vm.applyLanguage(language) },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Material You colours", "رنگ‌های Material You"), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    tr(
                                        "Follow the wallpaper palette.",
                                        "هماهنگ با رنگ‌های پس‌زمینه دستگاه.",
                                    )
                                } else {
                                    tr("Needs Android 12 or newer.", "به اندروید ۱۲ یا بالاتر نیاز دارد.")
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = vm.dynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                            onCheckedChange = { enabled -> vm.applyDynamicColors(enabled) },
                        )
                    }
                }
            }

            item {
                SectionCard(
                    title = tr("Page separator", "جداکننده صفحه"),
                    supporting = tr(
                        "Inserted between pages. Tokens: \$PAGE (number of the page that follows), \$TOTAL, \$FILE. Escapes: \\n, \\t, \\f.",
                        "بین صفحه‌ها درج می‌شود. نشانه‌ها: \$PAGE (شماره صفحه بعد)، \$TOTAL، \$FILE. کدهای فرار: \\n، \\t، \\f.",
                    ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = tr("Insert between pages", "درج بین صفحه‌ها"),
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
                        label = { Text(tr("Separator template", "الگوی جداکننده")) },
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
                                label = tr(preset.label, preset.labelFa),
                                selected = vm.options.separatorTemplate == preset.template,
                                onClick = { vm.updateOptions { it.copy(separatorTemplate = preset.template) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = tr("Preview", "پیش‌نمایش"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    val previewPages = listOf(
                        PageResult(tr("First page", "صفحه اول"), "متن صفحه اول", 1, 0f, 0L),
                        PageResult(tr("Second page", "صفحه دوم"), "متن صفحه دوم", 1, 0f, 0L),
                    )
                    val preview = remember(vm.options, previewPages) {
                        DocumentBuilder.build(results = previewPages, options = vm.options)
                    }
                    val emptyPreview = tr("(nothing)", "(خالی)")
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = preview.ifBlank { emptyPreview },
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(12.dp),
                            maxLines = 12,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row {
                        TextButton(onClick = { vm.resetSeparator() }) { Text(tr("Reset to default", "بازگشت به پیش‌فرض")) }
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
                    title = tr("Preprocessing", "پیش‌پردازش"),
                    supporting = tr(
                        "How pages are cleaned up before line detection. Microscopy does its own page detection and only uses the page resolution.",
                        "چگونگی آماده‌سازی صفحه‌ها پیش از تشخیص خط. Microscopy تشخیص صفحه را خودش انجام می‌دهد و فقط از دقت صفحه استفاده می‌کند.",
                    ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Auto-deskew", "تراز خودکار کجی"), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                tr(
                                    "Estimate the page tilt and rotate it straight.",
                                    "کجی صفحه را تخمین بزن و آن را صاف کن.",
                                ),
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
                    Text(tr("Threshold", "آستانه"), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThresholdMode.entries.forEach { mode ->
                            ChoiceChip(
                                label = if (mode == ThresholdMode.SAUVOLA) {
                                    tr("Local (Sauvola)", "محلی (Sauvola)")
                                } else {
                                    tr("Global (Otsu)", "سراسری (Otsu)")
                                },
                                selected = vm.options.threshold == mode,
                                onClick = { vm.updateOptions { it.copy(threshold = mode) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(tr("Page resolution", "دقت صفحه"), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PageScale.entries.forEach { scale ->
                            ChoiceChip(
                                label = "${tr(scale.label, scale.labelFa)} · ${scale.maxSide}px",
                                selected = vm.options.pageScale == scale,
                                onClick = { vm.updateOptions { it.copy(pageScale = scale) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = tr(
                            "CPU threads: ${vm.options.threads}",
                            "رشته‌های پردازنده: ${vm.options.threads}",
                        ),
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
                    title = tr("Models", "مدل‌ها"),
                    supporting = tr(
                        "Downloaded once from the pinned Hugging Face revisions and verified with SHA-256. Nothing is bundled in the APK.",
                        "یک‌بار از نسخه‌های مشخص‌شده در Hugging Face دانلود و با SHA-256 بررسی می‌شوند. هیچ مدلی در برنامه همراه نیست.",
                    ),
                ) {
                    Button(
                        onClick = { vm.downloadAll() },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(tr("Download every model (≈ 145 MB)", "دانلود همه مدل‌ها (حدود ۱۴۵ مگابایت)"))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { modelPicker.launch(arrayOf("*/*")) }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Load from storage", "بارگذاری از حافظه"))
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { vm.refreshModels() }) { Text(tr("Refresh", "به‌روزرسانی")) }
                    }

                    ModelGroup(
                        title = tr("Vocabulary", "واژگان"),
                        assets = listOf(ModelAssets.vocab),
                        vm = vm,
                        stateOf = stateOf,
                    )
                    ModelGroup(
                        title = tr("Rizeh · LiteRT line readers", "Rizeh · خوانشگرهای خط LiteRT"),
                        assets = ModelAssets.rizehReaders,
                        vm = vm,
                        stateOf = stateOf,
                    )
                    ModelGroup(
                        title = tr("Microscopy · LiteRT page OCR", "Microscopy · OCR صفحه با LiteRT"),
                        assets = ModelAssets.microscopy,
                        vm = vm,
                        stateOf = stateOf,
                    )
                }
            }

            item {
                SectionCard(
                    title = tr("About", "درباره"),
                    supporting = tr(
                        "Bina OCR reads images and PDFs with the Bina 0.4 models on this device.",
                        "بینا OCR تصاویر و پی‌دی‌اف‌ها را با مدل‌های بینا ۰.۴ روی همین دستگاه می‌خواند.",
                    ),
                ) {
                    TextButton(onClick = { showAbout = true }) { Text(tr("Attribution & licenses", "ارجاع‌ها و مجوزها")) }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text(tr("Attribution", "ارجاع‌ها")) },
            text = {
                Column {
                    Text(
                        tr(
                            "Rizeh (line readers, LiteRT INT4) and Microscopy (LiteRT detector + reader) are by " +
                                "Reza2kn and released under CC BY-NC 4.0. Microscopy is a fine-tune of " +
                                "llamaindex/OCRia-nano-1; the detector components of the original Bina pipeline " +
                                "derive from Surya.",
                            "مدل Rizeh (خوانشگرهای خط، LiteRT INT4) و Microscopy (آشکارساز و خوانشگر LiteRT) " +
                                "ساخته Reza2kn و با مجوز CC BY-NC 4.0 منتشر شده‌اند. Microscopy تنظیم دقیق " +
                                "llamaindex/OCRia-nano-1 است و بخش آشکارساز خط لوله اصلی Bina از Surya گرفته شده است.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        tr(
                            "This app runs only the readers and detectors. Line ordering, bidi conversion and " +
                                "the editor are implemented locally.",
                            "این برنامه فقط خوانشگرها و آشکارسازها را اجرا می‌کند. ترتیب خواندن، تبدیل دوسویه و " +
                                "ویرایشگر به‌صورت محلی پیاده‌سازی شده‌اند.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        tr(
                            "Models are not redistributed here. They are downloaded from huggingface.co at " +
                                "pinned revisions.",
                            "مدل‌ها در این برنامه بازتوزیع نمی‌شوند و از huggingface.co با نسخه مشخص دانلود می‌شوند.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text(tr("Close", "بستن")) }
            },
        )
    }
}

@Composable
private fun ModelGroup(
    title: String,
    assets: List<ModelAsset>,
    vm: MainViewModel,
    stateOf: (ModelAsset) -> ArtifactState,
) {
    Spacer(Modifier.height(14.dp))
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(4.dp))
    assets.forEach { asset ->
        ArtifactRow(
            title = tr(asset.title, asset.titleFa),
            subtitle = tr(asset.detail, asset.detailFa),
            state = stateOf(asset),
            onDownload = { vm.downloadAsset(asset) },
            onDelete = { vm.deleteAsset(asset) },
        )
    }
    if (assets.size > 1) {
        val done = assets.count { stateOf(it).kind == ArtifactStateKind.INSTALLED }
        val total = assets.size
        Text(
            text = tr("$done/$total installed", "$done از $total نصب شده"),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ArtifactRow(
    title: String,
    subtitle: String,
    state: ArtifactState,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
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
                    ArtifactStateKind.INSTALLED -> tr(
                        "Installed · ${formatBytes(state.totalBytes)}",
                        "نصب‌شده · ${formatBytes(state.totalBytes)}",
                    )
                    ArtifactStateKind.DOWNLOADING -> {
                        val progress = state.progress
                        if (progress != null) {
                            tr("Downloading · ${(progress * 100f).roundToInt()}%", "دانلود · ${(progress * 100f).roundToInt()}٪")
                        } else {
                            tr("Downloading…", "در حال دانلود…")
                        }
                    }
                    ArtifactStateKind.FAILED -> state.message ?: tr("Download failed", "دانلود ناموفق")
                    ArtifactStateKind.ABSENT -> tr(
                        "Not installed · ${formatBytes(state.totalBytes)}",
                        "نصب نشده · ${formatBytes(state.totalBytes)}",
                    )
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
                    Icon(Icons.Rounded.Delete, contentDescription = tr("Delete $title", "حذف $title"))
                }
                else -> IconButton(onClick = onDownload) {
                    Icon(Icons.Rounded.Download, contentDescription = tr("Download $title", "دانلود $title"))
                }
            }
        }
        if (state.kind == ArtifactStateKind.DOWNLOADING) {
            Spacer(Modifier.height(8.dp))
            ThinProgress(state.progress)
        }
    }
}
