package ir.bina.ocr.data

import android.content.Context
import ir.bina.ocr.model.DetectorChoice
import ir.bina.ocr.model.ModelFamily
import ir.bina.ocr.model.OcrOptions
import ir.bina.ocr.model.PageScale
import ir.bina.ocr.model.ReaderPrecision
import ir.bina.ocr.model.RoleChoice
import ir.bina.ocr.model.ThresholdMode
import java.io.File

/** Small SharedPreferences backed store for the recognition options and last draft. */
class SettingsStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("bina_ocr_prefs", Context.MODE_PRIVATE)
    private val draftFile = File(appContext.filesDir, "last_document.txt")

    fun load(): OcrOptions {
        val defaults = OcrOptions()
        return OcrOptions(
            family = prefs.getString(KEY_FAMILY, null)
                ?.let { runCatching { ModelFamily.valueOf(it) }.getOrNull() }
                ?: defaults.family,
            detector = prefs.getString(KEY_DETECTOR, null)
                ?.let { runCatching { DetectorChoice.valueOf(it) }.getOrNull() }
                ?: defaults.detector,
            precision = prefs.getString(KEY_PRECISION, null)
                ?.let { runCatching { ReaderPrecision.valueOf(it) }.getOrNull() }
                ?: defaults.precision,
            role = prefs.getString(KEY_ROLE, null)
                ?.let { runCatching { RoleChoice.valueOf(it) }.getOrNull() }
                ?: defaults.role,
            autoDeskew = prefs.getBoolean(KEY_DESKEW, defaults.autoDeskew),
            threshold = prefs.getString(KEY_THRESHOLD, null)
                ?.let { runCatching { ThresholdMode.valueOf(it) }.getOrNull() }
                ?: defaults.threshold,
            threads = prefs.getInt(KEY_THREADS, defaults.threads).coerceIn(1, 4),
            pageScale = prefs.getString(KEY_SCALE, null)
                ?.let { runCatching { PageScale.valueOf(it) }.getOrNull() }
                ?: defaults.pageScale,
            separatorEnabled = prefs.getBoolean(KEY_SEPARATOR_ENABLED, defaults.separatorEnabled),
            separatorTemplate = prefs.getString(KEY_SEPARATOR_TEMPLATE, null)
                ?: defaults.separatorTemplate,
        )
    }

    fun save(options: OcrOptions) {
        prefs.edit()
            .putString(KEY_FAMILY, options.family.name)
            .putString(KEY_DETECTOR, options.detector.name)
            .putString(KEY_PRECISION, options.precision.name)
            .putString(KEY_ROLE, options.role.name)
            .putBoolean(KEY_DESKEW, options.autoDeskew)
            .putString(KEY_THRESHOLD, options.threshold.name)
            .putInt(KEY_THREADS, options.threads.coerceIn(1, 4))
            .putString(KEY_SCALE, options.pageScale.name)
            .putBoolean(KEY_SEPARATOR_ENABLED, options.separatorEnabled)
            .putString(KEY_SEPARATOR_TEMPLATE, options.separatorTemplate)
            .apply()
    }

    fun saveDraft(text: String) {
        runCatching {
            if (text.isBlank()) draftFile.delete() else draftFile.writeText(text)
        }
    }

    fun readDraft(): String? = runCatching {
        if (draftFile.isFile && draftFile.length() > 0L) draftFile.readText() else null
    }.getOrNull()

    fun draftModifiedAt(): Long = if (draftFile.isFile) draftFile.lastModified() else 0L

    fun clearDraft() {
        runCatching { draftFile.delete() }
    }

    private companion object {
        const val KEY_FAMILY = "family"
        const val KEY_DETECTOR = "detector"
        const val KEY_PRECISION = "precision"
        const val KEY_ROLE = "role"
        const val KEY_DESKEW = "deskew"
        const val KEY_THRESHOLD = "threshold"
        const val KEY_THREADS = "threads"
        const val KEY_SCALE = "page_scale"
        const val KEY_SEPARATOR_ENABLED = "separator_enabled"
        const val KEY_SEPARATOR_TEMPLATE = "separator_template"
    }
}
