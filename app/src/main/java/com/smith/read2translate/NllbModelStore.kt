package com.smith.read2translate

import android.app.DownloadManager
import android.content.Context
import android.os.StatFs
import androidx.annotation.StringRes
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal class NllbModelStore(
    private val context: Context,
    private val checkpoint: NllbCheckpoint,
) : ModelDownload {
    private val downloads = context.getSystemService(DownloadManager::class.java)
    private val preferences = context.getSharedPreferences(checkpoint.preferencesName, Context.MODE_PRIVATE)

    override suspend fun state(): ModelDownloadState = synchronized(checkpoint.downloadLock) { inspect() }

    override suspend fun start(): ModelDownloadState = synchronized(checkpoint.downloadLock) {
        when (val current = inspect()) {
            is ModelDownloadState.Downloading, ModelDownloadState.Verifying, ModelDownloadState.Ready -> current
            else -> startDownloads()
        }
    }

    override suspend fun finishDownload(): ModelDownloadState = synchronized(checkpoint.downloadLock) {
        val current = inspect()
        if (current != ModelDownloadState.Verifying) return@synchronized current
        val directory = directory() ?: return@synchronized failed(ModelDownloadError.STORAGE)
        try {
            for (file in checkpoint.files) {
                val staged = File(directory, "${file.name}.part")
                val installed = File(directory, file.name)
                val candidate = if (staged.isFile) staged else installed
                if (candidate.length() != file.size || hash(candidate) != file.sha256) {
                    return@synchronized failed(ModelDownloadError.INTEGRITY)
                }
                if (candidate == staged && !staged.renameTo(installed)) throw IOException()
            }
            File(directory, READY).createNewFile()
            clearJobs()
            ModelDownloadState.Ready
        } catch (_: IOException) {
            failed(ModelDownloadError.STORAGE)
        }
    }

    suspend fun readyDirectory(): File? {
        val current = when (val latest = state()) {
            ModelDownloadState.Verifying -> finishDownload()
            else -> latest
        }
        return if (current == ModelDownloadState.Ready) directory() else null
    }

    override suspend fun cancelOrRemove(): ModelDownloadState {
        val directory = directory()
            ?: return synchronized(checkpoint.downloadLock) { failed(ModelDownloadError.STORAGE) }
        return LocalTranslationRuntime.withModelUnloaded(directory) {
            synchronized(checkpoint.downloadLock) {
                clearJobs()
                if (!eraseFiles()) {
                    failed(ModelDownloadError.STORAGE)
                } else {
                    check(preferences.edit().remove(ERROR).commit())
                    ModelDownloadState.Missing
                }
            }
        }
    }

    private fun inspect(): ModelDownloadState {
        val directory = directory() ?: return ModelDownloadState.Failed(ModelDownloadError.STORAGE)
        if (File(directory, READY).isFile) {
            if (checkpoint.files.all { File(directory, it.name).let { asset -> asset.isFile && asset.length() == it.size } }) {
                if (jobs().isNotEmpty()) clearJobs()
                return ModelDownloadState.Ready
            }
            return failed(ModelDownloadError.INTEGRITY)
        }
        val ids = jobs()
        if (ids.isEmpty()) {
            val error = preferences.getString(ERROR, null)
            return if (error == null) ModelDownloadState.Missing else ModelDownloadState.Failed(ModelDownloadError.valueOf(error))
        }
        if (ids.size != checkpoint.files.size) return failed(ModelDownloadError.DOWNLOAD)

        var complete = 0
        var bytes = 0L
        var found = 0
        var failure = false
        downloads.query(DownloadManager.Query().setFilterById(*ids))?.use { cursor ->
            val statusIndex = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val bytesIndex = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            while (cursor.moveToNext()) {
                found++
                when (cursor.getInt(statusIndex)) {
                    DownloadManager.STATUS_FAILED -> failure = true
                    DownloadManager.STATUS_SUCCESSFUL -> complete++
                }
                bytes += cursor.getLong(bytesIndex).coerceAtLeast(0)
            }
        }
        if (failure || found != ids.size) return failed(ModelDownloadError.DOWNLOAD)
        return if (complete == ids.size) ModelDownloadState.Verifying
            else ModelDownloadState.Downloading((bytes * 100 / checkpoint.totalBytes).toInt().coerceIn(0, 100))
    }

    private fun startDownloads(): ModelDownloadState {
        val directory = directory() ?: return failed(ModelDownloadError.STORAGE)
        try {
            if (!eraseFiles()) return failed(ModelDownloadError.STORAGE)
            if (!directory.exists() && !directory.mkdirs()) return failed(ModelDownloadError.STORAGE)
            if (StatFs(directory.path).availableBytes < checkpoint.totalBytes + 32L * 1024 * 1024) {
                return failed(ModelDownloadError.SPACE)
            }
            val ids = mutableListOf<Long>()
            try {
                for (file in checkpoint.files) {
                    val request = DownloadManager.Request("${checkpoint.baseUrl}/${file.name}?download=true".toUri())
                        .setTitle(context.getString(R.string.nllb_download_title, context.getString(checkpoint.title)))
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                        .setDestinationInExternalFilesDir(context, null, "${checkpoint.folder}/${file.name}.part")
                    val id = downloads.enqueue(request)
                    check(id > 0)
                    ids += id
                    check(preferences.edit().putString(JOBS, ids.joinToString(",")).remove(ERROR).commit())
                }
            } catch (_: RuntimeException) {
                if (ids.isNotEmpty()) downloads.remove(*ids.toLongArray())
                return failed(ModelDownloadError.DOWNLOAD)
            }
            return ModelDownloadState.Downloading(0)
        } catch (_: RuntimeException) {
            return failed(ModelDownloadError.STORAGE)
        }
    }

    private fun clearJobs() {
        val ids = jobs()
        if (ids.isNotEmpty()) downloads.remove(*ids)
        check(preferences.edit().remove(JOBS).commit())
    }

    private fun eraseFiles(): Boolean {
        val directory = directory() ?: return false
        return !directory.exists() || directory.deleteRecursively()
    }

    private fun failed(error: ModelDownloadError): ModelDownloadState.Failed {
        clearJobs()
        eraseFiles()
        check(preferences.edit().putString(ERROR, error.name).commit())
        return ModelDownloadState.Failed(error)
    }

    private fun directory(): File? = context.getExternalFilesDir(null)?.let { File(it, checkpoint.folder) }

    private fun jobs(): LongArray = preferences.getString(JOBS, null)
        ?.split(',')
        ?.mapNotNull(String::toLongOrNull)
        ?.toLongArray()
        ?: LongArray(0)

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val length = input.read(buffer)
                if (length == -1) break
                digest.update(buffer, 0, length)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val READY = ".verified"
        const val JOBS = "jobs"
        const val ERROR = "error"
    }
}

internal data class NllbModelFile(val name: String, val size: Long, val sha256: String)

internal enum class NllbCheckpoint(
    @get:StringRes val title: Int,
    @get:StringRes val dataUse: Int,
    @get:StringRes val spaceNeeded: Int,
    val baseUrl: String,
    val preferencesName: String,
    val folder: String,
    weightsSize: Long,
    weightsSha256: String,
) {
    FULL(
        title = R.string.provider_local,
        dataUse = R.string.nllb_data_use,
        spaceNeeded = R.string.nllb_space_needed,
        baseUrl = "https://huggingface.co/JustFrederik/nllb-200-1.3B-ct2-int8/resolve/1bc38c391686836b5f0e4a7baaecafd58659a881",
        preferencesName = "nllb_model",
        folder = "nllb-1.3b-int8-v1",
        weightsSize = 1_381_827_087L,
        weightsSha256 = "45f1c00ec0c4ffc7f0342e0b49524424674f28b1acdb5d5ff098f9af10498e6e",
    ),
    DISTILLED(
        title = R.string.provider_nllb_distilled,
        dataUse = R.string.nllb_distilled_data_use,
        spaceNeeded = R.string.nllb_distilled_space_needed,
        baseUrl = "https://huggingface.co/JustFrederik/nllb-200-distilled-600M-ct2-int8/resolve/302d78f00e6fdb50a1064059df7c392b735e9d05",
        preferencesName = "nllb_distilled_model",
        folder = "nllb-distilled-600m-int8-v1",
        weightsSize = 622_595_991L,
        weightsSha256 = "ed1beaf75134de7505315a5223162f56acff397eff6b50638a500d3936fe707b",
    );

    val downloadLock = Any()
    val files = listOf(
        NllbModelFile("model.bin", weightsSize, weightsSha256),
        NllbModelFile("sentencepiece.bpe.model", 4_852_054L, "14bb8dfb35c0ffdea7bc01e56cea38b9e3d5efcdcb9c251d6b40538e1aab555a"),
        NllbModelFile("config.json", 159L, "0c2f6fa2057c7264d052fb4a62ba3476eeae70487acddfa8e779a53a00cbf44c"),
        NllbModelFile("shared_vocabulary.txt", 2_568_098L, "a132a83330f45514c2476eb81d1d69b3c41762264d16ce0a7ea982e5d6c728e5"),
    )
    val totalBytes = files.sumOf { it.size }
}
