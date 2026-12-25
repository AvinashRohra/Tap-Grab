package app.tapgrab

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.widget.Magnifier
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A still picture whose text can be selected like text in any app: one highlight that flows
 * across lines, with two handles that move letter by letter.
 * Tap a word (or a whole phone number or link), drag across text, double tap a paragraph,
 * two fingers to zoom and move, tap an empty spot to clear.
 */
@SuppressLint("ViewConstructor")
class SelectView(context: Context, private val bitmap: Bitmap) : View(context) {
    var onChange: () -> Unit = {}
    /** Screen height (0..1) of the last touch, so the toolbar can move out of the way. */
    var lastTouchY = 0f
        private set

    var items: List<Item> = emptyList()
        private set
    private var found: List<Entity> = emptyList()

    private var from: Caret? = null
    private var to: Caret? = null
    /** What is selected, with the first and last word cut to the chosen letter. */
    private var chosen: Map<Int, Item> = emptyMap()
    private var exact = false

    private val m = Matrix()
    private val inv = Matrix()
    private var fit = 1f
    private val pic = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dim = 0x40000000
    private val lineGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2EFFFFFF }
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x7033B58C }
    private val knobFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0E8C68.toInt() }
    private val stem = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0E8C68.toInt(); strokeWidth = context.dp(2).toFloat() }
    private val knobEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = context.dp(2).toFloat()
    }
    private val knobR = context.dp(9).toFloat()
    private val rf = RectF()
    private val pt = FloatArray(2)
    private var lineBoxes: Map<Int, Box> = emptyMap()

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val lens = Magnifier.Builder(this).build()
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var multi = false
    private var anchorWord = -1
    private var fixed: Caret? = null // the end that stays put while a handle is dragged
    private var grabDx = 0f
    private var grabDy = 0f
    private var before: Pair<Caret?, Caret?> = null to null

    init {
        contentDescription = "Captured screen. Use Select all and Copy to copy its text."
    }

    fun setItems(list: List<Item>, known: List<Entity>) {
        items = list
        found = known.filter { it.kind != Kind.ADDRESS }
        lineBoxes = list.groupBy { it.line }.mapValues { e -> e.value.map { it.box }.reduce(Box::plus) }
        clear()
    }

    /** Everything except the status bar, navigation and keyboard, unless that is all there is. */
    fun selectAll() {
        val real = items.indices.filter { !items[it].noise }.ifEmpty { items.indices.toList() }
        if (real.isEmpty()) return
        exact = false
        from = Caret(real.first(), 0)
        to = Caret(real.last(), items[real.last()].text.length)
        chosen = real.associateWith { items[it] }
        changed()
    }
    fun clear() { from = null; to = null; chosen = emptyMap(); changed() }
    fun any() = chosen.isNotEmpty()
    fun count() = chosen.size
    /** True when the word is selected from its first letter to its last. */
    fun isWhole(i: Int) = chosen[i]?.let { it.text.length == items[i].text.length } ?: false
    fun chosenItems(): Collection<Item> = chosen.values
    fun first(): Item? = chosen.values.firstOrNull()
    fun text(format: Smart.Format) =
        Smart.text(items.mapIndexed { i, it -> chosen[i] ?: it }, format, exact) { it in chosen }

    private fun changed() { invalidate(); onChange() }

    private fun select(a: Caret, b: Caret, byLetter: Boolean) {
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        if (lo == from && hi == to && byLetter == exact) return
        from = lo; to = hi; exact = byLetter
        // Bars at the screen edges are not part of a selection that runs past them.
        chosen = TextModel.cut(items, lo, hi).filterKeys { it == lo.item || it == hi.item || !items[it].noise }
        changed()
    }
    private fun selectWords(a: Int, b: Int) = select(Caret(min(a, b), 0), Caret(max(a, b), items[max(a, b)].text.length), false)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        fit = min(w / bitmap.width.toFloat(), h / bitmap.height.toFloat())
        m.setScale(fit, fit)
        m.postTranslate((w - bitmap.width * fit) / 2, (h - bitmap.height * fit) / 2)
        m.invert(inv)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        c.drawBitmap(bitmap, m, pic)
        if (items.isEmpty()) return
        c.drawColor(dim)
        val rad = context.dp(4).toFloat()
        // Readable lines glow softly, as whole lines.
        for (b in lineBoxes.values) {
            rf.set(b.l - 6f, b.t - 3f, b.r + 6f, b.b + 3f)
            m.mapRect(rf)
            c.drawRoundRect(rf, rad, rad, lineGlow)
        }
        if (chosen.isEmpty()) return
        // One continuous band per line, spaces included.
        chosen.values.groupBy { it.line }.forEach { (l, on) ->
            val full = lineBoxes[l] ?: return@forEach
            rf.set(on.minOf { it.box.l }.toFloat(), full.t - 3f, on.maxOf { it.box.r }.toFloat(), full.b + 3f)
            m.mapRect(rf)
            c.drawRect(rf, highlight)
        }
        for (start in listOf(true, false)) {
            if (!edge(start)) continue
            val x = pt[0]
            val y = pt[1]
            val h = m.mapRadius(lineBoxes[items[(if (start) from else to)!!.item].line]!!.h.toFloat())
            c.drawLine(x, y - h, x, y, stem)
            val cx = x + if (start) -knobR * 0.7f else knobR * 0.7f
            c.drawCircle(cx, y + knobR, knobR, knobFill)
            c.drawCircle(cx, y + knobR, knobR, knobEdge)
        }
    }

    /** Puts the bottom of the selection's start or end on screen into [pt]. */
    private fun edge(start: Boolean): Boolean {
        val c = (if (start) from else to) ?: return false
        val it = items[c.item]
        pt[0] = it.x(c.ch).toFloat()
        pt[1] = (lineBoxes[it.line] ?: it.box).b + 3f
        m.mapPoints(pt)
        return true
    }

    private fun toImage(x: Float, y: Float): Pair<Int, Int> {
        pt[0] = x; pt[1] = y
        inv.mapPoints(pt)
        return pt[0].toInt() to pt[1].toInt()
    }

    private fun wordAt(x: Float, y: Float): Int {
        val (ix, iy) = toImage(x, y)
        return TextModel.wordAt(items, ix, iy, inv.mapRadius(context.dp(16).toFloat()).toInt())
    }

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (multi) return true
            val i = wordAt(e.x, e.y)
            if (i < 0) { clear(); return true }
            val whole = found.filter { i in it.items }.minByOrNull { it.kind.ordinal }
            if (whole != null) selectWords(whole.items.first, whole.items.last) else selectWords(i, i)
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val i = wordAt(e.x, e.y)
            if (i >= 0 && !multi) {
                val block = items.indices.filter { items[it].block == items[i].block }
                selectWords(block.first(), block.last())
            }
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            val i = wordAt(e.x, e.y)
            if (i < 0 || multi || dragging || fixed != null) return
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            selectWords(i, i)
            anchorWord = i // keep holding and drag to extend
        }
    })

    private var focusX = 0f
    private var focusY = 0f
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            focusX = d.focusX; focusY = d.focusY
            return true
        }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val now = m.mapRadius(1f)
            val k = (now * d.scaleFactor).coerceIn(fit, fit * 8) / now
            m.postScale(k, k, d.focusX, d.focusY)
            m.postTranslate(d.focusX - focusX, d.focusY - focusY)
            focusX = d.focusX; focusY = d.focusY
            clamp()
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    /** Keeps the picture near the screen, with spare room to slide text out from under the toolbar. */
    private fun clamp() {
        rf.set(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        m.mapRect(rf)
        val spare = height * 0.35f
        fun shift(lo: Float, hi: Float, size: Float, extra: Float): Float {
            val gap = max(0f, size - (hi - lo)) / 2
            return when {
                lo > gap + extra -> gap + extra - lo
                hi < size - gap - extra -> size - gap - extra - hi
                else -> 0f
            }
        }
        m.postTranslate(shift(rf.left, rf.right, width.toFloat(), 0f), shift(rf.top, rf.bottom, height.toFloat(), spare))
        m.invert(inv)
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = e.x; downY = e.y
            multi = false; dragging = false; anchorWord = -1
            before = from to to
            grabHandle(e.x, e.y)
        }
        taps.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                val (a, b) = before
                if (dragging) { if (a != null && b != null) select(a, b, exact) else clear() }
                multi = true; dragging = false; fixed = null
                lens.dismiss()
            }
            MotionEvent.ACTION_MOVE -> if (!multi && items.isNotEmpty()) {
                if (!dragging && hypot(e.x - downX, e.y - downY) > slop) dragging = true
                if (dragging) drag(e.x, e.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                fixed = null
                lens.dismiss()
                lastTouchY = if (height > 0) e.y / height else 0f
                changed()
            }
        }
        return true
    }

    private fun grabHandle(x: Float, y: Float) {
        fixed = null
        if (chosen.isEmpty()) return
        var nearest = context.dp(26).toFloat()
        for (start in listOf(false, true)) {
            edge(start)
            val d = hypot(pt[0] - x, pt[1] + knobR - y)
            if (d < nearest) {
                nearest = d
                fixed = if (start) to else from
                grabDx = pt[0] - x
                grabDy = pt[1] - m.mapRadius(items[(if (start) from else to)!!.item].box.h / 2f) - y
            }
        }
    }

    private fun drag(x: Float, y: Float) {
        val keep = fixed
        val was = from to to
        if (keep != null) {
            // Letter by letter, measured from the text rather than from under the finger.
            val (ix, iy) = toImage(x + grabDx, y + grabDy)
            val c = TextModel.caretAt(items, ix, iy) ?: return
            if (c != keep) select(keep, c, true)
            lens.show(x + grabDx, y + grabDy)
        } else {
            if (anchorWord < 0) {
                val (ax, ay) = toImage(downX, downY)
                anchorWord = TextModel.caretAt(items, ax, ay)?.item ?: return
            }
            val (ix, iy) = toImage(x, y)
            val c = TextModel.caretAt(items, ix, iy) ?: return
            selectWords(anchorWord, c.item)
        }
        if (was != (from to to)) performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
    }
}
