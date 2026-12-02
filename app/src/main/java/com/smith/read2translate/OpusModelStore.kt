package com.smith.read2translate

import android.app.DownloadManager
import android.content.Context
import android.os.StatFs
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class OpusModelStore(private val context: Context) : ModelDownload {
    private val directory = File(context.noBackupFilesDir, "opus-mt-en-ru-v2")
    private val legacy = File(context.noBackupFilesDir, "opus-mt-en-ru-v1")
    private val staging = File(context.noBackupFilesDir, "opus-mt-en-ru-staging")
    private val preferences = context.getSharedPreferences("opus_model", Context.MODE_PRIVATE)
    private val downloads = context.getSystemService(DownloadManager::class.java)

    override suspend fun state(): ModelDownloadState = mutation.withLock { inspect() }

    override suspend fun start(): ModelDownloadState = mutation.withLock {
        when (val current = inspect()) {
            is ModelDownloadState.Downloading, ModelDownloadState.Verifying, ModelDownloadState.Ready -> current
            else -> enqueue()
        }
    }

    override suspend fun finishDownload(): ModelDownloadState = mutation.withLock { install() }

    suspend fun readyDirectory(): File? = mutation.withLock {
        if (inspect() == ModelDownloadState.Verifying) install()
        installedDirectory()
    }

    override suspend fun cancelOrRemove(): ModelDownloadState = mutation.withLock {
        clearDownload()
        for (model in listOf(directory, legacy)) {
            val removed = LocalTranslationRuntime.withModelUnloaded(model) { model.deleteRecursively() }
            if (!removed) return@withLock failed(ModelDownloadError.STORAGE)
        }
        if (!staging.deleteRecursively()) return@withLock failed(ModelDownloadError.STORAGE)
        preferences.edit(commit = true) { remove(ERROR) }
        ModelDownloadState.Missing
    }

    private fun installedDirectory(): File? {
        if (OpusModelArchive.files.all { (name, spec) -> directory.hasFile(name, spec.bytes) }) return directory
        return legacy.takeIf { previous -> legacyFiles.all { (name, bytes) -> previous.hasFile(name, bytes) } }
    }

    private fun inspect(): ModelDownloadState {
        val id = preferences.getLong(JOB, 0)
        if (installedDirectory() != null) {
            if (id > 0) clearDownload()
            return ModelDownloadState.Ready
        }
        if (id == 0L) {
            val error = preferences.getString(ERROR, null)
            return if (error == null) ModelDownloadState.Missing
            else ModelDownloadState.Failed(ModelDownloadError.valueOf(error))
        }
        downloads.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (cursor.moveToFirst()) {
                return when (cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                    DownloadManager.STATUS_FAILED -> failed(ModelDownloadError.DOWNLOAD)
                    DownloadManager.STATUS_SUCCESSFUL -> ModelDownloadState.Verifying
                    else -> {
                        val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        ModelDownloadState.Downloading((bytes.coerceIn(0, OpusModelArchive.SIZE) * 100 / OpusModelArchive.SIZE).toInt())
                    }
                }
            }
        }
        return failed(ModelDownloadError.DOWNLOAD)
    }

    private fun enqueue(): ModelDownloadState {
        val archive = archiveFile() ?: return failed(ModelDownloadError.STORAGE)
        if (!staging.deleteRecursively() || (archive.exists() && !archive.delete())) {
            return failed(ModelDownloadError.STORAGE)
        }
        // The ZIP and extracted weights coexist until verification and installation finish.
        val privateBytes = StatFs(context.noBackupFilesDir.path).availableBytes
        val downloadBytes = StatFs(archive.parentFile!!.path).availableBytes
        if (privateBytes < MIN_FREE_BYTES || downloadBytes < MIN_FREE_BYTES) {
            return failed(ModelDownloadError.SPACE)
        }
        val id = try {
            downloads.enqueue(
                DownloadManager.Request(URL.toUri())
                    .setTitle(context.getString(R.string.opus_download_title))
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalFilesDir(context, null, ARCHIVE),
            )
        } catch (_: RuntimeException) {
            return failed(ModelDownloadError.DOWNLOAD)
        }
        if (!preferences.edit().putLong(JOB, id).remove(ERROR).commit()) {
            downloads.remove(id)
            return failed(ModelDownloadError.STORAGE)
        }
        return ModelDownloadState.Downloading(0)
    }

    private suspend fun install(): ModelDownloadState {
        val state = inspect()
        if (state != ModelDownloadState.Verifying) return state
        val archive = archiveFile() ?: return failed(ModelDownloadError.STORAGE)
        try {
            if (!staging.deleteRecursively() || !staging.mkdir()) throw IOException("Cannot stage the OPUS-MT model")
            OpusModelArchive.verifyAndExtract(archive, staging)
            currentCoroutineContext().ensureActive()
            if (!directory.deleteRecursively() || !staging.renameTo(directory)) throw IOException("Cannot install the OPUS-MT model")
            clearDownload()
            return ModelDownloadState.Ready
        } catch (_: InvalidOpusModel) {
            return failed(ModelDownloadError.INTEGRITY)
        } catch (_: ZipException) {
            return failed(ModelDownloadError.INTEGRITY)
        } catch (_: EOFException) {
            return failed(ModelDownloadError.INTEGRITY)
        } catch (_: IOException) {
            return failed(ModelDownloadError.STORAGE)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun clearDownload() {
        val id = preferences.getLong(JOB, 0)
        if (id > 0) downloads.remove(id)
        archiveFile()?.delete()
        preferences.edit(commit = true) { remove(JOB) }
    }

    private fun failed(error: ModelDownloadError): ModelDownloadState.Failed {
        clearDownload()
        preferences.edit(commit = true) { putString(ERROR, error.name) }
        return ModelDownloadState.Failed(error)
    }

    private fun archiveFile(): File? = context.getExternalFilesDir(null)?.resolve(ARCHIVE)

    private fun File.hasFile(name: String, size: Long): Boolean =
        resolve(name).let { it.isFile && it.length() == size }

    private companion object {
        const val URL = "https://huggingface.co/ordois/opus-mt-en-ru-ctranslate2-int8/resolve/" +
            "9ae164a637a7e380d3e09768899c886af9925afe/opus-mt-en-ru-ctranslate2-int8.zip?download=true"
        const val MIN_FREE_BYTES = 170_000_000L
        const val ARCHIVE = "opus-mt-en-ru-download.zip"
        const val JOB = "job"
        const val ERROR = "error"
        val mutation = Mutex()

        val legacyFiles = OpusModelArchive.files.mapValues { it.value.bytes } - "manifest.json" + mapOf(
            "config.json" to 221L,
            "model.bin" to 81_422_197L,
            "LICENSE" to 18_652L,
            "NOTICE.txt" to 382L,
        )
    }
}

internal class InvalidOpusModel : IOException("Invalid OPUS-MT model archive")

internal object OpusModelArchive {
    data class FileSpec(val bytes: Long, val sha256: String)

    const val SIZE = 69_488_244L
    private const val SHA256 = "f4c3ab9becb25549673ae407c5db73f86bcf57719426e497c592415a5b512bcd"
    const val ROOT = "opus-mt-en-ru-ctranslate2-int8/"

    val files = mapOf(
        "config.json" to FileSpec(223, "8f6496adfc930cbfecbe8281112197705c488fab47d34b4829b06d7f478909af"),
        "model.bin" to FileSpec(78_276_475, "f5ae1da30bcb61e877c549be8fb5a434193893eb97509ccd0b954465f9a8f80c"),
        "shared_vocabulary.json" to FileSpec(2_300_269, "bf1812383ed402163a2ed1b553e175e7db96a54ed68b6c15566018fdf945ed99"),
        "source.spm" to FileSpec(802_781, "16bebef1389a0b8ab452772c4e35b9e605e5713f8ac7baa71ca701394eaa086d"),
        "target.spm" to FileSpec(1_080_169, "745998e51ba5b058e38b7ac7765c25c43ed5c1c39cc92b27163b9b2e323c9d7c"),
        "manifest.json" to FileSpec(870, "34da1c5951c1ba466b942fe2383e0e16ec022ada639bf4927e55e7205d5cdb50"),
    )

    suspend fun verifyAndExtract(file: File, staging: File) {
        if (file.length() != SIZE) throw InvalidOpusModel()
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        if (digest.digest().toHexString() != SHA256) throw InvalidOpusModel()
        file.inputStream().use { extract(it, staging) }
    }

    suspend fun extract(input: InputStream, staging: File) {
        val buffer = ByteArray(64 * 1024)
        val missing = files.toMutableMap()
        ZipInputStream(input.buffered()).use { archive ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = archive.nextEntry ?: break
                if (entry.isDirectory && entry.name == ROOT && entry.size == 0L) continue
                if (!entry.name.startsWith(ROOT)) throw InvalidOpusModel()
                val name = entry.name.removePrefix(ROOT)
                val spec = missing.remove(name) ?: throw InvalidOpusModel()
                if (entry.isDirectory || (entry.size >= 0 && entry.size != spec.bytes)) throw InvalidOpusModel()

                val digest = MessageDigest.getInstance("SHA-256")
                var bytes = 0L
                File(staging, name).outputStream().use { file ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = archive.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (bytes > spec.bytes) throw InvalidOpusModel()
                        digest.update(buffer, 0, count)
                        file.write(buffer, 0, count)
                    }
                }
                if (bytes != spec.bytes || digest.digest().toHexString() != spec.sha256) throw InvalidOpusModel()
                archive.closeEntry()
            }
        }
        if (missing.isNotEmpty()) throw InvalidOpusModel()
    }
}
