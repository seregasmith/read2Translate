package com.smith.read2translate

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smith.read2translate.core.PixelRect
import com.smith.read2translate.core.RecognizedBlock
import com.smith.read2translate.core.RecognizedLine
import com.smith.read2translate.core.RecognizedWord

internal class LatinOcr : AutoCloseable {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun recognize(frame: Bitmap, complete: (Result<List<RecognizedBlock>>) -> Unit) {
        recognizer.process(InputImage.fromBitmap(frame, 0)).addOnCompleteListener { task ->
            complete(runCatching {
                task.result.textBlocks.map { block ->
                    RecognizedBlock(block.lines.map { line ->
                        RecognizedLine(line.elements.mapNotNull { element ->
                            val text = element.text.trim()
                            if (text.isEmpty()) return@mapNotNull null
                            val bounds = element.boundingBox?.let {
                                PixelRect(it.left, it.top, it.right, it.bottom)
                            }
                            RecognizedWord(text, bounds)
                        })
                    })
                }
            })
        }
    }

    override fun close() {
        recognizer.close()
    }
}
