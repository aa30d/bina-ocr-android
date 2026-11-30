package ir.bina.ocr.ocr

import android.content.Context
import ir.bina.ocr.data.ModelStore
import ir.bina.ocr.model.OcrOptions
import ir.bina.ocr.model.PageItem
import ir.bina.ocr.model.PageResult
import ir.bina.ocr.model.ProcessingState
import ir.bina.ocr.model.ReaderRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Orchestrates a whole run: pages in, page texts out. Readers are opened lazily
 * per role and closed at the end of the run.
 */
class OcrEngine(
    private val context: Context,
    private val models: ModelStore,
) {

    suspend fun recognize(
        pages: List<PageItem>,
        options: OcrOptions,
        onProgress: (ProcessingState) -> Unit,
        isActive: () -> Boolean,
    ): List<PageResult> = withContext(Dispatchers.Default) {
        val alphabet = Vocabulary.load(models.vocabFile)
        val loader = PageLoader(context)
        val recognizers = HashMap<ReaderRole, BinaRecognizer>()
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
                    val recognizer = recognizers.getOrPut(role) {
                        BinaRecognizer(models.readerFile(role), alphabet, options.threads)
                    }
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
                    val processor = PageProcessor(options, recognizer)
                    val processed = processor.process(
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
                    results.add(
                        PageResult(
                            label = item.label,
                            text = processed.text,
                            lineCount = processed.lineCount,
                            confidence = processed.confidence,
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
            recognizers.values.forEach { runCatching { it.close() } }
            recognizers.clear()
        }
        results
    }
}
