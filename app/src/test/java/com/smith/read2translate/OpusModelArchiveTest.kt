package com.smith.read2translate

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking

class OpusModelArchiveTest {
    @Test
    fun `archive rejects an entry outside the model directory`() {
        val directory = Files.createTempDirectory("opus-import-test").toFile()
        val staging = directory.resolve("staging").apply { mkdir() }
        try {
            val archive = zip(OpusModelArchive.ROOT + "../model.bin", byteArrayOf(1))
            assertFailsWith<InvalidOpusModel> { runBlocking { OpusModelArchive.extract(archive.inputStream(), staging) } }
            assertFalse(directory.resolve("model.bin").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `archive rejects a model file with the expected size and a wrong digest`() {
        val staging = Files.createTempDirectory("opus-import-test").toFile()
        try {
            val archive = zip(OpusModelArchive.ROOT + "config.json", ByteArray(223))
            assertFailsWith<InvalidOpusModel> { runBlocking { OpusModelArchive.extract(archive.inputStream(), staging) } }
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun zip(name: String, data: ByteArray): ByteArray = ByteArrayOutputStream().use { buffer ->
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
        buffer.toByteArray()
    }
}
