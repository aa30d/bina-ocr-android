package ir.bina.ocr

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.bina.ocr.data.ModelStore
import ir.bina.ocr.data.SettingsStore
import ir.bina.ocr.model.ArtifactState
import ir.bina.ocr.model.ArtifactStateKind
import ir.bina.ocr.model.DocumentBuilder
import ir.bina.ocr.model.OcrOptions
import ir.bina.ocr.model.PageItem
import ir.bina.ocr.model.PageResult
import ir.bina.ocr.model.ProcessingState
import ir.bina.ocr.model.ReaderRole
import ir.bina.ocr.model.Screen
import ir.bina.ocr.ocr.OcrEngine
import ir.bina.ocr.ocr.PageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore(application)
    private val models = ModelStore(application)
    private val loader = PageLoader(application)
    private val downloadMutex = Mutex()

    var screen by mutableStateOf(Screen.Home)
        private set
    var pages by mutableStateOf<List<PageItem>>(emptyList())
        private set
    var options by mutableStateOf(settingsStore.load())
        private set
    var results by mutableStateOf<List<PageResult>>(emptyList())
        private set
    var documentText by mutableStateOf("")
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var addingPages by mutableStateOf(false)
        private set
    var draftAvailable by mutableStateOf(false)
        private set
    var busyLabel by mutableStateOf<String?>(null)
        private set

    val artifacts = MutableStateFlow<Map<String, ArtifactState>>(emptyMap())
    val processing = MutableStateFlow<ProcessingState?>(null)

    private var ocrJob: Job? = null
    private var draftJob: Job? = null
    private var pageIdCounter = 0L
    private val idLock = Any()

    /** Bumped on every start/cancel so a stale run can never touch the UI. */
    private var runToken = 0

    init {
        refreshModels()
        draftAvailable = settingsStore.draftModifiedAt() > 0L
    }

    // ---------------------------------------------------------------- navigation

    fun navigate(target: Screen) {
        screen = target
    }

    fun back() {
        when (screen) {
            Screen.Processing -> cancelOcr()
            Screen.Editor -> {
                persistDraft(documentText)
                screen = Screen.Home
            }
            Screen.Settings -> screen = Screen.Home
            Screen.Home -> Unit
        }
    }

    fun clearMessage() {
        message = null
    }

    // -------------------------------------------------------------------- pages

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            addingPages = true
            val additions = try {
                withContext(Dispatchers.IO) { uris.mapNotNull { uri -> createImagePage(uri) } }
            } finally {
                addingPages = false
            }
            pages = pages + additions
            message = if (additions.isEmpty()) {
                "No image could be opened"
            } else {
                "Added ${additions.size} image(s)"
            }
        }
    }

    fun addPdfs(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            addingPages = true
            val additions = ArrayList<PageItem>()
            var truncated = 0
            try {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    uris.forEach { uri ->
                        runCatching {
                            resolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            )
                        }
                        val name = loader.displayName(uri)
                        val pageCount = loader.pdfPageCount(uri)
                        if (pageCount <= 0) return@forEach
                        val limit = minOf(pageCount, MAX_PDF_PAGES)
                        if (pageCount > limit) truncated++
                        for (pageIndex in 0 until limit) {
                            val thumbnail = loader.renderPdfPage(uri, pageIndex, THUMBNAIL_SIZE)
                            additions.add(
                                PageItem(
                                    id = nextPageId(),
                                    uri = uri,
                                    isPdf = true,
                                    pdfPageIndex = pageIndex,
                                    label = "$name · p.${pageIndex + 1}",
                                    sourceName = name,
                                    thumbnail = thumbnail,
                                ),
                            )
                        }
                    }
                }
            } finally {
                addingPages = false
            }
            pages = pages + additions
            message = when {
                additions.isEmpty() -> "No PDF pages could be opened"
                truncated > 0 -> "Added ${additions.size} pages (first $MAX_PDF_PAGES per PDF)"
                else -> "Added ${additions.size} PDF page(s)"
            }
        }
    }

    fun removePage(id: Long) {
        pages = pages.filterNot { it.id == id }
    }

    fun movePage(id: Long, delta: Int) {
        val index = pages.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = index + delta
        if (target !in pages.indices) return
        val list = pages.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        pages = list
    }

    fun clearPages() {
        pages = emptyList()
    }

    private fun nextPageId(): Long = synchronized(idLock) { pageIdCounter++ }

    private fun createImagePage(uri: Uri): PageItem? = runCatching {
        val name = loader.displayName(uri)
        val thumbnail = loader.loadImage(uri, THUMBNAIL_SIZE)
        PageItem(
            id = nextPageId(),
            uri = uri,
            isPdf = false,
            pdfPageIndex = 0,
            label = name,
            sourceName = name,
            thumbnail = thumbnail,
        )
    }.getOrNull()

    // ------------------------------------------------------------------ options

    fun updateOptions(transform: (OcrOptions) -> OcrOptions) {
        val updated = transform(options)
        options = updated
        settingsStore.save(updated)
    }

    fun resetSeparator() {
        updateOptions { it.copy(separatorTemplate = ir.bina.ocr.model.DEFAULT_PAGE_SEPARATOR) }
    }

    // ------------------------------------------------------------------- models

    fun refreshModels() {
        val current = artifacts.value
        val updated = HashMap<String, ArtifactState>(current)
        val vocabState = if (models.isVocabInstalled()) {
            ArtifactState(ArtifactStateKind.INSTALLED, ModelStore.VOCAB_BYTES, ModelStore.VOCAB_BYTES)
        } else {
            ArtifactState(ArtifactStateKind.ABSENT, 0L, ModelStore.VOCAB_BYTES)
        }
        if (current[VOCAB_KEY]?.kind != ArtifactStateKind.DOWNLOADING) updated[VOCAB_KEY] = vocabState
        ReaderRole.entries.forEach { role ->
            if (current[role.key]?.kind == ArtifactStateKind.DOWNLOADING) return@forEach
            updated[role.key] = if (models.isInstalled(role)) {
                ArtifactState(ArtifactStateKind.INSTALLED, ModelStore.READER_BYTES, ModelStore.READER_BYTES)
            } else {
                ArtifactState(ArtifactStateKind.ABSENT, 0L, ModelStore.READER_BYTES)
            }
        }
        artifacts.value = updated
    }

    fun isVocabInstalled(): Boolean = models.isVocabInstalled()

    fun isReaderInstalled(role: ReaderRole): Boolean = models.isInstalled(role)

    fun installedBytes(): Long = models.installedBytes()

    fun downloadVocab() {
        viewModelScope.launch { downloadMutex.withLock { downloadVocabLocked() } }
    }

    fun downloadReader(role: ReaderRole) {
        viewModelScope.launch { downloadMutex.withLock { downloadReaderLocked(role) } }
    }

    /** Vocabulary plus the default body reader: enough to start reading. */
    fun downloadDefaultSetup() {
        viewModelScope.launch {
            downloadMutex.withLock {
                if (!models.isVocabInstalled() && !downloadVocabLocked()) return@withLock
                if (!models.isInstalled(ReaderRole.BODY) && !downloadReaderLocked(ReaderRole.BODY)) return@withLock
                message = "Reader ready"
            }
        }
    }

    fun downloadAll() {
        viewModelScope.launch {
            downloadMutex.withLock {
                if (!models.isVocabInstalled()) {
                    if (!downloadVocabLocked()) return@withLock
                }
                for (role in ReaderRole.entries) {
                    if (models.isInstalled(role)) continue
                    if (!downloadReaderLocked(role)) return@withLock
                }
                message = soFar()
            }
        }
    }

    fun deleteReader(role: ReaderRole) {
        models.deleteReader(role)
        refreshModels()
        message = "${role.title} reader removed"
    }

    fun deleteVocab() {
        models.deleteVocab()
        refreshModels()
        message = "Vocabulary removed"
    }

    fun importReader(role: ReaderRole, uri: Uri) {
        viewModelScope.launch {
            busyLabel = "Importing ${role.title} reader"
            val result = withContext(Dispatchers.IO) { models.importReader(role, uri) }
            busyLabel = null
            if (result.isSuccess) {
                refreshModels()
                message = "${role.title} reader imported"
            } else {
                message = result.exceptionOrNull()?.message ?: "Import failed"
            }
        }
    }

    fun importVocab(uri: Uri) {
        viewModelScope.launch {
            busyLabel = "Importing vocabulary"
            val result = withContext(Dispatchers.IO) { models.importVocab(uri) }
            busyLabel = null
            if (result.isSuccess) {
                refreshModels()
                message = "Vocabulary imported"
            } else {
                message = result.exceptionOrNull()?.message ?: "Import failed"
            }
        }
    }

    private suspend fun downloadVocabLocked(): Boolean {
        setArtifact(
            VOCAB_KEY,
            ArtifactState(ArtifactStateKind.DOWNLOADING, 0L, ModelStore.VOCAB_BYTES),
        )
        val result = models.downloadVocab(
            onProgress = { done, total ->
                setArtifact(
                    VOCAB_KEY,
                    ArtifactState(ArtifactStateKind.DOWNLOADING, done, if (total > 0) total else ModelStore.VOCAB_BYTES),
                )
            },
            onStage = { stage ->
                setArtifact(
                    VOCAB_KEY,
                    ArtifactState(
                        ArtifactStateKind.DOWNLOADING,
                        ModelStore.VOCAB_BYTES,
                        ModelStore.VOCAB_BYTES,
                        stage,
                    ),
                )
            },
        )
        if (result.isSuccess) {
            setArtifact(VOCAB_KEY, ArtifactState(ArtifactStateKind.INSTALLED, ModelStore.VOCAB_BYTES, ModelStore.VOCAB_BYTES))
            message = "Vocabulary installed"
            return true
        }
        setArtifact(VOCAB_KEY, ArtifactState(ArtifactStateKind.FAILED, message = result.exceptionOrNull()?.message))
        message = result.exceptionOrNull()?.message ?: "Vocabulary download failed"
        return false
    }

    private suspend fun downloadReaderLocked(role: ReaderRole): Boolean {
        setArtifact(
            role.key,
            ArtifactState(ArtifactStateKind.DOWNLOADING, 0L, ModelStore.READER_BYTES),
        )
        val result = models.downloadReader(
            role = role,
            onProgress = { done, total ->
                setArtifact(
                    role.key,
                    ArtifactState(ArtifactStateKind.DOWNLOADING, done, if (total > 0) total else ModelStore.READER_BYTES),
                )
            },
            onStage = { stage ->
                setArtifact(
                    role.key,
                    ArtifactState(ArtifactStateKind.DOWNLOADING, ModelStore.READER_BYTES, ModelStore.READER_BYTES, stage),
                )
            },
        )
        if (result.isSuccess) {
            setArtifact(role.key, ArtifactState(ArtifactStateKind.INSTALLED, ModelStore.READER_BYTES, ModelStore.READER_BYTES))
            message = "${role.title} reader installed"
            return true
        }
        setArtifact(role.key, ArtifactState(ArtifactStateKind.FAILED, message = result.exceptionOrNull()?.message))
        message = result.exceptionOrNull()?.message ?: "Download failed"
        return false
    }

    private fun setArtifact(key: String, state: ArtifactState) {
        artifacts.update { it + (key to state) }
    }

    private fun soFar(): String {
        val installed = ReaderRole.entries.count { models.isInstalled(it) }
        return "Readers ready: $installed/5"
    }

    // ---------------------------------------------------------------------- OCR

    fun startOcr() {
        if (ocrJob != null) return
        if (pages.isEmpty()) {
            message = "Add at least one image or PDF page first"
            return
        }
        if (!models.isVocabInstalled()) {
            message = "Install the vocabulary from Reader setup first"
            navigate(Screen.Settings)
            return
        }
        val needed = pages.map { options.role.resolve(it) }.toSet()
        val missing = needed.filterNot { models.isInstalled(it) }
        if (missing.isNotEmpty()) {
            message = "Download the ${missing.first().title} reader first"
            navigate(Screen.Settings)
            return
        }

        navigate(Screen.Processing)
        val token = ++runToken
        ocrJob = viewModelScope.launch {
            try {
                val engine = OcrEngine(getApplication(), models)
                val pageResults = engine.recognize(
                    pages = pages.toList(),
                    options = options,
                    onProgress = { state -> if (token == runToken) processing.value = state },
                    isActive = { isActive && token == runToken },
                )
                if (token != runToken) return@launch
                results = pageResults
                documentText = DocumentBuilder.build(pageResults, options)
                processing.value = null
                persistDraft(documentText)
                navigate(Screen.Editor)
                val failed = pageResults.count { it.error != null }
                if (failed > 0) message = "$failed page(s) could not be read"
            } catch (cancelled: CancellationException) {
                if (token == runToken) {
                    processing.value = null
                    if (screen == Screen.Processing) navigate(Screen.Home)
                }
            } catch (error: Throwable) {
                if (token == runToken) {
                    processing.value = null
                    if (screen == Screen.Processing) navigate(Screen.Home)
                    message = error.message ?: "Recognition failed"
                }
            } finally {
                if (token == runToken) ocrJob = null
            }
        }
    }

    fun cancelOcr() {
        runToken++
        ocrJob?.cancel()
        ocrJob = null
        processing.value = null
        if (screen == Screen.Processing) navigate(Screen.Home)
    }

    // --------------------------------------------------------------- document IO

    fun updateDocument(text: String) {
        documentText = text
        draftJob?.cancel()
        draftJob = viewModelScope.launch {
            delay(1200)
            withContext(Dispatchers.IO) { settingsStore.saveDraft(text) }
            draftAvailable = text.isNotBlank()
        }
    }

    fun persistDraft(text: String = documentText) {
        if (text.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { settingsStore.saveDraft(text) }
            draftAvailable = true
        }
    }

    fun openDraft() {
        viewModelScope.launch {
            val draft = withContext(Dispatchers.IO) { settingsStore.readDraft() }
            if (draft.isNullOrBlank()) {
                draftAvailable = false
                message = "No saved draft"
                return@launch
            }
            documentText = draft
            results = emptyList()
            navigate(Screen.Editor)
        }
    }

    fun discardDraft() {
        settingsStore.clearDraft()
        draftAvailable = false
        message = "Draft deleted"
    }

    fun rebuildDocument() {
        if (results.isEmpty()) return
        documentText = DocumentBuilder.build(results, options)
        persistDraft(documentText)
    }

    fun report(message: String) {
        this.message = message
    }

    companion object {
        const val VOCAB_KEY = "vocab"
        const val MAX_PDF_PAGES = 200
        const val THUMBNAIL_SIZE = 200
    }
}
