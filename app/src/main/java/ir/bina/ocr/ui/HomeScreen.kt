package ir.bina.ocr.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.bina.ocr.MainViewModel
import ir.bina.ocr.data.ModelAsset
import ir.bina.ocr.model.ArtifactState
import ir.bina.ocr.model.ArtifactStateKind
import ir.bina.ocr.model.DetectorChoice
import ir.bina.ocr.model.ModelFamily
import ir.bina.ocr.model.PageItem
import ir.bina.ocr.model.ReaderPrecision
import ir.bina.ocr.model.RoleChoice
import ir.bina.ocr.model.Screen
import ir.bina.ocr.util.formatBytes

@Composable
fun HomeScreen(vm: MainViewModel) {
    val artifacts by vm.artifacts.collectAsStateWithLifecycle()
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(MAX_IMAGES),
        onResult = { uris -> if (uris.isNotEmpty()) vm.addImages(uris) },
    )
    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris -> if (uris.isNotEmpty()) vm.addPdfs(uris) },
    )
    val modelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris -> if (uris.isNotEmpty()) vm.loadModelsFromStorage(uris) },
    )

    val stateOf: (ModelAsset) -> ArtifactState = { asset ->
        artifacts[asset.key] ?: ArtifactState(ArtifactStateKind.ABSENT, 0L, asset.bytes)
    }

    val required = vm.requiredAssets()
    val missing = required.filter { stateOf(it).kind != ArtifactStateKind.INSTALLED }
    val anyDownloading = artifacts.values.any { it.kind == ArtifactStateKind.DOWNLOADING }
    val gridState = rememberLazyGridState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        HomeHeader(onSettings = { vm.navigate(Screen.Settings) })

        LazyVerticalGrid(
            columns = GridCells.Adaptive(140.dp),
            state = gridState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ReaderCard(
                    vm = vm,
                    artifacts = artifacts,
                    missing = missing,
                    downloading = anyDownloading,
                    onLoadFromStorage = { modelPicker.launch(arrayOf("*/*")) },
                )
            }

            if (vm.draftAvailable) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    DraftCard(
                        onOpen = { vm.openDraft() },
                        onDiscard = { vm.discardDraft() },
                    )
                }
            }

            if (vm.pages.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyPages(
                        onImages = { launchImages(imagePicker) },
                        onPdf = { pdfPicker.launch(arrayOf("application/pdf")) },
                    )
                }
            }

            items(items = vm.pages, key = { it.id }) { page ->
                val index = vm.pages.indexOfFirst { it.id == page.id }
                PageTile(
                    page = page,
                    index = index,
                    count = vm.pages.size,
                    onRemove = { vm.removePage(page.id) },
                    onMoveUp = { vm.movePage(page.id, -1) },
                    onMoveDown = { vm.movePage(page.id, 1) },
                )
            }

            if (vm.pages.isNotEmpty()) {
                item {
                    AddTile(onClick = { launchImages(imagePicker) })
                }
            }
        }

        HomeActions(
            pageCount = vm.pages.size,
            ready = missing.isEmpty(),
            adding = vm.addingPages,
            onImages = { launchImages(imagePicker) },
            onPdf = { pdfPicker.launch(arrayOf("application/pdf")) },
            onRead = { vm.startOcr() },
            onClear = { vm.clearPages() },
        )
    }
}

private fun launchImages(launcher: androidx.activity.result.ActivityResultLauncher<PickVisualMediaRequest>) {
    launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
}

@Composable
private fun HomeHeader(onSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = tr("Bina OCR", "بینا OCR"), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = tr("On-device Persian OCR", "تشخیص متن فارسی روی دستگاه"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Rounded.Settings, contentDescription = tr("Settings", "تنظیمات"))
        }
    }
}

/**
 * Reader selection lives on the first screen: family, then the reader variant for
 * that family, with the install state of exactly the files that run needs.
 */
@Composable
private fun ReaderCard(
    vm: MainViewModel,
    artifacts: Map<String, ArtifactState>,
    missing: List<ModelAsset>,
    downloading: Boolean,
    onLoadFromStorage: () -> Unit,
) {
    val options = vm.options
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = tr("Reader", "خوانشگر"),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = tr(options.family.blurb, options.family.blurbFa),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModelFamily.entries.forEach { family ->
                    ChoiceChip(
                        label = tr(family.label, family.labelFa),
                        selected = options.family == family,
                        onClick = { vm.updateOptions { it.copy(family = family) } },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (options.family == ModelFamily.RIZEH) {
                    RoleChoice.entries.forEach { role ->
                        ChoiceChip(
                            label = tr(role.label, role.labelFa),
                            selected = options.role == role,
                            onClick = { vm.updateOptions { it.copy(role = role) } },
                        )
                    }
                } else {
                    ReaderPrecision.entries.forEach { precision ->
                        ChoiceChip(
                            label = tr(precision.label, precision.labelFa),
                            selected = options.precision == precision,
                            onClick = { vm.updateOptions { it.copy(precision = precision) } },
                        )
                    }
                    DetectorChoice.entries.forEach { detector ->
                        ChoiceChip(
                            label = tr(detector.label, detector.labelFa),
                            selected = options.detector == detector,
                            onClick = { vm.updateOptions { it.copy(detector = detector) } },
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            val ready = missing.isEmpty()
            val missingBytes = missing.sumOf { it.bytes }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(
                    color = when {
                        downloading -> MaterialTheme.colorScheme.tertiary
                        ready -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.error
                    },
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        downloading -> tr("Preparing the reader…", "در حال آماده‌سازی خوانشگر…")
                        ready -> tr("Ready · ${requiredSize(artifacts, vm)}", "آماده · ${requiredSize(artifacts, vm)}")
                        else -> tr(
                            "${missing.size} file(s) missing · ${formatBytes(missingBytes)}",
                            "${missing.size} فایل کم است · ${formatBytes(missingBytes)}",
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            if (!ready && !downloading) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.installFamily(options.family) },
                        shape = CircleShape,
                    ) {
                        Text(tr("Install ${options.family.label}", "نصب ${options.family.labelFa}"))
                    }
                    TextButton(onClick = onLoadFromStorage) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = tr("From storage", "از حافظه"),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = onLoadFromStorage) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tr("Load a model from storage", "بارگذاری مدل از حافظه"),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

private fun requiredSize(artifacts: Map<String, ArtifactState>, vm: MainViewModel): String {
    val bytes = vm.requiredAssets().sumOf { asset ->
        val state = artifacts[asset.key]
        if (state?.kind == ArtifactStateKind.INSTALLED) state.totalBytes else 0L
    }
    return formatBytes(bytes)
}

@Composable
private fun DraftCard(onOpen: () -> Unit, onDiscard: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tr("Last result", "آخرین نتیجه"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = tr("Continue where you left off", "از همان‌جا ادامه دهید"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            TextButton(onClick = onDiscard) {
                Text(tr("Discard", "حذف"), color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Button(onClick = onOpen, shape = CircleShape) {
                Text(tr("Open", "باز کردن"))
            }
        }
    }
}

@Composable
private fun EmptyPages(onImages: () -> Unit, onPdf: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = tr("Start a document", "یک سند را شروع کنید"),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = tr(
                    "Pick several images at once, or add a PDF and every page is rendered and read in order. " +
                        "Edit the text afterwards, then save or share it.",
                    "چند تصویر را هم‌زمان انتخاب کنید، یا فایل پی‌دی‌اف بیفزایید تا همه صفحه‌ها به ترتیب خوانده شوند. " +
                        "سپس متن را ویرایش کنید و ذخیره یا به اشتراک بگذارید.",
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onImages, shape = CircleShape) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Images", "تصاویر"))
                }
                OutlinedButton(onClick = onPdf, shape = CircleShape) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("PDF", "پی‌دی‌اف"))
                }
            }
        }
    }
}

@Composable
private fun PageTile(
    page: PageItem,
    index: Int,
    count: Int,
    onRemove: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.78f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                val thumbnail = page.thumbnail
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = page.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                FilledIconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(30.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = tr("Remove page", "حذف صفحه"),
                        modifier = Modifier.size(16.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilledIconButton(
                        onClick = onMoveUp,
                        enabled = index > 0,
                        modifier = Modifier.size(28.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Icon(
                            Icons.Rounded.ArrowUpward,
                            contentDescription = tr("Move up", "جابه‌جایی به بالا"),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    FilledIconButton(
                        onClick = onMoveDown,
                        enabled = index < count - 1,
                        modifier = Modifier.size(28.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Icon(
                            Icons.Rounded.ArrowDownward,
                            contentDescription = tr("Move down", "جابه‌جایی به پایین"),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = page.label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.62f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            FilledIconButton(
                onClick = onClick,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = tr("Add pages", "افزودن صفحه"))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = tr("Add pages", "افزودن صفحه"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HomeActions(
    pageCount: Int,
    ready: Boolean,
    adding: Boolean,
    onImages: () -> Unit,
    onPdf: () -> Unit,
    onRead: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onImages,
                    enabled = !adding,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Images", "تصاویر"))
                }
                OutlinedButton(
                    onClick = onPdf,
                    enabled = !adding,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("PDF", "پی‌دی‌اف"))
                }
                if (pageCount > 0) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = tr("Clear pages", "پاک کردن صفحه‌ها"))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onRead,
                enabled = pageCount > 0 && ready,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = when {
                        pageCount == 0 -> tr("Add pages to begin", "برای شروع صفحه اضافه کنید")
                        !ready -> tr("Install the reader first", "ابتدا خوانشگر را نصب کنید")
                        pageCount == 1 -> tr("Read 1 page", "خواندن ۱ صفحه")
                        else -> tr("Read $pageCount pages", "خواندن $pageCount صفحه")
                    },
                )
            }
            if (adding) {
                Spacer(Modifier.height(8.dp))
                ThinProgress(null)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = tr("Reading page thumbnails…", "در حال ساخت پیش‌نمایش صفحه‌ها…"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val MAX_IMAGES = 48
