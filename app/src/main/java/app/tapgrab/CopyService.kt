package app.tapgrab

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.hypot

class CopyService : AccessibilityService() {
    companion object {
        /** The running service, or null when it is switched off. */
        var instance: CopyService? = null
            private set
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var worker: ExecutorService
    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private var bubble: ImageView? = null
    private var panel: View? = null
    private var scroll: ScrollGrab? = null
    private var busy = false

    override fun onServiceConnected() {
        worker = Executors.newSingleThreadExecutor()
        wm = getSystemService(WindowManager::class.java)
        prefs = Prefs(this)
        instance = this
        updateBubble()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit // nothing is read until you ask
    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        main.removeCallbacksAndMessages(null)
        closePanel()
        removeBubble()
        if (::worker.isInitialized) worker.shutdownNow()
        return super.onUnbind(intent)
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        closePanel() // the frozen picture no longer matches the screen
        removeBubble()
        updateBubble()
    }

    // --- Capture ---

    /** The on/off switch. On: the copy button floats over apps. Off: nothing shows and nothing is read. */
    fun setOn(on: Boolean) {
        prefs.on = on
        if (!on) {
            main.removeCallbacks(shadeCapture)
            closePanel()
        }
        updateBubble()
    }

    private val shadeCapture = Runnable { if (prefs.on) capture(false) }

    /** Turned on from Quick Settings: close the shade and offer this screen's text right away. */
    @Suppress("DEPRECATION")
    fun captureBehindShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
        main.postDelayed(shadeCapture, 650)
    }

    fun capture(copyAll: Boolean) {
        if (busy || panel != null) return
        busy = true
        bubble?.visibility = View.INVISIBLE
        // Give the screen a moment to redraw without the button.
        main.postDelayed({ shoot(copyAll) }, 90)
    }

    /** Takes one picture of the screen. [then] runs on the worker thread; null means it failed. */
    private fun picture(retry: Boolean = true, then: (Bitmap?) -> Unit) {
        takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
            override fun onSuccess(s: ScreenshotResult) = then(try {
                s.hardwareBuffer.use { b -> Bitmap.wrapHardwareBuffer(b, s.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }
            } catch (e: Exception) { null })
            override fun onFailure(code: Int) {
                if (code == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && retry) main.postDelayed({ picture(false, then) }, 450)
                else then(null)
            }
        })
    }

    /** Worker thread. */
    private fun ocr(bmp: Bitmap): List<OcrBlock> = try {
        Ocr.read(bmp, prefs.hindi)
    } catch (e: Exception) {
        emptyList() // the app's own text is still used
    }

    /** One screen while scrolling. [hide] covers our own button. [then] runs on the worker thread. */
    fun readScreen(hide: List<Box>, then: (List<Item>?) -> Unit) = picture { bmp ->
        if (bmp == null) then(null) else {
            val screen = UiReader.read(this)
            then(TextModel.words(ocr(bmp), screen.ui, screen.bars + hide))
        }
    }

    private fun shoot(copyAll: Boolean) = picture { bmp ->
        if (bmp == null) { fail("Couldn't capture the screen"); return@picture }
        val screen = UiReader.read(this) // before our own window covers the app
        var select: SelectPanel? = null
        if (!copyAll) main.post { select = openSelect(bmp) }
        val words = TextModel.words(ocr(bmp), screen.ui, screen.bars)
        val found = Smart.find(words)
        main.post {
            if (copyAll) {
                val text = Smart.text(words, prefs.format) { !words[it].noise }
                if (text.isEmpty()) toast("No text found") else { copyText(text); toast("Copied everything on screen") }
                finished()
            } else if (select === panel) select?.show(words, found)
        }
    }

    private fun startScroll(words: List<Item>, from: Item?) {
        closePanel()
        busy = true
        bubble?.visibility = View.INVISIBLE
        scroll = ScrollGrab(this, main, wm, words, from) { items ->
            scroll = null
            val text = Smart.text(items, prefs.format) { true }
            if (text.isEmpty()) { toast("No text found"); finished() } else {
                copyText(text)
                show(ResultPanel(this, items, ::closePanel), PixelFormat.TRANSLUCENT)
            }
        }.also { it.start() }
    }

    private fun fail(msg: String) {
        main.post { toast(msg); finished() }
    }

    private fun finished() {
        busy = false
        bubble?.visibility = View.VISIBLE
    }

    private fun openSelect(bmp: Bitmap): SelectPanel? {
        if (instance == null || !prefs.on) { finished(); return null }
        return SelectPanel(this, bmp, ::startScroll, ::closePanel).also { show(it, PixelFormat.OPAQUE) }
    }

    private fun show(p: View, format: Int) {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            format
        )
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        lp.setFitInsetsTypes(0)
        lp.title = "Tap & Grab selection"
        try {
            wm.addView(p, lp)
            panel = p
            p.requestFocus()
        } catch (e: RuntimeException) {
            fail("Couldn't open the selection screen")
        }
    }

    private fun closePanel() {
        scroll?.cancel()
        scroll = null
        panel?.let { try { wm.removeView(it) } catch (e: RuntimeException) { } }
        panel = null
        finished()
    }

    // --- Floating button ---

    fun updateBubble() {
        if (prefs.on && bubble == null) addBubble() else if (!prefs.on) removeBubble()
    }

    private fun removeBubble() {
        bubble?.let { try { wm.removeView(it) } catch (e: RuntimeException) { } }
        bubble = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        val size = dp(48)
        val screen = wm.maximumWindowMetrics.bounds
        val v = ImageView(this)
        v.setImageResource(R.drawable.ic_lift)
        v.setPadding(dp(12), dp(12), dp(12), dp(12))
        v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF0B6B50.toInt()); setStroke(dp(1), 0x66FFFFFF) }
        v.alpha = 0.6f
        v.contentDescription = "Copy text from screen"
        val lp = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.LEFT
        lp.title = "Tap & Grab button"
        val maxX = screen.width() - size
        val maxY = screen.height() - size - dp(48)
        val minY = dp(40)
        lp.x = if (prefs.bubbleRight) maxX else 0
        lp.y = (prefs.bubbleY * screen.height()).toInt().coerceIn(minY, maxOf(minY, maxY))

        v.setOnClickListener { capture(false) }
        v.setOnLongClickListener { v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); capture(true); true }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0
        var moved = false
        var held = false
        val hold = Runnable { held = true; v.performLongClick() }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX; dy = e.rawY; sx = lp.x; sy = lp.y
                    moved = false; held = false
                    v.alpha = 1f
                    main.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && !held && hypot(e.rawX - dx, e.rawY - dy) > slop) { moved = true; main.removeCallbacks(hold) }
                    if (moved) {
                        lp.x = (sx + e.rawX - dx).toInt().coerceIn(0, maxOf(0, maxX))
                        lp.y = (sy + e.rawY - dy).toInt().coerceIn(minY, maxOf(minY, maxY))
                        if (v.isAttachedToWindow) wm.updateViewLayout(v, lp)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    v.alpha = 0.6f
                    if (moved) {
                        prefs.bubbleRight = lp.x > maxX / 2
                        prefs.bubbleY = lp.y / screen.height().toFloat()
                        lp.x = if (prefs.bubbleRight) maxX else 0
                        if (v.isAttachedToWindow) wm.updateViewLayout(v, lp)
                    } else if (!held && e.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                }
            }
            true
        }
        try {
            wm.addView(v, lp)
            bubble = v
        } catch (e: RuntimeException) {
            toast("Couldn't show the floating button")
        }
    }
}
