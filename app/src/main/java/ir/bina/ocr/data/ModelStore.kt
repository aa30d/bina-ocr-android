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

/**
 * Owns the on-device copy of the Bina 0.4 Rizeh LiteRT-INT4 readers.
 *
 * Nothing is bundled in the APK: the five readers are ~21 MB each, so the user
 * downloads exactly the readers they need, straight from the pinned Hugging Face
 * revision. Every reader download is verified against the SHA-256 digest that the
 * model repository publishes, and the vocabulary is validated as JSON.
 */
class ModelStore(context: Context) {

    private val appContext = context.applicationContext

    val modelsDir: File
        get() = File(appContext.filesDir, "models").also { it.mkdirs() }

    val vocabFile: File
        get() = File(modelsDir, VOCAB_PATH)

    fun readerFile(role: ReaderRole): File = File(modelsDir, readerPath(role))

    fun isVocabInstalled(): Boolean = vocabFile.isFile && validateVocab(vocabFile)

    fun isInstalled(role: ReaderRole): Boolean {
        val file = readerFile(role)
        return file.isFile && file.length() == READER_BYTES
    }

    fun isReady(roles: Set<ReaderRole>): Boolean =
        isVocabInstalled() && roles.all { isInstalled(it) }

    fun installedBytes(): Long {
        var total = if (isVocabInstalled()) vocabFile.length() else 0L
        ReaderRole.entries.forEach { role ->
            if (isInstalled(role)) total += readerFile(role).length()
        }
        return total
    }

    suspend fun downloadReader(
        role: ReaderRole,
        onProgress: (Long, Long) -> Unit,
        onStage: (String) -> Unit = {},
    ): Result<Unit> = download(
        url = "$REPO_BASE/${readerPath(role)}?download=true",
        target = readerFile(role),
        expectedBytes = READER_BYTES,
        expectedSha256 = role.sha256,
        validate = null,
        onProgress = onProgress,
        onStage = onStage,
    )

    suspend fun downloadVocab(
        onProgress: (Long, Long) -> Unit,
        onStage: (String) -> Unit = {},
    ): Result<Unit> = download(
        url = "$REPO_BASE/$VOCAB_PATH?download=true",
        target = vocabFile,
        expectedBytes = VOCAB_BYTES,
        expectedSha256 = null,
        validate = ::validateVocab,
        onProgress = onProgress,
        onStage = onStage,
    )

    suspend fun importReader(role: ReaderRole, uri: Uri): Result<Unit> = copyInto(
        uri = uri,
        target = readerFile(role),
        expectedBytes = READER_BYTES,
        expectedSha256 = role.sha256,
        validate = null,
    )

    suspend fun importVocab(uri: Uri): Result<Unit> = copyInto(
        uri = uri,
        target = vocabFile,
        expectedBytes = 0L,
        expectedSha256 = null,
        validate = ::validateVocab,
    )

    fun deleteReader(role: ReaderRole) {
        runCatching { readerFile(role).delete() }
    }

    fun deleteVocab() {
        runCatching { vocabFile.delete() }
    }

    private suspend fun download(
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

    private suspend fun copyInto(
        uri: Uri,
        target: File,
        expectedBytes: Long,
        expectedSha256: String?,
        validate: ((File) -> Boolean)?,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val temp = File(target.parentFile, target.name + ".import")
        try {
            target.parentFile?.mkdirs()
            if (temp.exists()) temp.delete()
            val digest = MessageDigest.getInstance("SHA-256")
            val input = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IOException("Cannot open the selected file"))
            input.use { stream ->
                BufferedOutputStream(FileOutputStream(temp), 64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (expectedBytes > 0L && temp.length() != expectedBytes) {
                throw IOException("Expected $expectedBytes bytes, got ${temp.length()}")
            }
            if (expectedSha256 != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    throw IOException("Checksum mismatch")
                }
            }
            if (validate != null && !validate(temp)) {
                throw IOException("This file is not a Bina artifact")
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            Result.success(Unit)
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

    companion object {
        /** Pinned revision of the model repository (2026-11-07). */
        const val REPO_REVISION = "00d4fa4ab79d479186a43c37631138fb4a430ea4"
        const val REPO_ID = "Reza2kn/Bina-0.4-Rizeh-LiteRT-INT4"
        val REPO_BASE: String = "https://huggingface.co/$REPO_ID/resolve/$REPO_REVISION"

        const val READER_BYTES = 21_037_104L
        const val VOCAB_BYTES = 20_007L
        const val VOCAB_PATH = "vocab.json"

        fun readerPath(role: ReaderRole): String =
            "components/${role.key}/litert/recognizer-dynamic4-block32.tflite"
    }
}
