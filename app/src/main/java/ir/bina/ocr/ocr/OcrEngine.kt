package ir.bina.ocr.ocr

import android.content.Context
import ir.bina.ocr.data.ModelAssets
import ir.bina.ocr.data.ModelStore
import ir.bina.ocr.model.ModelFamily
import ir.bina.ocr.model.OcrOptions
import ir.bina.ocr.model.PageItem
import ir.bina.ocr.model.PageResult
import ir.bina.ocr.model.ProcessingState
import ir.bina.ocr.model.ReaderRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Orchestrates a whole run: pages in, page texts out.
 *
 * Two backends live behind the same loop: Rizeh (LiteRT line readers, opened per
 * role) and Microscopy (ONNX detectors + reader). Both are opened lazily on the
 * first page that needs them and closed when the run ends.
 */
class OcrEngine(
    private val context: Context,
    private val models: ModelStore,
) {

    private data class PageOutcome(
        val text: String,
        val lineCount: Int,
        val confidence: Float,
    )

    suspend fun recognize(
        pages: List<PageItem>,
        options: OcrOptions,
        onProgress: (ProcessingState) -> Unit,
        isActive: () -> Boolean,
    ): List<PageResult> = withContext(Dispatchers.Default) {
        val alphabet = Vocabulary.load(models.vocabFile)
        val loader = PageLoader(context)
        val rizehReaders = HashMap<ReaderRole, BinaRecognizer>()
        var microReader: MicroscopyReader? = null
        var microDetectors: List<MicroscopyDetector> = emptyList()
        val results = ArrayList<PageResult>(pages.size)
        val runStarted = System.currentTimeMillis()
        try {
            pages.forEachIndexed { index, item ->
                if (!isActive()) throw CancellationException("Cancelled")
                val role = options.role.resolve(item)
                onProgress(
                    ProcessingState(
                        pageIndex = index,
                        pageCount = pages.size,
                        pageLabel = item.label,
                        linesDone = 0,
                        linesTotal = 0,
                        stage = "Opening page",
                        startedAtMillis = runStarted,
                    ),
                )

                val pageStarted = System.currentTimeMillis()
                val bitmap = withContext(Dispatchers.IO) {
                    loader.loadPage(item, options.pageScale.maxSide)
                }
                if (bitmap == null) {
                    results.add(
                        PageResult(
                            label = item.label,
                            text = "",
                            lineCount = 0,
                            confidence = 0f,
                            millis = System.currentTimeMillis() - pageStarted,
                            error = "This page could not be opened",
                        ),
                    )
                    return@forEachIndexed
                }

                try {
                    val gray = GrayImage.fromBitmap(bitmap, options.pageScale.maxSide)
                    onProgress(
                        ProcessingState(
                            pageIndex = index,
                            pageCount = pages.size,
                            pageLabel = item.label,
                            linesDone = 0,
                            linesTotal = 0,
                            stage = "Finding text lines",
                            startedAtMillis = runStarted,
                        ),
                    )

                    val outcome = when (options.family) {
                        ModelFamily.RIZEH -> {
                            val recognizer = rizehReaders.getOrPut(role) {
                                BinaRecognizer(models.readerFile(role), alphabet, options.threads)
                            }
                            val processed = PageProcessor(options, recognizer).process(
                                source = gray,
                                onLine = { done, total ->
                                    onProgress(
                                        ProcessingState(
                                            pageIndex = index,
                                            pageCount = pages.size,
                                            pageLabel = item.label,
                                            linesDone = done,
                                            linesTotal = total,
                                            stage = "Reading lines",
                                            startedAtMillis = runStarted,
                                        ),
                                    )
                                },
                                isActive = isActive,
                            )
                            PageOutcome(processed.text, processed.lineCount, processed.confidence)
                        }

                        ModelFamily.MICROSCOPY -> {
                            val reader = microReader ?: MicroscopyReader(
                                modelFile = models.file(ModelAssets.microReader(options.precision)),
                                alphabet = alphabet,
                                threads = options.threads,
                            ).also { microReader = it }
                            if (microDetectors.isEmpty()) {
                                microDetectors = MicroscopyDetector.create(
                                    choice = options.detector,
                                    main = models.file(ModelAssets.microDetMain),
                                    printed = models.file(ModelAssets.microDetPrint),
                                    threads = options.threads,
                                )
                            }
                            val processed = MicroscopyProcessor(options, reader, microDetectors).process(
                                bitmap = bitmap,
                                gray = gray,
                                onLine = { done, total ->
                                    onProgress(
                                        ProcessingState(
                                            pageIndex = index,
                                            pageCount = pages.size,
                                            pageLabel = item.label,
                                            linesDone = done,
                                            linesTotal = total,
                                            stage = "Reading lines",
                                            startedAtMillis = runStarted,
                                        ),
                                    )
                                },
                                isActive = isActive,
                            )
                            PageOutcome(processed.text, processed.lineCount, processed.confidence)
                        }
                    }

                    results.add(
                        PageResult(
                            label = item.label,
                            text = outcome.text,
                            lineCount = outcome.lineCount,
                            confidence = outcome.confidence,
                            millis = System.currentTimeMillis() - pageStarted,
                        ),
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    results.add(
                        PageResult(
                            label = item.label,
                            text = "",
                            lineCount = 0,
                            confidence = 0f,
                            millis = System.currentTimeMillis() - pageStarted,
                            error = error.message ?: error.javaClass.simpleName,
                        ),
                    )
                } finally {
                    runCatching { bitmap.recycle() }
                }
            }
        } finally {
            rizehReaders.values.forEach { runCatching { it.close() } }
            rizehReaders.clear()
            microDetectors.forEach { runCatching { it.close() } }
            microDetectors = emptyList()
            runCatching { microReader?.close() }
            microReader = null
        }
        results
    }
}
