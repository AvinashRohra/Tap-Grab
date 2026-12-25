package app.tapgrab

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** On-device text recognition. Call from a worker thread. */
object Ocr {
    private val latin: TextRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val hindi: TextRecognizer by lazy { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }

    fun read(bitmap: Bitmap, withHindi: Boolean): List<OcrBlock> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val a = latin.process(image)
        val b = if (withHindi) hindi.process(image) else null
        val l = blocks(Tasks.await(a))
        return if (b == null) l else TextModel.mergeScripts(l, blocks(Tasks.await(b)))
    }

    private fun blocks(t: Text): List<OcrBlock> = t.textBlocks.mapNotNull { block ->
        val lines = block.lines.mapNotNull { line ->
            val seen = line.elements.filter { it.boundingBox != null }
            val words = seen.map { it.text to it.boundingBox!!.toBox() }
            // Where each letter ends, so a selection can stop between any two letters.
            val edges = seen.map { e ->
                e.symbols.mapNotNull { it.boundingBox?.right }.takeIf { x -> x.size == e.text.length && x.zipWithNext().all { (a, b) -> a <= b } }
            }
            if (words.isEmpty()) null else OcrLine(words, edges)
        }
        if (lines.isEmpty()) null else OcrBlock(lines)
    }
}

fun Rect.toBox() = Box(left, top, right, bottom)
