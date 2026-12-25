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

/** One selectable piece of text. [line] and [block] only group neighbours. */
data class Item(val text: String, val box: Box, val line: Int, val block: Int)

data class OcrLine(val words: List<Pair<String, Box>>) {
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
    fun words(ocr: List<OcrBlock>, ui: List<UiText>): List<Item> {
        class W(var text: String, val box: Box, val line: Int, val block: Int, var drop: Boolean = false)

        val words = mutableListOf<W>()
        var line = 0
        ocr.forEachIndexed { bi, b ->
            b.lines.forEach { l -> l.words.forEach { words += W(it.first, it.second, line, bi) }; line++ }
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
            val match = align(mine.map { it.text }, tokens)
            val matched = match.count { it >= 0 }
            val foreign = !u.isLabel && !ocrCanRead(u.text)
            if (foreign && matched * 2 < tokens.size) {
                mine.forEach { it.drop = true }
                extra += u
                continue
            }
            mine.forEachIndexed { i, w -> if (match[i] >= 0) w.text = tokens[match[i]] }
            if (mine.isEmpty() && !u.isLabel) {
                val covered = ui.any { it !== u && !it.isLabel && it.box != u.box && u.box.contains(it.box) } ||
                    words.any { u.box.has(it.box.cx, it.box.cy) } ||
                    extra.any { it.text == u.text && it.box.hits(u.box) }
                if (!covered) extra += u
            }
        }
        // Regroup everything into blocks in reading order, renumbering lines.
        val groups = words.filter { !it.drop }.groupBy { it.block }.values
            .map { g -> g.map { Triple(it.text, it.box, it.line) } } +
            extra.map { listOf(Triple(it.text.trim(), it.box, 0)) }
        val out = mutableListOf<Item>()
        var ln = 0
        readingOrder(groups) { g -> g.map { it.second }.reduce(Box::plus) }.forEachIndexed { bi, g ->
            g.groupBy { it.third }.values.forEach { l ->
                l.forEach { out += Item(it.first, it.second, ln, bi) }
                ln++
            }
        }
        return out
    }

    /** Whole buttons, labels and text fields, including text cut off with "…". */
    fun elements(ui: List<UiText>): List<Item> {
        val seen = HashSet<Pair<String, Box>>()
        val list = ui.filter { it.text.isNotBlank() && seen.add(it.text.trim() to it.box) }
            // Skip a container that only repeats what an element inside it says.
            .let { all -> all.filter { u -> all.none { it !== u && it.box != u.box && u.box.contains(it.box) && u.text.trim() == it.text.trim() } } }
        return readingOrder(list) { it.box }.mapIndexed { i, u -> Item(u.text.trim(), u.box, i, i) }
    }

    /** Item under the finger; the smallest wins, otherwise the nearest within [slop]. */
    fun hit(items: List<Item>, x: Int, y: Int, slop: Int): Int {
        var best = -1
        var bestArea = Long.MAX_VALUE
        items.forEachIndexed { i, it -> if (it.box.has(x, y) && it.box.area < bestArea) { best = i; bestArea = it.box.area } }
        return if (best >= 0) best else nearest(items, x, y, slop)
    }

    fun nearest(items: List<Item>, x: Int, y: Int, slop: Int): Int {
        var best = -1
        var bestD = Int.MAX_VALUE
        items.forEachIndexed { i, it ->
            val dx = max(0, max(it.box.l - x, x - it.box.r))
            val dy = max(0, max(it.box.t - y, y - it.box.b))
            // Vertical distance counts more, so a drag stays on its line.
            if (dx <= slop && dy <= slop && dx + dy * 3 < bestD) { best = i; bestD = dx + dy * 3 }
        }
        return best
    }

    /** Selected items as text. [flow] joins wrapped lines inside a paragraph. */
    fun join(items: List<Item>, on: (Int) -> Boolean, flow: Boolean): String {
        val sb = StringBuilder()
        var prev: Item? = null
        items.forEachIndexed { i, it ->
            if (!on(i)) return@forEachIndexed
            val p = prev
            if (p != null) {
                val sameLine = p.line == it.line
                val sameBlock = p.block == it.block
                if (flow && sameBlock && !sameLine && p.text.length > 1 && p.text.endsWith("-") && it.text.firstOrNull()?.isLowerCase() == true) {
                    sb.setLength(sb.length - 1) // re-join a hyphenated word
                } else sb.append(if (sameLine || (flow && sameBlock)) " " else "\n")
            }
            sb.append(it.text)
            prev = it
        }
        return sb.toString()
    }

    internal fun tokens(s: String) = s.split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Scripts covered by the bundled OCR models. */
    private fun ocrCanRead(s: String): Boolean {
        val letters = s.filter { it.isLetter() }
        if (letters.isEmpty()) return true
        val ok = letters.count { isDevanagari(it) || Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }
        return ok * 2 >= letters.length
    }

    /** For each OCR word, the index of the matching token in order, or -1. */
    internal fun align(ocr: List<String>, tok: List<String>): IntArray {
        val res = IntArray(ocr.size) { -1 }
        val n = ocr.size
        val m = tok.size
        if (n == 0 || m == 0 || n.toLong() * m > 300_000) return res
        val sim = Array(n) { i -> FloatArray(m) { j -> similarity(ocr[i], tok[j]) } }
        val dp = Array(n + 1) { FloatArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            val take = if (sim[i][j] >= 0.6f) sim[i][j] + dp[i + 1][j + 1] else -1f
            dp[i][j] = max(take, max(dp[i + 1][j], dp[i][j + 1]))
        }
        var i = 0
        var j = 0
        while (i < n && j < m) {
            val take = if (sim[i][j] >= 0.6f) sim[i][j] + dp[i + 1][j + 1] else -1f
            when {
                take >= 0 && take >= dp[i][j] - 1e-4f -> { res[i] = j; i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return res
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
