package app.tapgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Scrolls through made-up pages and checks the joined text against the original. */
class LongPageTest {
    private val rnd = Random(11)
    private val vocab = "river morning people important under light copy screen phone water small every about with information street table quiet garden window".split(" ")
    private class L(val text: String, val y: Int, val block: Int)

    private fun page(n: Int, repeats: Boolean): List<L> {
        var y = 200
        val out = mutableListOf<L>()
        for (b in 0 until n) {
            repeat(rnd.nextInt(1, 6)) { out += L(List(rnd.nextInt(3, 8)) { vocab.random(rnd) }.joinToString(" "), y, b); y += 50 }
            if (repeats) { out += L("Like Reply Share", y, 1000 + b); y += 50 }
            y += 40
        }
        return out
    }
    private fun items(text: String, y: Int, line: Int, block: Int): List<Item> {
        var x = 40
        return text.split(" ").map { w -> Item(w, Box(x, y, x + w.length * 18, y + 36), line, block).also { x += (w.length + 1) * 18 } }
    }

    /** What the phone shows at [scroll]: half-hidden edge lines read badly, bars stay put. */
    private fun view(p: List<L>, scroll: Int, h: Int, bars: Boolean, noisy: Boolean): List<Item> {
        val lo = if (bars) 150 else 0
        val hi = if (bars) h - 150 else h
        val out = mutableListOf<Item>()
        var n = 0
        if (bars) out += items("Inbox Search Menu", 60, n++, 9000)
        val shown = p.filter { it.y - scroll + 36 > lo && it.y - scroll < hi }
        val ids = shown.map { it.block }.distinct()
        for (l in shown) {
            val y = l.y - scroll
            val cut = y < lo || y + 36 > hi
            val t = if (cut || (noisy && rnd.nextInt(25) == 0)) l.text.replace('e', 'c').replace('i', 'l').replace('o', '0') else l.text
            out += items(t, y + if (noisy) rnd.nextInt(-1, 2) else 0, n++, ids.indexOf(l.block))
        }
        if (bars) out += items("Home Explore Profile", h - 80, n++, 9001)
        return out
    }
    private fun text(i: List<Item>) = Smart.text(i, Smart.Format.LINES) { true }

    @Test fun joinsPagesOfEveryShape() {
        var n = 0
        val bad = mutableListOf<String>()
        for (bars in listOf(false, true)) for (repeats in listOf(false, true)) repeat(700) {
            n++
            val p = page(rnd.nextInt(10, 40), repeats)
            val h = rnd.nextInt(1400, 2600)
            val end = maxOf(0, p.last().y + 100 - h + if (bars) 150 else 0)
            val long = LongPage()
            var s = 0
            long.add(view(p, 0, h, bars, false))
            while (s < end) {
                val step = (h * (0.3 + rnd.nextDouble() * 0.3)).toInt()
                s = minOf(end, s + step)
                long.add(view(p, s, h, bars, false), step)
                if (rnd.nextInt(5) == 0) assertEquals(LongPage.Step.SAME, long.add(view(p, s, h, bars, false), step))
            }
            val want = (if (bars) listOf("Inbox Search Menu") else emptyList<String>()) + p.map { it.text }
            val got = text(long.items()).lines().filter { it != "Home Explore Profile" || end > 0 }
            if (end > 8 && got != want) bad += "bars=$bars repeats=$repeats h=$h want ${want.size} got ${got.size}; first difference: ${want.zip(got).firstOrNull { it.first != it.second }}"
        }
        println("scrolling: $n pages, ${bad.size} wrong")
        assertTrue("${bad.size} of $n\n" + bad.take(12).joinToString("\n"), bad.isEmpty())
    }

    @Test fun scrollingByHandUpAndDown() {
        repeat(800) {
            val p = page(30, true)
            val h = 1800
            val end = p.last().y + 100 - h
            if (end < 1500) return@repeat
            var s = end / 2
            var lo = s
            var hi = s
            val long = LongPage()
            long.add(view(p, s, h, false, false))
            repeat(25) { _ ->
                s = (s + rnd.nextInt(-900, 901)).coerceIn(0, end)
                lo = minOf(lo, s); hi = maxOf(hi, s)
                long.add(view(p, s, h, false, false))
            }
            // Lines cut off at the very ends of what was seen can be misread, so leave those out.
            val want = p.filter { it.y >= lo && it.y + 36 <= hi + h }.map { it.text }
            val got = text(long.items()).lines()
            val at = (0..got.size - minOf(want.size, got.size)).minByOrNull { o -> want.indices.count { got.getOrNull(o + it) != want[it] } }!!
            assertTrue("want ${want.size} got ${got.size}, page $lo..${hi + h}: " + want.indices.filter { got.getOrNull(at + it) != want[it] }.take(4).map { "$it ${want[it]} / ${got.getOrNull(at + it)}" }, got.joinToString("\n").contains(want.joinToString("\n")))
            assertTrue(got.size <= want.size + 2)
        }
    }

    @Test fun misreadLinesDoNotDuplicateOrLoseText() {
        repeat(500) {
            val p = page(30, true)
            val h = 2000
            val end = p.last().y + 100 - h + 150
            if (end <= 0) return@repeat
            val long = LongPage()
            var s = 0
            long.add(view(p, 0, h, true, true))
            while (s < end) { s = minOf(end, s + 900); long.add(view(p, s, h, true, true), 900) }
            val got = text(long.items()).lines()
            assertEquals("h=$h end=$end; missing " + p.map { it.text }.filter { w -> got.none { TextModel.similarity(it, w) > 0.6f } } + " tail " + got.takeLast(3), p.size + 1, got.size)
        }
    }

    @Test fun paragraphAcrossTwoScreensStaysWhole() {
        val words = List(120) { vocab.random(rnd) }
        val lines = words.chunked(6).mapIndexed { i, w -> L(w.joinToString(" "), 100 + i * 50, 0) }
        val long = LongPage()
        for (s in listOf(0, 300, 600)) long.add(view(lines, s, 600, false, false), 300)
        val i = long.items()
        assertEquals(1, i.map { it.block }.distinct().size)
        assertEquals(words, i.map { it.text })
    }

    @Test fun bigJumpStillAddsEverything() {
        val p = page(20, false)
        val long = LongPage()
        long.add(view(p, 0, 700, true, false))
        long.add(view(p, 1500, 700, true, false))
        val got = text(long.items()).lines()
        assertEquals(1, got.count { it == "Inbox Search Menu" })
        assertTrue(p.filter { it.y - 1500 in 150..500 }.all { it.text in got })
    }

    @Test fun startsAtTheChosenWord() {
        val p = page(20, false)
        val first = view(p, 0, 1500, false, false)
        val long = LongPage()
        long.add(first)
        long.add(view(p, 700, 1500, false, false), 700)
        val from = first.first { it.line == 3 && it.text == first.filter { f -> f.line == 3 }[1].text }
        assertEquals(p[3].text.substringAfter(" "), text(long.items(from)).lines().first())
    }
}
