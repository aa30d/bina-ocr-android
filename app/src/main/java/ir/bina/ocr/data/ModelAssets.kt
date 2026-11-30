package ir.bina.ocr.data

import ir.bina.ocr.model.DetectorChoice
import ir.bina.ocr.model.ModelFamily
import ir.bina.ocr.model.ReaderRole

/**
 * One file the app can install: a vocabulary, a Rizeh reader or a Microscopy model.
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
    const val MICROSCOPY_REPO = "Reza2kn/Bina-0.4-Microscopy-LiteRT"
    const val MICROSCOPY_REVISION = "fb36fdf974ca85bb9892927a2c99f5b6cc7368de"

    const val VOCAB_KEY = "vocab"
    const val RIZEH_READER_BYTES = 21_037_104L
    const val VOCAB_BYTES = 20_007L

    /** Both releases were trained on the same 1,617 symbol vocabulary. */
    val vocab = ModelAsset(
        key = VOCAB_KEY,
        family = null,
        title = "Bina vocabulary",
        titleFa = "واژگان بینا",
        detail = "The CTC symbol table, shared by Rizeh and Microscopy.",
        detailFa = "جدول نمادهای CTC، مشترک بین Rizeh و Microscopy.",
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
        title = "Reader",
        titleFa = "خوانشگر",
        detail = "LiteRT CTC reader with the width buckets w256\u2026w4096.",
        detailFa = "خوانشگر CTC لایت‌آر‌تی با بازه‌های عرض w256 تا w4096.",
        path = "microscopy/reader.tflite",
        bytes = 33_130_352L,
        sha256 = "ea7a64aee1beb77a050bd877e74c3d61a7b8dc255c6b74914e03eb70eaec65bb",
        repo = MICROSCOPY_REPO,
        revision = MICROSCOPY_REVISION,
        repoPath = "reader.tflite",
    )

    val microDetMain = ModelAsset(
        key = "microscopy.det.main",
        family = ModelFamily.MICROSCOPY,
        title = "Handwriting detector",
        titleFa = "آشکارساز دست‌نویس",
        detail = "Dynamic-size detector for handwriting and mixed pages.",
        detailFa = "آشکارساز با اندازه پویا برای دست‌نویس و صفحه‌های ترکیبی.",
        path = "microscopy/det_main.tflite",
        bytes = 3_271_484L,
        sha256 = "ad1ce2418829495d79a577f23811a8159a7e6f0f51e5a691985df26f209d6a6b",
        repo = MICROSCOPY_REPO,
        revision = MICROSCOPY_REVISION,
        repoPath = "det_main.tflite",
    )

    val microDetPrint = ModelAsset(
        key = "microscopy.det.print",
        family = ModelFamily.MICROSCOPY,
        title = "Printed detector",
        titleFa = "آشکارساز چاپی",
        detail = "Dynamic-size detector tuned for print and tables.",
        detailFa = "آشکارساز با اندازه پویا با تنظیم برای متن چاپی و جدول‌ها.",
        path = "microscopy/det_print.tflite",
        bytes = 3_272_196L,
        sha256 = "bf30cd755b282b60770ea67cc6afc405a7650b91c7295f88b37818d2c57def0f",
        repo = MICROSCOPY_REPO,
        revision = MICROSCOPY_REVISION,
        repoPath = "det_print.tflite",
    )

    val all: List<ModelAsset> =
        listOf(vocab) + ReaderRole.entries.map(::rizeh) +
            listOf(microReader, microDetMain, microDetPrint)

    val rizehReaders: List<ModelAsset> = ReaderRole.entries.map(::rizeh)

    val microscopy: List<ModelAsset> = listOf(microReader, microDetMain, microDetPrint)

    fun byKey(key: String): ModelAsset? = all.firstOrNull { it.key == key }

    fun bySha256(sha256: String): ModelAsset? =
        all.firstOrNull { it.sha256 != null && it.sha256.equals(sha256, ignoreCase = true) }

    fun bySizeAndName(bytes: Long, name: String): ModelAsset? {
        val sameSize = all.filter { it.sha256 != null && it.bytes == bytes }
        if (sameSize.size == 1) return sameSize.first()
        return sameSize.firstOrNull { it.fileName.equals(name, ignoreCase = true) }
    }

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
        detector: DetectorChoice,
    ): List<ModelAsset> = listOf(vocab) + when (family) {
        ModelFamily.RIZEH -> listOf(rizeh(role))
        ModelFamily.MICROSCOPY -> listOf(microReader) + microDetectors(detector)
    }

    /** What "install this family" downloads, for the home screen button. */
    fun setup(family: ModelFamily): List<ModelAsset> = listOf(vocab) + when (family) {
        ModelFamily.RIZEH -> listOf(rizeh(ReaderRole.BODY))
        ModelFamily.MICROSCOPY -> listOf(microReader, microDetMain, microDetPrint)
    }
}
