package ir.bina.ocr.model

import android.graphics.Bitmap
import android.net.Uri

/** Top level destinations of the single-activity app. */
enum class Screen { Home, Processing, Editor, Settings }

/**
 * The five CTC readers published in Reza2kn/Bina-0.4-Rizeh-LiteRT-INT4.
 * Sizes and SHA-256 digests come from the repository's `?blobs=true` metadata,
 * so a downloaded artifact can be verified byte for byte.
 */
enum class ReaderRole(
    val key: String,
    val title: String,
    val titleFa: String,
    val blurb: String,
    val blurbFa: String,
    val sha256: String,
) {
    BODY(
        key = "body",
        title = "Body / general",
        titleFa = "متن عمومی",
        blurb = "Handwriting, mixed pages, newspapers. The all-round default.",
        blurbFa = "دست‌نویس، صفحه‌های ترکیبی و روزنامه. گزینه پیش‌فرض.",
        sha256 = "1228832b077ff44b4b79dbac09ef6ca40ae4caf53e0dde13e61d49be5ba19824",
    ),
    PRINTED(
        key = "printed",
        title = "Printed text",
        titleFa = "متن چاپی",
        blurb = "Clean printed pages and PDF renders.",
        blurbFa = "صفحه‌های چاپی تمیز و خروجی پی‌دی‌اف.",
        sha256 = "89275286e73e2f2bd299caf0a9d4323c8ec00a4cb6817ad1ff132dc9219456f9",
    ),
    SHORT_LABELS(
        key = "short_labels",
        title = "Short labels & forms",
        titleFa = "برچسب‌های کوتاه",
        blurb = "Form fields, captions, single-word labels.",
        blurbFa = "فیلدهای فرم، زیرنویس‌ها و برچسب‌های تک‌واژه‌ای.",
        sha256 = "3e946ddfd8108019e56bee58462073b9f8daa038ad5cc6bda569bef95477639f",
    ),
    NUMERIC_MATH(
        key = "numeric_math",
        title = "Numeric & math",
        titleFa = "عددی و ریاضی",
        blurb = "Tables of numbers, equations, financial columns.",
        blurbFa = "جدول‌های عددی، معادله‌ها و ستون‌های مالی.",
        sha256 = "e0908804c688599e5c42144cf83ba436e8a5fd33e2531b8f3946fc596b8fce17",
    ),
    DEGRADED(
        key = "degraded",
        title = "Degraded scans",
        titleFa = "اسکن کم‌کیفیت",
        blurb = "Faded photocopies, faxes, low-contrast captures.",
        blurbFa = "فتوکپی‌های محو، فکس و تصویرهای کم‌کنتراست.",
        sha256 = "8201f9eb76f82ec573b7109bf19a3b02718b11d89891adb76c4dd09cff4fa0bb",
    ),
}

/** Reader selection exposed in the UI. */
enum class RoleChoice(val label: String, val labelFa: String) {
    AUTO("Auto", "خودکار"),
    BODY("Body", "متن"),
    PRINTED("Printed", "چاپی"),
    SHORT_LABELS("Short labels", "برچسب"),
    NUMERIC_MATH("Numeric", "عددی"),
    DEGRADED("Degraded", "کم‌کیفیت"),
    ;

    fun resolve(item: PageItem): ReaderRole = when (this) {
        AUTO -> if (item.isPdf) ReaderRole.PRINTED else ReaderRole.BODY
        BODY -> ReaderRole.BODY
        PRINTED -> ReaderRole.PRINTED
        SHORT_LABELS -> ReaderRole.SHORT_LABELS
        NUMERIC_MATH -> ReaderRole.NUMERIC_MATH
        DEGRADED -> ReaderRole.DEGRADED
    }
}

/**
 * Which Bina 0.4 release reads the pages.
 *
 * Rizeh is a line reader only: this app finds the lines itself and sends each
 * crop to one of five specialised LiteRT readers.
 *
 * Microscopy is a whole-page OCR on ONNX Runtime: two line detectors plus one
 * CTC reader, so it copes with mixed layouts and tables that defeat a plain
 * projection profile.
 */
enum class ModelFamily(val label: String, val labelFa: String, val blurb: String, val blurbFa: String) {
    RIZEH(
        label = "Rizeh",
        labelFa = "ریزه",
        blurb = "Five LiteRT line readers. Fast and light, best on clean pages.",
        blurbFa = "پنج خوانشگر خط LiteRT. سریع و سبک، مناسب صفحه‌های تمیز.",
    ),
    MICROSCOPY(
        label = "Microscopy",
        labelFa = "میکروسکوپی",
        blurb = "ONNX detector + reader. Slower, but handles mixed layouts and tables.",
        blurbFa = "آشکارساز و خوانشگر ONNX. کندتر، اما از چیدمان‌های ترکیبی و جدول‌ها بهتر می‌خواند.",
    ),
}

/** Which detector branch Microscopy uses. */
enum class DetectorChoice(val label: String, val labelFa: String) {
    AUTO("Auto", "خودکار"),
    MAIN("Handwriting", "دست‌نویس"),
    PRINT("Printed", "چاپی"),
}

/** Microscopy ships a full-precision reader and an int8 one. */
enum class ReaderPrecision(val label: String, val labelFa: String) {
    FP32("Full precision", "کامل"),
    INT8("int8", "int8"),
}

enum class ThresholdMode(val label: String, val labelFa: String) {
    SAUVOLA("Local", "محلی"),
    OTSU("Global", "سراسری"),
}

/** Page-size presets for preprocessing. */
enum class PageScale(val label: String, val labelFa: String, val maxSide: Int) {
    FAST("Fast", "سریع", 2000),
    BALANCED("Balanced", "متعادل", 2600),
    DETAIL("Detailed", "دقیق", 3200),
    ;

    companion object {
        fun of(maxSide: Int): PageScale = entries.minByOrNull { kotlin.math.abs(it.maxSide - maxSide) } ?: BALANCED
    }
}

/** Default page separator: `$PAGE` is replaced by the number of the following page. */
const val DEFAULT_PAGE_SEPARATOR: String = "\$PAGE\\n\\n---\\n\\n"
const val PAGE_TOKEN: String = "\$PAGE"
const val TOTAL_TOKEN: String = "\$TOTAL"
const val FILE_TOKEN: String = "\$FILE"

data class OcrOptions(
    val family: ModelFamily = ModelFamily.RIZEH,
    val role: RoleChoice = RoleChoice.AUTO,
    val detector: DetectorChoice = DetectorChoice.AUTO,
    val precision: ReaderPrecision = ReaderPrecision.FP32,
    val autoDeskew: Boolean = true,
    val threshold: ThresholdMode = ThresholdMode.SAUVOLA,
    val threads: Int = 2,
    val pageScale: PageScale = PageScale.BALANCED,
    val separatorEnabled: Boolean = true,
    val separatorTemplate: String = DEFAULT_PAGE_SEPARATOR,
)

/** One selectable source page: an image, or a page of a PDF. */
data class PageItem(
    val id: Long,
    val uri: Uri,
    val isPdf: Boolean,
    val pdfPageIndex: Int,
    val label: String,
    val sourceName: String,
    val thumbnail: Bitmap?,
)

/** Result of reading one page. */
data class PageResult(
    val label: String,
    val text: String,
    val lineCount: Int,
    val confidence: Float,
    val millis: Long,
    val error: String? = null,
)

/** Snapshot of a running OCR pass. */
data class ProcessingState(
    val pageIndex: Int,
    val pageCount: Int,
    val pageLabel: String,
    val linesDone: Int,
    val linesTotal: Int,
    val stage: String,
    val startedAtMillis: Long,
)

enum class ArtifactStateKind { ABSENT, DOWNLOADING, INSTALLED, FAILED }

data class ArtifactState(
    val kind: ArtifactStateKind = ArtifactStateKind.ABSENT,
    val bytes: Long = 0L,
    val totalBytes: Long = 0L,
    val message: String? = null,
) {
    val progress: Float?
        get() = when {
            kind != ArtifactStateKind.DOWNLOADING -> null
            totalBytes <= 0L -> null
            else -> (bytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        }
}

/** The text that will be written to the editor. */
object DocumentBuilder {

    /**
     * Expands the separator template for the page that follows the separator.
     * Supported escapes: `\n`, `\r`, `\t`, `\f`, `\\`.
     * Supported tokens: `$PAGE`, `$TOTAL`, `$FILE`.
     */
    fun render(template: String, pageNumber: Int, total: Int, label: String): String {
        val out = StringBuilder(template.length + 16)
        var i = 0
        while (i < template.length) {
            val c = template[i]
            if (c == '\\' && i + 1 < template.length) {
                when (template[i + 1]) {
                    'n' -> { out.append('\n'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'f' -> { out.append('\u000C'); i += 2 }
                    '\\' -> { out.append('\\'); i += 2 }
                    else -> { out.append(c); i += 1 }
                }
                continue
            }
            if (c == '$' && i + 1 < template.length) {
                val rest = template.substring(i)
                when {
                    rest.startsWith(PAGE_TOKEN) -> { out.append(pageNumber); i += PAGE_TOKEN.length }
                    rest.startsWith(TOTAL_TOKEN) -> { out.append(total); i += TOTAL_TOKEN.length }
                    rest.startsWith(FILE_TOKEN) -> { out.append(label); i += FILE_TOKEN.length }
                    else -> { out.append(c); i += 1 }
                }
                continue
            }
            out.append(c)
            i += 1
        }
        return out.toString()
    }

    fun build(results: List<PageResult>, options: OcrOptions): String {
        val usable = results.mapIndexedNotNull { index, result ->
            if (result.text.isBlank()) null else index + 1 to result
        }
        if (usable.isEmpty()) return ""
        val total = results.size
        val sb = StringBuilder()
        usable.forEachIndexed { position, (pageNumber, result) ->
            if (position > 0) {
                val separator = if (options.separatorEnabled) {
                    render(options.separatorTemplate, pageNumber, total, result.label)
                } else {
                    "\n\n"
                }
                // A separator always starts on a new line so page text and the
                // inserted block never run into each other.
                sb.append(if (separator.startsWith("\n")) separator else "\n" + separator)
            }
            sb.append(result.text.trim())
        }
        sb.append('\n')
        return sb.toString()
    }
}
