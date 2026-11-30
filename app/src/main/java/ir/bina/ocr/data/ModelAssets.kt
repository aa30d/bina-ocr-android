package ir.bina.ocr.data

import ir.bina.ocr.model.DetectorChoice
import ir.bina.ocr.model.ModelFamily
import ir.bina.ocr.model.ReaderPrecision
import ir.bina.ocr.model.ReaderRole

/**
 * One file the app can install: a vocabulary, a LiteRT reader or an ONNX model.
 *
 * Every asset knows exactly where it comes from (repository + pinned revision),
 * how big it must be and — for the model weights — its SHA-256, so a download or
 * a side-loaded file can be identified and verified before it is used.
 */
data class ModelAsset(
    val key: String,
    val family: ModelFamily?,
    val title: String,
    val titleFa: String,
    val detail: String,
    val detailFa: String,
    /** Path below `filesDir/models`. */
    val path: String,
    val bytes: Long,
    val sha256: String?,
    val repo: String,
    val revision: String,
    /** Path inside the repository. */
    val repoPath: String,
) {
    val downloadUrl: String
        get() = "https://huggingface.co/$repo/resolve/$revision/$repoPath?download=true"

    val fileName: String
        get() = path.substringAfterLast('/')
}

/** The catalogue of known Bina artefacts, shared by the UI, the store and CI-friendly tests. */
object ModelAssets {

    const val RIZEH_REPO = "Reza2kn/Bina-0.4-Rizeh-LiteRT-INT4"
    const val RIZEH_REVISION = "00d4fa4ab79d479186a43c37631138fb4a430ea4"
    const val MICROSCOPY_REPO = "Reza2kn/Bina-0.4-Microscopy"
    const val MICROSCOPY_REVISION = "af1c77607bf5fc779628e66cb7ace4dc3889fdd1"

    const val VOCAB_KEY = "vocab"
    const val RIZEH_READER_BYTES = 21_037_104L
    const val VOCAB_BYTES = 20_007L

    /** Both releases were trained on the same 1,617 symbol vocabulary. */
    val vocab = ModelAsset(
        key = VOCAB_KEY,
        family = null,
        title = "Bina vocabulary",
        titleFa = "واژگان بینا",
        detail = "1,617 CTC symbols, shared by Rizeh and Microscopy.",
        detailFa = "۱۶۱۷ نماد CTC، مشترک بین Rizeh و Microscopy.",
        path = "vocab.json",
        bytes = VOCAB_BYTES,
        sha256 = null,
        repo = MICROSCOPY_REPO,
        revision = MICROSCOPY_REVISION,
        repoPath = "vocab.json",
    )

    fun rizeh(role: ReaderRole): ModelAsset = ModelAsset(
        key = "rizeh.${role.key}",
        family = ModelFamily.RIZEH,
        title = role.title,
        titleFa = role.titleFa,
        detail = role.blurb,
        detailFa = role.blurbFa,
        path = "components/${role.key}/litert/recognizer-dynamic4-block32.tflite",
        bytes = RIZEH_READER_BYTES,
        sha256 = role.sha256,
        repo = RIZEH_REPO,
        revision = RIZEH_REVISION,
        repoPath = "components/${role.key}/litert/recognizer-dynamic4-block32.tflite",
    )

    val microReader = ModelAsset(
        key = "microscopy.reader",
        family = ModelFamily.MICROSCOPY,
        title = "Reader (full precision)",
        titleFa = "خوانشگر (کامل)",
        detail = "The reference 8.1M CTC reader.",
        detailFa = "خوانشگر مرجع ۸.۱ میلیون پارامتری.",
        path = "microscopy/reader.onnx",
        bytes = 32_591_463L,
        sha256 = "59033bc388a3b02387dc23593b62bc8af0eef0e5076d309ae2ffb53381e3a512",
        repo = MICROSCOPY_REPO,
        revision = MICROSCOPY_REVISION,
        repoPath = "reader.onnx",
    )

    val microReaderInt8 = ModelAsset(
        key = "microscopy.reader.int8",
        family = ModelFamily.MICROSCOPY,
        title = "Reader (int8)",
        titleFa = "خوانشگر (int8)",
        detail = "Quantised reader, about 1.5x faster.",
        detailFa = "خوانشگر فشرده، حدود ۱.۵ برابر سریع‌تر.",
        path = "microscopy/reader.int8.onnx",
        bytes = 8_912_732L,
        sha256 = "6f63a4f371541961c46afe32a7887ff73d173458187eca2971bfd80a06c308e2",
        repo = MICROSCOPY_REPO,
        revision = MICROSCOPY_REVISION,
        repoPath = "reader.int8.onnx",
    )

    val microDetMain = ModelAsset(
        key = "microscopy.det.main",
        family = ModelFamily.MICROSCOPY,
        title = "Handwriting detector",
        titleFa = "آشکارساز دست‌نویس",
        detail = "0.71M line detector, the main branch.",
        detailFa = "آشکارساز خط ۰.۷۱ میلیون پارامتری، شاخه اصلی.",
        path = "microscopy/det_main.onnx",
        bytes = 2_858_861L,
        sha256 = "19834986995b2445d4242b4ddf691568fd9c62f23ad639310f460f8f839122b4",
        repo = MICROSCOPY_REPO,
        revision = MICROSCOPY_REVISION,
        repoPath = "det_main.onnx",
    )

    val microDetPrint = ModelAsset(
        key = "microscopy.det.print",
        family = ModelFamily.MICROSCOPY,
        title = "Printed detector",
        titleFa = "آشکارساز چاپی",
        detail = "0.71M line detector tuned for print.",
        detailFa = "آشکارساز خط با تنظیم برای متن چاپی.",
        path = "microscopy/det_print.onnx",
        bytes = 2_858_861L,
        sha256 = "fe5aa44fa6092c79ee165a1f3fc741bb27e2c5f2d935cf099f0591a86a5b7ee8",
        repo = MICROSCOPY_REPO,
        revision = MICROSCOPY_REVISION,
        repoPath = "det_print.onnx",
    )

    val all: List<ModelAsset> =
        listOf(vocab) + ReaderRole.entries.map(::rizeh) +
            listOf(microReader, microReaderInt8, microDetMain, microDetPrint)

    val rizehReaders: List<ModelAsset> = ReaderRole.entries.map(::rizeh)

    val microscopy: List<ModelAsset> = listOf(microReader, microReaderInt8, microDetMain, microDetPrint)

    fun byKey(key: String): ModelAsset? = all.firstOrNull { it.key == key }

    fun bySha256(sha256: String): ModelAsset? =
        all.firstOrNull { it.sha256 != null && it.sha256.equals(sha256, ignoreCase = true) }

    fun bySizeAndName(bytes: Long, name: String): ModelAsset? {
        val sameSize = all.filter { it.sha256 != null && it.bytes == bytes }
        if (sameSize.size == 1) return sameSize.first()
        return sameSize.firstOrNull { it.fileName.equals(name, ignoreCase = true) }
    }

    /** The reader asset a [ReaderPrecision] maps to. */
    fun microReader(precision: ReaderPrecision): ModelAsset =
        if (precision == ReaderPrecision.INT8) microReaderInt8 else microReader

    /** Detectors Microscopy needs for the chosen branch. */
    fun microDetectors(choice: DetectorChoice): List<ModelAsset> = when (choice) {
        DetectorChoice.AUTO -> listOf(microDetMain, microDetPrint)
        DetectorChoice.MAIN -> listOf(microDetMain)
        DetectorChoice.PRINT -> listOf(microDetPrint)
    }

    /** Everything one run needs, given the current options. */
    fun required(
        family: ModelFamily,
        role: ReaderRole,
        precision: ReaderPrecision,
        detector: DetectorChoice,
    ): List<ModelAsset> = listOf(vocab) + when (family) {
        ModelFamily.RIZEH -> listOf(rizeh(role))
        ModelFamily.MICROSCOPY -> listOf(microReader(precision)) + microDetectors(detector)
    }

    /** What "install this family" downloads, for the home screen button. */
    fun setup(family: ModelFamily, precision: ReaderPrecision): List<ModelAsset> = listOf(vocab) + when (family) {
        ModelFamily.RIZEH -> listOf(rizeh(ReaderRole.BODY))
        ModelFamily.MICROSCOPY -> listOf(microReader(precision), microDetMain, microDetPrint)
    }
}
