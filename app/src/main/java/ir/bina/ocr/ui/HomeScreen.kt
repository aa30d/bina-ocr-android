package ir.bina.ocr.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import ir.bina.ocr.model.ArtifactState
import ir.bina.ocr.model.ArtifactStateKind
import ir.bina.ocr.model.PageItem
import ir.bina.ocr.model.ReaderRole
import ir.bina.ocr.model.Screen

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

    val vocabReady = artifacts[MainViewModel.VOCAB_KEY]?.kind == ArtifactStateKind.INSTALLED
    val anyReaderReady = ReaderRole.entries.any { artifacts[it.key]?.kind == ArtifactStateKind.INSTALLED }
    val setupReady = vocabReady && anyReaderReady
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
            if (!setupReady) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SetupCard(
                        artifacts = artifacts,
                        onInstall = { vm.downloadDefaultSetup() },
                        onChooseReaders = { vm.navigate(Screen.Settings) },
                    )
                }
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
            ready = setupReady,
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
            Text(text = "Bina OCR", style = MaterialTheme.typography.headlineMedium)
            Text(
                text = "Rizeh 0.4 · INT4 · fully on device",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Rounded.Settings, contentDescription = "Settings")
        }
    }
}

@Composable
private fun SetupCard(
    artifacts: Map<String, ArtifactState>,
    onInstall: () -> Unit,
    onChooseReaders: () -> Unit,
) {
    val vocab = artifacts[MainViewModel.VOCAB_KEY]
    val body = artifacts[ReaderRole.BODY.key]
    val downloading = vocab?.kind == ArtifactStateKind.DOWNLOADING || body?.kind == ArtifactStateKind.DOWNLOADING
    val progressValues = listOfNotNull(vocab?.progress, body?.progress)
    val progress = if (downloading && progressValues.isNotEmpty()) progressValues.sum() / progressValues.size else null

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = if (downloading) "Preparing the reader" else "Set up the reader",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Download the INT4 reader and vocabulary once (about 21 MB). " +
                    "Recognition then runs entirely on this phone, offline.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (downloading) {
                Spacer(Modifier.height(14.dp))
                ThinProgress(progress)
                if (progress != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            } else {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onInstall, shape = CircleShape) {
                        Text("Install reader")
                    }
                    TextButton(onClick = onChooseReaders) {
                        Text("Choose readers", color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
        }
    }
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
                    text = "Last result",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = "Continue where you left off",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            TextButton(onClick = onDiscard) {
                Text("Discard", color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Button(onClick = onOpen, shape = CircleShape) {
                Text("Open")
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
                text = "Start a document",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Pick several images at once, or add a PDF and every page is rendered and read in order. " +
                    "Edit the text afterwards, then save or share it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onImages, shape = CircleShape) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Images")
                }
                OutlinedButton(onClick = onPdf, shape = CircleShape) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("PDF")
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
                    Icon(Icons.Rounded.Close, contentDescription = "Remove page", modifier = Modifier.size(16.dp))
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
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(14.dp))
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
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(14.dp))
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
                Icon(Icons.Rounded.Add, contentDescription = "Add pages")
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Add pages",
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
                    Text("Images")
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
                    Text("PDF")
                }
                if (pageCount > 0) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Clear pages")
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
                        pageCount == 0 -> "Add pages to begin"
                        !ready -> "Install the reader first"
                        pageCount == 1 -> "Read 1 page"
                        else -> "Read $pageCount pages"
                    },
                )
            }
            if (adding) {
                Spacer(Modifier.height(8.dp))
                ThinProgress(null)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Reading page thumbnails…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val MAX_IMAGES = 48
