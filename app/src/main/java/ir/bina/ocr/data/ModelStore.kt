package ir.bina.ocr.data

import android.content.Context
import android.net.Uri
import ir.bina.ocr.model.ReaderRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** A model file that was installed from device storage. */
data class ImportedModel(val asset: ModelAsset, val verified: Boolean)

/**
 * Owns the on-device copies of every Bina model.
 *
 * Nothing is bundled in the APK. Files are downloaded from a pinned revision of
 * the Hugging Face repositories (or imported from storage), verified against the
 * size and SHA-256 that the repositories publish, and kept below
 * `filesDir/models`.
 */
class ModelStore(context: Context) {

    private val appContext = context.applicationContext

    val modelsDir: File
        get() = File(appContext.filesDir, "models").also { it.mkdirs() }

    val vocabFile: File
        get() = file(ModelAssets.vocab)

    fun file(asset: ModelAsset): File = File(modelsDir, asset.path)

    fun isInstalled(asset: ModelAsset): Boolean {
        val target = file(asset)
        if (!target.isFile) return false
        if (asset.sha256 == null) return validateVocab(target)
        return target.length() == asset.bytes
    }

    fun isVocabInstalled(): Boolean = validateVocab(vocabFile)

    fun areInstalled(assets: List<ModelAsset>): Boolean = assets.all { isInstalled(it) }

    /** Rizeh convenience. */
    fun readerFile(role: ReaderRole): File = file(ModelAssets.rizeh(role))

    fun isInstalled(role: ReaderRole): Boolean = isInstalled(ModelAssets.rizeh(role))

    fun installedBytes(): Long = ModelAssets.all.filter { isInstalled(it) }.sumOf { file(it).length() }

    fun delete(asset: ModelAsset) {
        runCatching { file(asset).delete() }
    }

    fun deleteReader(role: ReaderRole) = delete(ModelAssets.rizeh(role))

    fun deleteVocab() = delete(ModelAssets.vocab)

    // ---------------------------------------------------------------- downloads

    suspend fun download(
        asset: ModelAsset,
        onProgress: (Long, Long) -> Unit,
        onStage: (String) -> Unit = {},
    ): Result<Unit> = downloadUrl(
        url = asset.downloadUrl,
        target = file(asset),
        expectedBytes = asset.bytes,
        expectedSha256 = asset.sha256,
        validate = if (asset.key == ModelAssets.VOCAB_KEY) ::validateVocab else null,
        onProgress = onProgress,
        onStage = onStage,
    )

    // ------------------------------------------------------------------ imports

    /**
     * Installs a file the user picked from storage.
     *
     * The file is hashed while it is copied; a known SHA-256 (or, failing that,
     * an exact size plus the matching file name) decides which slot it belongs
     * to, so a side-loaded `reader.tflite`, `det_print.tflite`, `vocab.json` or any
     * Rizeh reader lands in the right place without asking.
     */
    suspend fun importModel(uri: Uri, displayName: String): Result<ImportedModel> = withContext(Dispatchers.IO) {
        val temp = File(modelsDir, "import-${System.currentTimeMillis()}.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IOException("Cannot open the selected file"))
            var size = 0L
            input.use { stream ->
                BufferedOutputStream(FileOutputStream(temp), 64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        size += read
                    }
                    output.flush()
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }

            val known = ModelAssets.bySha256(sha)
            val bySize = if (known == null) ModelAssets.bySizeAndName(size, displayName) else null
            val asset = known ?: bySize ?: if (validateVocab(temp)) ModelAssets.vocab else null
            if (asset == null) {
                temp.delete()
                return@withContext Result.failure(
                    IOException("This file is not a Bina model (unexpected size or checksum)"),
                )
            }

            val target = file(asset)
            target.parentFile?.mkdirs()
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            Result.success(ImportedModel(asset, verified = known != null || asset.key == ModelAssets.VOCAB_KEY))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            runCatching { temp.delete() }
            throw cancelled
        } catch (error: Throwable) {
            runCatching { temp.delete() }
            Result.failure(IOException(error.message ?: error.javaClass.simpleName, error))
        }
    }

    // ------------------------------------------------------------------ helpers

    private suspend fun downloadUrl(
        url: String,
        target: File,
        expectedBytes: Long,
        expectedSha256: String?,
        validate: ((File) -> Boolean)?,
        onProgress: (Long, Long) -> Unit,
        onStage: (String) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val temp = File(target.parentFile, target.name + ".part")
        try {
            target.parentFile?.mkdirs()
            if (temp.exists()) temp.delete()

            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "BinaOcr-Android/1.0")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("Download failed: HTTP $code")
                val declared = connection.contentLengthLong
                val total = if (declared > 0) declared else expectedBytes
                onProgress(0L, total)

                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                connection.inputStream.use { input ->
                    BufferedOutputStream(FileOutputStream(temp), 64 * 1024).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (!coroutineContext.isActive) throw kotlinx.coroutines.CancellationException("Cancelled")
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            copied += read
                            onProgress(copied, total)
                        }
                        output.flush()
                    }
                }

                onStage("Verifying")
                if (expectedBytes > 0L && temp.length() != expectedBytes) {
                    throw IOException("Unexpected size: ${temp.length()} bytes")
                }
                if (expectedSha256 != null) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
                    if (!actual.equals(expectedSha256, ignoreCase = true)) {
                        throw IOException("Checksum mismatch")
                    }
                }
                if (validate != null && !validate(temp)) {
                    throw IOException("Downloaded file is not a valid artifact")
                }
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                Result.success(Unit)
            } finally {
                connection.disconnect()
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            runCatching { temp.delete() }
            throw cancelled
        } catch (error: Throwable) {
            runCatching { temp.delete() }
            Result.failure(IOException(error.message ?: error.javaClass.simpleName, error))
        }
    }

    private fun validateVocab(file: File): Boolean = runCatching {
        val json = JSONObject(file.readText())
        val chars = json.getJSONArray("chars")
        chars.length() >= 1000
    }.getOrDefault(false)
}
