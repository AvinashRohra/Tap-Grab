package app.tapgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextModelTest {
    /** Lays words out 10px per character, 20px high. */
    private fun line(s: String, x: Int, y: Int): OcrLine {
        var l = x
        return OcrLine(s.split(" ").map { w -> (w to Box(l, y, l + w.length * 10, y + 20)).also { l += (w.length + 1) * 10 } })
    }
    private fun block(vararg l: OcrLine) = OcrBlock(l.toList())
    private fun all(items: List<Item>) = Smart.text(items, Smart.Format.LINES) { true }

    @Test fun ocrMistakesTakeTheAppsSpelling() {
        val ocr = listOf(block(line("He1lo wor1d from", 0, 0), line("Pune", 0, 30)))
        val ui = listOf(UiText("Hello world from Pune", Box(0, 0, 400, 60), false))
        assertEquals("Hello world from\nPune", all(TextModel.words(ocr, ui)))
    }
    @Test fun textInPicturesIsKeptAsRead() {
        val ocr = listOf(block(line("SALE 50%", 0, 0)))
        val ui = listOf(UiText("Photo of a shop", Box(0, 0, 400, 400), true))
        assertEquals("SALE 50%", all(TextModel.words(ocr, ui)))
    }
    @Test fun unreadableScriptFallsBackToTheElement() {
        val ocr = listOf(block(line("Gu600Tss Lb", 0, 0)))
        val ui = listOf(UiText("வணக்கம் உலகம்", Box(0, 0, 200, 20), false))
        assertEquals("வணக்கம் உலகம்", all(TextModel.words(ocr, ui)))
    }
    @Test fun elementOcrMissedIsAdded() {
        val ui = listOf(UiText("faint", Box(0, 100, 50, 120), false), UiText("Back", Box(0, 0, 40, 40), true))
        assertEquals("faint", all(TextModel.words(emptyList(), ui)))
    }
    @Test fun repeatedPrefixOfLongTextAligns() {
        assertEquals(listOf(2, 3), TextModel.align(listOf("gamma", "de1ta"), listOf("alpha", "beta", "gamma", "delta")).first.map { it.single() })
    }
    @Test fun hindiComesFromTheHindiModel() {
        val latin = listOf(block(line("HHA qff", 0, 0)), block(line("English here", 0, 100)))
        val deva = listOf(block(line("नमस्ते दुनिया", 0, 0)), block(line("Eng1ish here", 0, 100)))
        assertEquals("नमस्ते दुनिया\nEnglish here", all(TextModel.words(TextModel.mergeScripts(latin, deva), emptyList())))
    }
    @Test fun rowsReadLeftToRight() {
        val ocr = listOf(block(line("right", 300, 0)), block(line("below", 0, 50)), block(line("left", 0, 3)))
        assertEquals("left\nright\nbelow", all(TextModel.words(ocr, emptyList())))
    }
    @Test fun wordsSplitOrRunTogetherAreRepaired() {
        val ui = listOf(UiText("The notification bar opens quickly", Box(0, 0, 900, 40), false))
        val split = TextModel.words(listOf(block(line("The notifi cation bar opens quickly", 0, 0))), ui)
        assertEquals(listOf("The", "notification", "bar", "opens", "quickly"), split.map { it.text })
        assertEquals("The notification bar opens quickly", all(TextModel.words(listOf(block(line("The notificationbar opens quickly", 0, 0))), ui)))
        assertEquals("notification bar opens", all(TextModel.words(listOf(block(line("notification bar opens", 0, 0))), ui)))
    }

    private fun select(items: List<Item>, a: Caret, b: Caret): String {
        val c = TextModel.cut(items, minOf(a, b), maxOf(a, b))
        return Smart.text(items.mapIndexed { i, it -> c[i] ?: it }, Smart.Format.LINES, true) { it in c }
    }

    @Test fun selectionGoesToTheExactLetter() {
        val i = TextModel.words(listOf(block(line("Hello world", 0, 0), line("second line", 0, 30))), emptyList())
        assertEquals("llo wor", select(i, TextModel.caretAt(i, 21, 10)!!, TextModel.caretAt(i, 91, 10)!!))
        assertEquals("world\nsec", select(i, TextModel.caretAt(i, 58, 10)!!, TextModel.caretAt(i, 31, 40)!!))
        // Past the end of a line, below everything and backwards all behave.
        assertEquals("Hello world", select(i, TextModel.caretAt(i, 900, 12)!!, TextModel.caretAt(i, -50, 5)!!))
        assertEquals("Hello world\nsecond line", select(i, TextModel.caretAt(i, 0, 0)!!, TextModel.caretAt(i, 999, 999)!!))
        assertEquals(1, TextModel.wordAt(i, 70, 10, 5))
        assertEquals(-1, TextModel.wordAt(i, 70, 300, 20))
    }

    @Test fun everyLetterPairSelectsExactlyThatText() {
        var n = 0
        val full = listOf("Pay ₹1,299 to", "asha@okaxis by", "नमस्ते 5 pm")
        val i = TextModel.words(listOf(block(*full.mapIndexed { k, s -> line(s, 0, k * 30) }.toTypedArray())), emptyList())
        val flat = full.joinToString("\n")
        val at = mutableListOf<Pair<Caret, Int>>()
        var pos = 0
        i.forEachIndexed { k, it -> for (c in 0..it.text.length) at += Caret(k, c) to pos + c; pos += it.text.length + 1 }
        for ((a, x) in at) for ((b, y) in at) if (x < y) {
            assertEquals(flat.substring(x, y).trim(), select(i, a, b)); n++
        }
        println("selections: $n")
    }
}
