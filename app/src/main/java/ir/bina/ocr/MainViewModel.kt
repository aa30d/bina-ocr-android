package ir.bina.ocr

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.bina.ocr.data.AppearanceStore
import ir.bina.ocr.data.ModelAsset
import ir.bina.ocr.data.ModelAssets
import ir.bina.ocr.data.ModelStore
import ir.bina.ocr.data.SettingsStore
import ir.bina.ocr.model.ArtifactState
import ir.bina.ocr.model.ArtifactStateKind
import ir.bina.ocr.model.DocumentBuilder
import ir.bina.ocr.model.ModelFamily
import ir.bina.ocr.model.OcrOptions
import ir.bina.ocr.model.PageItem
import ir.bina.ocr.model.PageResult
import ir.bina.ocr.model.ProcessingState
import ir.bina.ocr.model.ReaderRole
import ir.bina.ocr.model.Screen
import ir.bina.ocr.ocr.OcrEngine
import ir.bina.ocr.ocr.PageLoader
import ir.bina.ocr.ui.AppLanguage
import ir.bina.ocr.ui.pick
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
    private val appearanceStore = AppearanceStore(application)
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

    var language by mutableStateOf(appearanceStore.language())
        private set
    var dynamicColors by mutableStateOf(appearanceStore.dynamicColors())
        private set

    /** True when the UI should be Persian and right-to-left. */
    val persianActive: Boolean
        get() = language.isPersian()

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

    private fun t(english: String, persian: String): String = pick(persianActive, english, persian)

    // ------------------------------------------------------------------ language

    fun applyLanguage(value: AppLanguage) {
        language = value
        appearanceStore.setLanguage(value)
    }

    fun applyDynamicColors(enabled: Boolean) {
        dynamicColors = enabled
        appearanceStore.setDynamicColors(enabled)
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
                t("No image could be opened", "هیچ تصویری باز نشد")
            } else {
                t("Added ${additions.size} image(s)", "${additions.size} تصویر افزوده شد")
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
                additions.isEmpty() -> t("No PDF pages could be opened", "هیچ صفحه‌ای از پی‌دی‌اف باز نشد")
                truncated > 0 -> t(
                    "Added ${additions.size} pages (first $MAX_PDF_PAGES per PDF)",
                    "${additions.size} صفحه افزوده شد (حداکثر $MAX_PDF_PAGES صفحه از هر پی‌دی‌اف)",
                )
                else -> t("Added ${additions.size} PDF page(s)", "${additions.size} صفحه پی‌دی‌اف افزوده شد")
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
        ModelAssets.all.forEach { asset ->
            if (current[asset.key]?.kind == ArtifactStateKind.DOWNLOADING) return@forEach
            updated[asset.key] = if (models.isInstalled(asset)) {
                ArtifactState(ArtifactStateKind.INSTALLED, asset.bytes, asset.bytes)
            } else {
                ArtifactState(ArtifactStateKind.ABSENT, 0L, asset.bytes)
            }
        }
        artifacts.value = updated
    }

    /** Everything a run with the current options needs, vocabulary included. */
    fun requiredAssets(): List<ModelAsset> {
        val readers = when (options.family) {
            ModelFamily.RIZEH -> if (pages.isEmpty()) {
                listOf(ModelAssets.rizeh(ReaderRole.BODY))
            } else {
                pages.map { ModelAssets.rizeh(options.role.resolve(it)) }.distinct()
            }
            ModelFamily.MICROSCOPY ->
                listOf(ModelAssets.microReader(options.precision)) + ModelAssets.microDetectors(options.detector)
        }
        return listOf(ModelAssets.vocab) + readers
    }

    fun missingAssets(): List<ModelAsset> = requiredAssets().filterNot { models.isInstalled(it) }

    fun isVocabInstalled(): Boolean = models.isVocabInstalled()

    fun installedBytes(): Long = models.installedBytes()

    fun downloadAsset(asset: ModelAsset) {
        viewModelScope.launch { downloadMutex.withLock { downloadAssetLocked(asset) } }
    }

    /** Vocabulary plus whatever the chosen family needs to run. */
    fun installFamily(family: ModelFamily) {
        viewModelScope.launch {
            downloadMutex.withLock {
                for (asset in ModelAssets.setup(family, options.precision)) {
                    if (models.isInstalled(asset)) continue
                    if (!downloadAssetLocked(asset)) return@withLock
                }
                message = t("${family.label} is ready", "${family.labelFa} آماده است")
            }
        }
    }

    fun downloadAll() {
        viewModelScope.launch {
            downloadMutex.withLock {
                for (asset in ModelAssets.all) {
                    if (models.isInstalled(asset)) continue
                    if (!downloadAssetLocked(asset)) return@withLock
                }
                message = t("All models are installed", "همه مدل‌ها نصب شدند")
            }
        }
    }

    fun deleteAsset(asset: ModelAsset) {
        models.delete(asset)
        refreshModels()
        message = t("${asset.title} removed", "${asset.titleFa} حذف شد")
    }

    private fun setArtifact(key: String, state: ArtifactState) {
        artifacts.update { it + (key to state) }
    }

    private suspend fun downloadAssetLocked(asset: ModelAsset): Boolean {
        setArtifact(asset.key, ArtifactState(ArtifactStateKind.DOWNLOADING, 0L, asset.bytes))
        val result = models.download(
            asset = asset,
            onProgress = { done, total ->
                setArtifact(
                    asset.key,
                    ArtifactState(ArtifactStateKind.DOWNLOADING, done, if (total > 0) total else asset.bytes),
                )
            },
            onStage = { stage ->
                setArtifact(
                    asset.key,
                    ArtifactState(ArtifactStateKind.DOWNLOADING, asset.bytes, asset.bytes, stage),
                )
            },
        )
        if (result.isSuccess) {
            setArtifact(asset.key, ArtifactState(ArtifactStateKind.INSTALLED, asset.bytes, asset.bytes))
            message = t("${asset.title} installed", "${asset.titleFa} نصب شد")
            return true
        }
        setArtifact(asset.key, ArtifactState(ArtifactStateKind.FAILED, message = result.exceptionOrNull()?.message))
        message = result.exceptionOrNull()?.message ?: t("Download failed", "دانلود ناموفق بود")
        return false
    }

    /**
     * "Load model from storage": every picked file is hashed and matched against
     * the catalogue, so `.tflite` readers, ONNX models and `vocab.json` all land
     * in the right slot without the user choosing one.
     */
    fun loadModelsFromStorage(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            busyLabel = t("Reading model files", "خواندن فایل‌های مدل")
            var installed = 0
            var skipped = 0
            var lastTitle: String? = null
            for (uri in uris) {
                val name = loader.displayName(uri)
                val result = models.importModel(uri, name)
                if (result.isSuccess) {
                    installed++
                    lastTitle = result.getOrNull()?.asset?.let { a -> pick(persianActive, a.title, a.titleFa) }
                } else {
                    skipped++
                }
            }
            busyLabel = null
            refreshModels()
            message = when {
                installed == 0 -> t(
                    "That file is not a Bina model",
                    "این فایل مدل بینا نیست",
                )
                skipped == 0 && installed == 1 -> t(
                    "$lastTitle installed from storage",
                    "$lastTitle از حافظه نصب شد",
                )
                skipped == 0 -> t("$installed model files installed", "$installed فایل مدل نصب شد")
                else -> t(
                    "$installed installed, $skipped skipped",
                    "$installed نصب شد، $skipped رد شد",
                )
            }
        }
    }

    // ---------------------------------------------------------------------- OCR

    fun startOcr() {
        if (ocrJob != null) return
        if (pages.isEmpty()) {
            message = t("Add at least one image or PDF page first", "ابتدا یک تصویر یا صفحه پی‌دی‌اف اضافه کنید")
            return
        }
        if (!models.isVocabInstalled()) {
            message = t("Install the vocabulary first", "ابتدا واژگان را نصب کنید")
            navigate(Screen.Settings)
            return
        }
        val missing = missingAssets()
        if (missing.isNotEmpty()) {
            val title = pick(persianActive, missing.first().title, missing.first().titleFa)
            message = t("$title is not installed yet", "$title هنوز نصب نشده است")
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
                if (failed > 0) {
                    message = t("$failed page(s) could not be read", "$failed صفحه خوانده نشد")
                }
            } catch (cancelled: CancellationException) {
                if (token == runToken) {
                    processing.value = null
                    if (screen == Screen.Processing) navigate(Screen.Home)
                }
            } catch (error: Throwable) {
                if (token == runToken) {
                    processing.value = null
                    if (screen == Screen.Processing) navigate(Screen.Home)
                    message = error.message ?: t("Recognition failed", "خواندن متن ناموفق بود")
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
                message = t("No saved draft", "پیش‌نویسی ذخیره نشده است")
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
        message = t("Draft deleted", "پیش‌نویس حذف شد")
    }

    fun rebuildDocument() {
        if (results.isEmpty()) return
        documentText = DocumentBuilder.build(results, options)
        persistDraft(documentText)
    }

    fun report(text: String) {
        message = text
    }

    companion object {
        const val VOCAB_KEY = ModelAssets.VOCAB_KEY
        const val MAX_PDF_PAGES = 200
        const val THUMBNAIL_SIZE = 200
    }
}
