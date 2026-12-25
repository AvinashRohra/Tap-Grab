package app.tapgrab

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Joins the text of overlapping screens of one scrolling page.
 * It works out how far the page moved from lines both screens show, so repeated text such as
 * "Reply" or "Like" is kept, while toolbars that stay put are not copied again and again.
 */
class LongPage {
    enum class Step { ADDED, SAME, NOTHING_NEW }

    private class Line(val items: List<Item>, var block: Int) {
        val box = items.map { it.box }.reduce(Box::plus)
        val key = items.joinToString("") { it.text }.lowercase().filter { it.isLetterOrDigit() }
        var fixed = false
    }
    private class Kept(val line: Line, val shift: Int, val block: Int, val firstScreen: Boolean) {
        val cy get() = line.box.cy + shift
    }

    private var prev: List<Line> = emptyList()
    private var offset = 0
    private var top = 0
    private var bottom = 0
    private var blocks = 0
    private var lowest = 0  // furthest down the page has been, and furthest up
    private var highest = 0
    private val bars = mutableListOf<Line>()
    private var started = false
    private val kept = mutableListOf<Kept>()

    /** [expected]: how far the page was asked to move, used only to settle ties. */
    @Synchronized
    fun add(screen: List<Item>, expected: Int = 0): Step {
        val cur = screen.filter { !it.noise }.groupBy { it.line }.values.map { Line(it, it.first().block) }
        if (cur.isEmpty()) return Step.SAME
        if (!started) {
            started = true
            blocks = cur.maxOf { it.block } + 1
            cur.forEach { kept += Kept(it, 0, it.block, true) }
            top = cur.minOf { it.box.t }
            bottom = cur.maxOf { it.box.b }
            prev = cur
            return Step.ADDED
        }

        // Every pair of equal lines votes for how far the page moved.
        val byKey = prev.filter { it.key.length >= 2 }.groupBy { it.key }
        val votes = HashMap<Int, Int>()
        var still = 0
        for (b in cur) for (a in byKey[b.key].orEmpty()) {
            if (abs(a.box.l - b.box.l) > 40) continue
            val d = a.box.cy - b.box.cy
            val w = min(b.key.length, 40)
            if (abs(d) <= 4) still += w else votes[d] = (votes[d] ?: 0) + w
        }
        fun near(d: Int) = (-4..4).sumOf { votes[d + it] ?: 0 }
        val best = votes.keys.maxWithOrNull(compareBy({ near(it) }, { if (expected == 0) 0 else -abs(it - expected) }, { votes[it]!! }))
        val moved = best?.let(::near) ?: 0
        val total = cur.sumOf { min(it.key.length, 40) }
        val same = still * 10 >= total * 6 && moved <= still
        if (same) return Step.SAME

        // Lines that did not move while the rest did are toolbars or sticky headers.
        val shift = if (best != null && moved >= 6) best else null
        val screenTop = min(cur.minOf { it.box.t }, prev.minOf { it.box.t })
        val tall = max(cur.maxOf { it.box.b }, prev.maxOf { it.box.b }) - screenTop
        for (b in cur) for (a in byKey[b.key].orEmpty())
            if (abs(a.box.cy - b.box.cy) <= 4 && abs(a.box.l - b.box.l) <= 40) {
                // A repeated line like "Reply" can land where another one just was. If it also moved with the page, it is content.
                val cameFrom = shift != null && prev.any { abs(it.box.cy - shift - b.box.cy) <= 8 && alike(it, b) }
                val wentTo = shift != null && cur.any { abs(it.box.cy + shift - a.box.cy) <= 8 && alike(it, a) }
                // Bars sit at the edges; in the middle, a match is a coincidence.
                val edge = b.box.cy < screenTop + tall / 4 || b.box.cy > screenTop + tall * 3 / 4
                if ((edge || shift == null) && !cameFrom && !wentTo) { a.fixed = true; b.fixed = true }
            }
        // A bar stays a bar even when it is misread once.
        cur.filter { it.fixed && bars.none { b -> b.key == it.key } }.forEach { bars += it }
        for (l in cur) if (!l.fixed && bars.any { abs(it.box.cy - l.box.cy) <= 4 && abs(it.box.l - l.box.l) <= 10 && TextModel.similarity(it.key, l.key) >= 0.5f }) l.fixed = true
        // Keep a header once, at the start. Drop bars at the bottom.
        val middle = (cur.minOf { it.box.t } + cur.maxOf { it.box.b }) / 2
        kept.removeAll { it.line.fixed && !(it.firstScreen && it.line.box.cy < middle) }

        val live = cur.filter { !it.fixed }
        if (live.isEmpty()) return Step.SAME
        val liveTop = live.minOf { it.box.t }
        val liveBottom = live.maxOf { it.box.b }
        val names = HashMap<Int, Int>()
        if (shift != null) {
            // A paragraph that runs across two screens stays one paragraph.
            val before = kept.groupBy { it.line.key }
            for (b in live) before[b.key].orEmpty().firstOrNull { abs(it.cy - (b.box.cy + offset + shift)) <= 8 }?.let { names.putIfAbsent(b.block, it.block) }
            offset += shift
        } else offset = bottom + 40 - liveTop // jumped too far to see any overlap
        fun name(b: Line) = names.getOrPut(b.block) { blocks++ }
        prev = cur

        val movingBottom = kept.filter { !it.line.fixed }.maxOfOrNull { it.line.box.b + it.shift } ?: bottom
        bottom = min(bottom, movingBottom)
        val newTop = liveTop + offset
        val newBottom = liveBottom + offset
        val size = kept.size
        var changed = false
        if (offset > lowest) {
            lowest = offset
            // Cut in the middle of the shared part: lines at screen edges are often half hidden.
            val seam = gap(live, if (newTop < bottom) (newTop + bottom) / 2 else bottom)
            kept.removeAll { it.cy > seam && !it.line.fixed }
            live.filter { it.box.cy + offset > seam }.forEach { kept += Kept(it, offset, name(it), false) }
            changed = newBottom > bottom + 4
            bottom = max(bottom, newBottom)
        }
        if (offset < highest) {
            highest = offset
            val seam = gap(live, if (newBottom > top) (newBottom + top) / 2 else top)
            kept.removeAll { it.cy < seam && !it.line.fixed }
            live.filter { it.box.cy + offset <= seam }.forEach { kept += Kept(it, offset, name(it), false) }
            changed = newTop < top - 4
            top = min(top, newTop)
        }
        return if (changed || kept.size > size) Step.ADDED else Step.NOTHING_NEW
    }

    private fun alike(a: Line, b: Line) = abs(a.box.l - b.box.l) <= 40 && TextModel.similarity(a.key, b.key) >= 0.5f

    /** Moves a cut to the middle of the space between two lines, so no line falls on both sides or neither. */
    private fun gap(live: List<Line>, at: Int): Int {
        val c = live.map { it.box.cy + offset }.sorted()
        val i = c.indexOfFirst { it > at }
        return if (i <= 0) at else (c[i - 1] + c[i]) / 2
    }

    /** The whole page as one tall screen. [from]: a word on the first screen to start at. */
    @Synchronized
    fun items(from: Item? = null): List<Item> {
        val groups = kept.groupBy { it.block }.values.map { g -> g.sortedBy { it.cy } }
        val out = mutableListOf<Item>()
        var ln = 0
        TextModel.readingOrder(groups) { g -> g.map { k -> k.line.box.down(k.shift) }.reduce(Box::plus) }.forEachIndexed { bi, g ->
            for (k in g) {
                for (i in k.line.items) {
                    val b = i.box.down(k.shift)
                    if (from != null) {
                        val sameLine = from.box.cy in b.t..b.b
                        if (if (sameLine) b.r <= from.box.l else b.cy < from.box.cy) continue
                    }
                    out += Item(i.text, b, ln, bi, full = i.full)
                }
                ln++
            }
        }
        return out
    }

    private fun Box.down(d: Int) = Box(l, t + d, r, b + d)
}
