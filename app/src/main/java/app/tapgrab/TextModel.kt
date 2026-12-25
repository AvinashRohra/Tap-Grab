package app.tapgrab

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Pure Kotlin (no Android classes), so it can be unit tested on a computer. */
data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
    val area get() = max(0, w).toLong() * max(0, h)
    fun has(x: Int, y: Int) = x in l until r && y in t until b
    fun contains(o: Box) = o.l >= l && o.t >= t && o.r <= r && o.b <= b
    fun hits(o: Box) = l < o.r && o.l < r && t < o.b && o.t < b
    fun overlap(o: Box): Long =
        max(0, min(r, o.r) - max(l, o.l)).toLong() * max(0, min(b, o.b) - max(t, o.t))
    operator fun plus(o: Box) = Box(min(l, o.l), min(t, o.t), max(r, o.r), max(b, o.b))
}

/**
 * One selectable piece of text. [line] and [block] only group neighbours.
 * [edges]: where each character ends across the word, when known; used to select part of a word.
 * [noise]: status bar, navigation or keyboard. [full]: the whole text when the screen cuts it off with "…".
 */
data class Item(val text: String, val box: Box, val line: Int, val block: Int, val noise: Boolean = false, val full: String? = null, val edges: List<Int>? = null) {
    /** Horizontal position of the caret before character [i]. */
    fun x(i: Int): Int = when {
        i <= 0 -> box.l
        i >= text.length -> box.r
        edges != null && edges.size == text.length -> edges[i - 1]
        else -> box.l + box.w * i / text.length
    }
}

/** A place between two characters. */
data class Caret(val item: Int, val ch: Int) : Comparable<Caret> {
    override fun compareTo(other: Caret) = compareValuesBy(this, other, { it.item }, { it.ch })
}

data class OcrLine(val words: List<Pair<String, Box>>, val edges: List<List<Int>?> = emptyList()) {
    val box: Box get() = words.map { it.second }.reduce(Box::plus)
}
data class OcrBlock(val lines: List<OcrLine>) {
    val box: Box get() = lines.map { it.box }.reduce(Box::plus)
    val text: String get() = lines.joinToString(" ") { l -> l.words.joinToString(" ") { it.first } }
}

/** Text an app exposes through accessibility. [isLabel]: a description, not drawn text. */
data class UiText(val text: String, val box: Box, val isLabel: Boolean)

object TextModel {
    private fun isDevanagari(c: Char) = c in '\u0900'..'\u097F'

    /** Keeps Hindi/Marathi blocks from the Devanagari model, everything else from the Latin one. */
    fun mergeScripts(latin: List<OcrBlock>, deva: List<OcrBlock>): List<OcrBlock> {
        val hindi = deva.filter { b ->
            val letters = b.text.count { it.isLetter() }
            val d = b.text.count(::isDevanagari)
            d >= 2 && d * 5 >= letters
        }
        if (hindi.isEmpty()) return latin
        val taken = hindi.flatMap { it.lines }.map { it.box }
        val rest = latin.mapNotNull { b ->
            val keep = b.lines.filter { l ->
                val lb = l.box
                taken.sumOf { it.overlap(lb) } * 5 < lb.area * 2
            }
            if (keep.isEmpty()) null else OcrBlock(keep)
        }
        return hindi + rest
    }

    /** Top to bottom; blocks sharing a row go left to right. */
    fun <T> readingOrder(items: List<T>, box: (T) -> Box): List<T> {
        val rows = mutableListOf<Pair<Box, MutableList<T>>>()
        for (it in items.sortedBy { box(it).t }) {
            val b = box(it)
            val row = rows.lastOrNull()
            // Same row when either centre falls inside the other's height.
            if (row != null && (b.cy in row.first.t..row.first.b && row.first.cy in b.t..b.b)) row.second += it
            else rows += b to mutableListOf(it)
        }
        return rows.flatMap { r -> r.second.sortedBy { box(it).l } }
    }

    /**
     * OCR knows where each word is; the app knows exactly how it is spelled. This combines them:
     * OCR words inside a text element take that element's spelling, and elements OCR could
     * not read (low contrast, scripts like Tamil or Bengali) are added whole.
     */
    fun words(ocr: List<OcrBlock>, ui: List<UiText>, bars: List<Box> = emptyList()): List<Item> {
        class W(var text: String, var box: Box, val line: Int, val block: Int, var drop: Boolean = false, var full: String? = null, var edges: List<Int>? = null)

        val words = mutableListOf<W>()
        var line = 0
        ocr.forEachIndexed { bi, b ->
            b.lines.forEach { l -> l.words.forEachIndexed { k, it -> words += W(it.first, it.second, line, bi, edges = l.edges.getOrNull(k)) }; line++ }
        }
        val owner = arrayOfNulls<UiText>(words.size)
        words.forEachIndexed { i, w ->
            owner[i] = ui.filter { it.box.has(w.box.cx, w.box.cy) }.minByOrNull { it.box.area }
        }
        val extra = mutableListOf<UiText>()
        for (u in ui) {
            val mine = words.indices.filter { owner[it] === u }.map { words[it] }
            val tokens = tokens(u.text)
            if (tokens.isEmpty()) continue
            val (match, joined) = align(mine.map { it.text }, tokens)
            val matched = match.count { it.isNotEmpty() }
            val foreign = !u.isLabel && !ocrCanRead(u.text)
            if (foreign && matched * 2 < tokens.size) {
                mine.forEach { it.drop = true }
                extra += u
                continue
            }
            val cut = mine.lastOrNull()?.text?.let { it.endsWith("…") || it.endsWith("..") } == true
            if (cut && !u.isLabel && matched > 0 && tokens.size > mine.size) mine.forEach { it.full = u.text.trim() }
            mine.forEachIndexed { i, w ->
                if (match[i].isEmpty()) return@forEachIndexed
                val t = match[i].joinToString(" ") { tokens[it] }
                if (i in joined && mine[i + 1].line == w.line) {
                    // Recognition split one word in two: put it back together.
                    w.box = w.box + mine[i + 1].box
                    w.edges = null
                    mine[i + 1].drop = true
                    w.text = t
                } else if (i !in joined && (i == 0 || (i - 1) !in joined)) {
                    if (t.length != w.text.length) w.edges = null
                    w.text = t
                }
            }
            if (mine.isEmpty() && !u.isLabel) {
                val covered = ui.any { it !== u && !it.isLabel && it.box != u.box && u.box.contains(it.box) } ||
                    words.any { u.box.has(it.box.cx, it.box.cy) } ||
                    extra.any { it.text == u.text && it.box.hits(u.box) }
                if (!covered) extra += u
            }
        }
        // Regroup everything into blocks in reading order, renumbering lines.
        val groups = words.filter { !it.drop }.groupBy { it.block }.values
            .toList() +
            extra.map { listOf(W(it.text.trim(), it.box, 0, -1)) }
        val out = mutableListOf<Item>()
        var ln = 0
        readingOrder(groups) { g -> g.map { it.box }.reduce(Box::plus) }.forEachIndexed { bi, g ->
            g.groupBy { it.line }.values.forEach { l ->
                l.sortedBy { it.box.l }.forEach { w -> out += Item(w.text, w.box, ln, bi, bars.any { it.has(w.box.cx, w.box.cy) }, w.full, w.edges) }
                ln++
            }
        }
        return out
    }

    /**
     * The caret position closest to (x, y): first the closest line, then the closest letter on it.
     * Works anywhere on screen, like selecting text in a normal app.
     */
    fun caretAt(items: List<Item>, x: Int, y: Int): Caret? {
        val line = lineAt(items, x, y) ?: return null
        var best: Caret? = null
        var gap = Int.MAX_VALUE
        for (i in line) for (c in 0..items[i].text.length) {
            val d = abs(items[i].x(c) - x)
            if (d < gap) { gap = d; best = Caret(i, c) }
        }
        return best
    }

    /** The word at (x, y), or -1 when that is further than [slop] from any text. */
    fun wordAt(items: List<Item>, x: Int, y: Int, slop: Int): Int {
        val line = lineAt(items, x, y) ?: return -1
        val i = line.minByOrNull { max(0, max(items[it].box.l - x, x - items[it].box.r)) }!!
        val b = items[i].box
        return if (max(b.l - x, x - b.r) <= slop && max(b.t - y, y - b.b) <= slop) i else -1
    }

    private fun lineAt(items: List<Item>, x: Int, y: Int): IntRange? {
        var best: IntRange? = null
        var gap = Long.MAX_VALUE
        var i = 0
        while (i < items.size) {
            var e = i
            var b = items[i].box
            while (e + 1 < items.size && items[e + 1].line == items[i].line) { e++; b += items[e].box }
            val dx = max(0, max(b.l - x, x - b.r)).toLong()
            val dy = max(0, max(b.t - y, y - b.b)).toLong()
            // Up and down count more than sideways, so a drag past the end of a line stays on it.
            val d = dx + dy * 4
            if (d < gap) { gap = d; best = i..e }
            i = e + 1
        }
        return best
    }

    /** The items between two carets, with the first and last cut to the chosen letters. */
    fun cut(items: List<Item>, from: Caret, to: Caret): Map<Int, Item> {
        val out = LinkedHashMap<Int, Item>()
        for (i in from.item..to.item) {
            val it = items[i]
            val a = if (i == from.item) from.ch else 0
            val b = if (i == to.item) to.ch else it.text.length
            if (a >= b) continue
            out[i] = if (a == 0 && b == it.text.length) it
                else it.copy(text = it.text.substring(a, b).trim(), box = Box(it.x(a), it.box.t, it.x(b), it.box.b), edges = null)
        }
        return out.filterValues { it.text.isNotEmpty() }
    }

    internal fun tokens(s: String) = s.split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Scripts covered by the bundled OCR models. */
    private fun ocrCanRead(s: String): Boolean {
        val letters = s.filter { it.isLetter() }
        if (letters.isEmpty()) return true
        val ok = letters.count { isDevanagari(it) || Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }
        return ok * 2 >= letters.length
    }

    /**
     * Matches OCR words to the app's own words, in order. Recognition sometimes splits one word in two
     * or runs two together, so both are allowed. Returns the matching words for each OCR word, and
     * which OCR words form one word with the next.
     */
    internal fun align(ocr: List<String>, tok: List<String>): Pair<List<List<Int>>, Set<Int>> {
        val res = MutableList(ocr.size) { emptyList<Int>() }
        val joined = mutableSetOf<Int>()
        val n = ocr.size
        val m = tok.size
        if (n == 0 || m == 0 || n.toLong() * m > 300_000) return res to joined
        fun score(a: String, b: String) = similarity(a, b).let { if (it >= 0.6f) it else -1f }
        val dp = Array(n + 2) { FloatArray(m + 2) }
        val how = Array(n + 1) { ByteArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            var v = dp[i + 1][j]
            var h = 1
            if (dp[i][j + 1] > v) { v = dp[i][j + 1]; h = 2 }
            val one = score(ocr[i], tok[j])
            if (one > 0 && one + dp[i + 1][j + 1] >= v) { v = one + dp[i + 1][j + 1]; h = 3 }
            if (one < 1f) {
                if (i + 1 < n && ocr[i].length + ocr[i + 1].length <= tok[j].length + 2) {
                    val s = similarity(ocr[i] + ocr[i + 1], tok[j])
                    if (s >= 0.8f && s * 1.5f + dp[i + 2][j + 1] > v) { v = s * 1.5f + dp[i + 2][j + 1]; h = 4 }
                }
                if (j + 1 < m && tok[j].length + tok[j + 1].length <= ocr[i].length + 2) {
                    val s = similarity(ocr[i], tok[j] + tok[j + 1])
                    if (s >= 0.8f && s * 1.5f + dp[i + 1][j + 2] > v) { v = s * 1.5f + dp[i + 1][j + 2]; h = 5 }
                }
            }
            dp[i][j] = v
            how[i][j] = h.toByte()
        }
        var i = 0
        var j = 0
        while (i < n && j < m) when (how[i][j].toInt()) {
            1 -> i++
            2 -> j++
            3 -> { res[i] = listOf(j); i++; j++ }
            4 -> { res[i] = listOf(j); res[i + 1] = listOf(j); joined += i; i += 2; j++ }
            else -> { res[i] = listOf(j, j + 1); i++; j += 2 }
        }
        return res to joined
    }

    internal fun similarity(a: String, b: String): Float {
        if (a == b) return 1f
        val longest = max(a.length, b.length)
        if (longest > 200 || abs(a.length - b.length) > longest * 0.4) return 0f
        var prev = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val cur = IntArray(b.length + 1)
            cur[0] = i + 1
            for (j in b.indices) cur[j + 1] = min(min(cur[j], prev[j + 1]) + 1, prev[j] + if (a[i] == b[j]) 0 else 1)
            prev = cur
        }
        return 1f - prev[b.length].toFloat() / longest
    }
}
