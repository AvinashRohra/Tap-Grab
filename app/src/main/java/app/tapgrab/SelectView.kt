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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A still picture with selectable text on top.
 * Tap a word (or a whole phone number, link or code); drag across words; drag the round handles to adjust; drag from an empty spot for a box; double tap a paragraph;
 * hold for a line; two fingers to zoom and move.
 */
@SuppressLint("ViewConstructor")
class SelectView(context: Context, private val bitmap: Bitmap) : View(context) {
    var onChange: () -> Unit = {}
    /** Screen height (0..1) of the last touch, so the toolbar can move out of the way. */
    var lastTouchY = 0f
        private set

    var items: List<Item> = emptyList()
        private set
    /** Recognised things, so one tap takes all the words of a phone number or link. */
    private var found: List<Entity> = emptyList()
    private var on = BooleanArray(0)

    private val m = Matrix()
    private val inv = Matrix()
    private var fit = 1f
    private val pic = Paint(Paint.FILTER_BITMAP_FLAG)
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4DB9F6E0 }
    private val hintEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99087A5B.toInt(); style = Paint.Style.STROKE; strokeWidth = context.dp(1).toFloat()
    }
    private val chosen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8012B886.toInt() }
    private val chosenEdge = Paint(hintEdge).apply { color = 0xFF087A5B.toInt(); strokeWidth = context.dp(2).toFloat() }
    private val boxPaint = Paint(hintEdge).apply { color = Color.WHITE; strokeWidth = context.dp(2).toFloat() }
    private val rf = RectF()
    private val pt = FloatArray(2)

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var anchor = -1
    private var last = -1
    private var dragging = false
    private var multi = false
    private var resizing = false
    private var handled = false
    private var before = BooleanArray(0)
    private var band: RectF? = null

    init {
        contentDescription = "Captured screen. Use the All and Copy buttons to copy its text."
    }

    fun setItems(list: List<Item>, known: List<Entity> = emptyList()) {
        items = list
        found = known.filter { it.kind != Kind.ADDRESS }
        on = BooleanArray(list.size)
        anchor = -1
        dragging = false
        band = null
        changed()
    }

    /** Everything except the status bar, navigation and keyboard, unless that is all there is. */
    fun selectAll() {
        val real = items.any { !it.noise }
        items.forEachIndexed { i, it -> on[i] = !real || !it.noise }
        changed()
    }
    fun isOn(i: Int) = on.getOrElse(i) { false }
    fun clear() { on.fill(false); changed() }
    fun count() = on.count { it }
    fun text(format: Smart.Format) = Smart.text(items, format) { on[it] }

    private fun changed() { invalidate(); onChange() }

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
        val rad = context.dp(3).toFloat()
        items.forEachIndexed { i, it ->
            rf.set(it.box.l - 2f, it.box.t - 2f, it.box.r + 2f, it.box.b + 2f)
            m.mapRect(rf)
            if (!rf.intersects(0f, 0f, width.toFloat(), height.toFloat())) return@forEachIndexed
            c.drawRoundRect(rf, rad, rad, if (on[i]) chosen else hint)
            c.drawRoundRect(rf, rad, rad, if (on[i]) chosenEdge else hintEdge)
        }
        ends()?.let { (a, b) ->
            knob(a, true); c.drawCircle(pt[0], pt[1], knobR, knobFill); c.drawCircle(pt[0], pt[1], knobR, knobEdge)
            knob(b, false); c.drawCircle(pt[0], pt[1], knobR, knobFill); c.drawCircle(pt[0], pt[1], knobR, knobEdge)
        }
        band?.let { c.drawRect(it, boxPaint) }
    }

    private val knobR = context.dp(9).toFloat()
    private val knobFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF087A5B.toInt() }
    private val knobEdge = Paint(boxPaint)

    /** First and last selected word when they form one unbroken stretch; only then are there handles. */
    private fun ends(): Pair<Int, Int>? {
        val a = on.indexOfFirst { it }
        if (a < 0) return null
        val b = on.indexOfLast { it }
        for (i in a..b) if (!on[i]) return null
        return a to b
    }

    /** Puts the centre of a handle in [pt]: under the start of the first word or the end of the last. */
    private fun knob(i: Int, start: Boolean) {
        val b = items[i].box
        pt[0] = (if (start) b.l else b.r).toFloat()
        pt[1] = b.b.toFloat()
        m.mapPoints(pt)
        pt[0] += if (start) -knobR * 0.6f else knobR * 0.6f
        pt[1] += knobR * 0.9f
    }

    /** The fixed end of the selection if (x, y) is on a handle, or -1. */
    private fun grabbedKnob(x: Float, y: Float): Int {
        val (a, b) = ends() ?: return -1
        val reach = context.dp(22)
        knob(b, false)
        val db = hypot(pt[0] - x, pt[1] - y)
        knob(a, true)
        val da = hypot(pt[0] - x, pt[1] - y)
        return if (min(da, db) > reach) -1 else if (db <= da) a else b
    }

    private fun toImage(x: Float, y: Float): Pair<Int, Int> {
        pt[0] = x; pt[1] = y
        inv.mapPoints(pt)
        return pt[0].toInt() to pt[1].toInt()
    }

    private fun reach(dp: Int): Int = inv.mapRadius(context.dp(dp).toFloat()).toInt()

    private fun hit(x: Float, y: Float): Int {
        val (ix, iy) = toImage(x, y)
        return TextModel.hit(items, ix, iy, reach(14))
    }

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val i = hit(e.x, e.y)
            if (i >= 0 && !multi) {
                val whole = if (on[i]) null else found.filter { i in it.items }.minByOrNull { it.kind.ordinal }
                if (whole != null) whole.items.forEach { on[it] = true } else on[i] = !on[i]
                changed()
            }
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val i = hit(e.x, e.y)
            if (i >= 0 && !multi) group { it.block == items[i].block }
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            val i = hit(e.x, e.y)
            if (i >= 0 && !multi && !dragging) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                group { it.line == items[i].line }
            }
        }
    })

    private fun group(match: (Item) -> Boolean) {
        handled = true
        items.forEachIndexed { k, it -> if (match(it)) on[k] = true }
        changed()
    }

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
        taps.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                multi = false; dragging = false; handled = false; band = null
                val fixed = grabbedKnob(e.x, e.y)
                resizing = fixed >= 0
                anchor = if (resizing) fixed else hit(e.x, e.y)
                last = -1
                before = on.copyOf()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (dragging && before.size == on.size) { before.copyInto(on); changed() }
                multi = true; dragging = false; band = null
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (!multi && !handled) {
                if (!dragging && hypot(e.x - downX, e.y - downY) > slop) dragging = true
                // A handle sits below its word, so aim a little above the finger.
                if (dragging && before.size == on.size) drag(e.x, if (resizing) e.y - knobR * 2 else e.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                band = null
                lastTouchY = if (height > 0) e.y / height else 0f
                changed()
            }
        }
        return true
    }

    private fun drag(x: Float, y: Float) {
        if (anchor >= 0) {
            val (ix, iy) = toImage(x, y)
            val i = TextModel.nearest(items, ix, iy, reach(60))
            if (i < 0 || i == last) return
            if (last >= 0) performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
            last = i
            if (resizing) on.fill(false) else before.copyInto(on)
            for (k in min(anchor, i)..max(anchor, i)) on[k] = true
        } else {
            val b = RectF(min(downX, x), min(downY, y), max(downX, x), max(downY, y))
            band = b
            before.copyInto(on)
            val (l, t) = toImage(b.left, b.top)
            val (r, bt) = toImage(b.right, b.bottom)
            val sel = Box(l, t, r, bt)
            items.forEachIndexed { k, it -> if (sel.has(it.box.cx, it.box.cy)) on[k] = true }
        }
        changed()
    }
}
