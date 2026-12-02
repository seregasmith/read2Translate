package com.smith.read2translate

import android.util.Log
import com.smith.read2translate.core.TextRange
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object LocalTranslationRuntime {
    private const val TAG = "Read2TranslateLocal"
    private const val MAX_OUTPUT_TOKENS = 640
    private val mutex = Mutex()
    private var loadedDirectory: File? = null
    private var handle = 0L
    private var libraryLoaded = false

    suspend fun translateNllb(directory: File, sentence: String): String = mutex.withLock {
        load(directory, opus = false)
        infer(handle, sentence.toByteArray(Charsets.UTF_8), 0, 0, null).toString(Charsets.UTF_8)
    }

    suspend fun translateOpus(directory: File, sentence: String, target: TextRange?): AlignedSentence = mutex.withLock {
        load(directory, opus = true)
        val input = sentence.normalizeOpusQuotes()
        val start = target?.let { input.utf8Offset(it.start) } ?: 0
        val end = target?.let { input.utf8Offset(it.endExclusive) } ?: 0
        val pieces = if (target == null) null else IntArray(2 * MAX_OUTPUT_TOKENS)
        val text = infer(handle, input.toByteArray(Charsets.UTF_8), start, end, pieces).toString(Charsets.UTF_8)
        AlignedSentence(text, pieces ?: IntArray(0))
    }

    suspend fun release() = mutex.withLock { closeLoaded() }

    suspend fun <T> withModelUnloaded(directory: File, action: () -> T): T = mutex.withLock {
        if (loadedDirectory == directory) closeLoaded()
        action()
    }

    private suspend fun load(directory: File, opus: Boolean) {
        currentCoroutineContext().ensureActive()
        if (!libraryLoaded) {
            System.loadLibrary("read2translate_nllb")
            libraryLoaded = true
        }
        if (loadedDirectory != directory) {
            closeLoaded()
            Log.d(TAG, "Loading local model")
            handle = open(directory.absolutePath, 4, opus)
            check(handle != 0L)
            loadedDirectory = directory
            Log.d(TAG, "Local model loaded")
        }
        currentCoroutineContext().ensureActive()
    }

    private fun closeLoaded() {
        if (handle != 0L) close(handle)
        handle = 0L
        loadedDirectory = null
    }

    private external fun open(directory: String, threads: Int, opus: Boolean): Long
    private external fun infer(handle: Long, utf8: ByteArray, start: Int, end: Int, alignedPieces: IntArray?): ByteArray
    private external fun close(handle: Long)
}

internal fun String.utf8Offset(index: Int): Int = substring(0, index).toByteArray(Charsets.UTF_8).size

// Match the quote forms used in OPUS training while preserving the selection's UTF-16 offsets.
private fun String.normalizeOpusQuotes(): String = replace('“', '"').replace('”', '"')
    .replace('‘', '\'').replace('’', '\'')
