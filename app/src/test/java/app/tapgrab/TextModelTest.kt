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
    private fun all(items: List<Item>, flow: Boolean = false) = TextModel.join(items, { true }, flow)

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
        assertEquals(listOf(2, 3), TextModel.align(listOf("gamma", "de1ta"), listOf("alpha", "beta", "gamma", "delta")).toList())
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
    @Test fun flowJoinsWrappedLinesAndHyphens() {
        val items = TextModel.words(listOf(block(line("a photo-", 0, 0), line("graph of", 0, 30), line("rain", 0, 60)), block(line("Next", 0, 200))), emptyList())
        assertEquals("a photograph of rain\nNext", all(items, true))
        assertEquals("a photo-\ngraph of\nrain\nNext", all(items))
    }
    @Test fun containersRepeatingAChildAreSkipped() {
        val ui = listOf(UiText("Pay", Box(0, 0, 200, 80), true), UiText("Pay", Box(50, 20, 100, 60), false), UiText("Cut off title in full", Box(0, 100, 90, 120), false))
        assertEquals(listOf("Pay", "Cut off title in full"), TextModel.elements(ui).map { it.text })
    }
    @Test fun touchPicksSmallestThenNearest() {
        val items = listOf(Item("big", Box(0, 0, 500, 500), 0, 0), Item("small", Box(10, 10, 60, 30), 1, 1), Item("far", Box(600, 0, 650, 20), 2, 2))
        assertEquals(1, TextModel.hit(items, 20, 20, 30))
        assertEquals(2, TextModel.hit(items, 590, 10, 30))
        assertEquals(-1, TextModel.hit(items, 900, 900, 30))
        assertTrue(TextModel.nearest(items, 595, 25, 30) == 2)
    }
}
