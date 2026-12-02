package com.smith.read2translate

internal enum class ModelDownloadError { DOWNLOAD, INTEGRITY, SPACE, STORAGE }

internal sealed interface ModelDownloadState {
    data object Missing : ModelDownloadState
    data class Downloading(val percent: Int) : ModelDownloadState
    data object Verifying : ModelDownloadState
    data object Ready : ModelDownloadState
    data class Failed(val error: ModelDownloadError) : ModelDownloadState
}

internal interface ModelDownload {
    suspend fun state(): ModelDownloadState
    suspend fun start(): ModelDownloadState
    suspend fun finishDownload(): ModelDownloadState
    suspend fun cancelOrRemove(): ModelDownloadState
}
