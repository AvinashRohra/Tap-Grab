package app.tapgrab

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Scroll and copy. Scrolls the app underneath, reads each screen and joins the text until the page
 * ends or the person taps Done. If they touch the screen, or the page will not scroll by itself,
 * it keeps collecting while they scroll by hand, up or down.
 */
@SuppressLint("SetTextI18n")
class ScrollGrab(private val service: CopyService, private val main: Handler, private val wm: WindowManager,
                 first: List<Item>, private val from: Item?, private val done: (List<Item>) -> Unit) {
    private companion object {
        const val MAX_SCREENS = 60
        const val HAND_IDLE_MS = 90_000L
    }

    private val page = LongPage().apply { add(first) }
    private var active = true
    private var byHand = false
    private var screens = 1
    private var quiet = 0
    private var lastNews = System.currentTimeMillis()
    private var moved = 0
    @Volatile private var pillBox: Box? = null

    private val label = TextView(service).apply {
        setTextColor(service.getColor(R.color.ink))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(service.dp(16), 0, service.dp(4), 0)
        maxLines = 2
        text = "Scrolling…"
    }
    private val pill = LinearLayout(service).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = service.rounded(service.getColor(R.color.card), 28, service.getColor(R.color.line))
        addView(label)
        addView(service.button("Done", true) { finish() })
    }

    fun start() {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = service.dp(8)
        lp.title = "Tap & Grab scrolling"
        try { wm.addView(pill, lp) } catch (e: RuntimeException) { finish(); return }
        main.postDelayed(::next, 450) // let the selection screen close first
    }

    fun cancel() {
        active = false
        try { wm.removeView(pill) } catch (e: RuntimeException) { }
    }

    private fun finish() {
        if (!active) return
        cancel()
        done(page.items(from))
    }

    private fun next() {
        if (!active) return
        val spot = IntArray(2)
        pill.getLocationOnScreen(spot)
        pillBox = Box(spot[0], spot[1], spot[0] + pill.width, spot[1] + pill.height)
        if (byHand) { moved = 0; read() } else swipe()
    }

    /** Drags half a screen, then holds still so the page stops exactly there. */
    private fun swipe() {
        val area = UiReader.scrollArea(service)
        val x = area.cx.toFloat()
        val y1 = area.t + area.h * 0.75f
        val y2 = area.t + area.h * 0.25f
        moved = (y1 - y2).toInt()
        val move = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y1); lineTo(x, y2) }, 0, 550, true)
        send(move) {
            send(move.continueStroke(Path().apply { moveTo(x, y2); lineTo(x, y2 - 1) }, 0, 140, false)) {
                main.postDelayed(::read, 420)
            }
        }
    }

    private fun send(s: GestureDescription.StrokeDescription, then: () -> Unit) {
        val ok = service.dispatchGesture(GestureDescription.Builder().addStroke(s).build(),
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { if (active) then() }
                // The person touched the screen: they want to scroll themselves.
                override fun onCancelled(g: GestureDescription?) = takeOver()
            }, main)
        if (!ok) takeOver()
    }

    private fun takeOver() {
        if (!active || byHand) return
        byHand = true
        lastNews = System.currentTimeMillis()
        label.text = "Scroll slowly by hand"
        main.postDelayed(::next, 300)
    }

    private fun read() {
        if (!active) return
        service.readScreen(listOfNotNull(pillBox)) { words ->
            // Worker thread.
            val step = if (words == null) null else page.add(words, moved)
            main.post { after(step) }
        }
    }

    private fun after(step: LongPage.Step?) {
        if (!active) return
        val news = step == LongPage.Step.ADDED
        if (news) { screens++; quiet = 0; lastNews = System.currentTimeMillis() } else quiet++
        if (screens >= MAX_SCREENS) { service.toast("Stopped after $MAX_SCREENS screens"); finish(); return }
        if (byHand) {
            label.text = if (screens == 1) "Scroll slowly by hand" else "$screens screens. Keep scrolling"
            if (System.currentTimeMillis() - lastNews > HAND_IDLE_MS) finish() else main.postDelayed(::next, 250)
            return
        }
        label.text = "$screens screens"
        when {
            news -> next()
            quiet == 1 -> main.postDelayed(::next, 900) // more may still be loading
            screens == 1 -> takeOver()
            else -> finish()
        }
    }
}
