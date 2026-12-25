package app.tapgrab

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** [bars]: where the status bar, navigation and keyboard are. */
class ScreenText(val ui: List<UiText>, val bars: List<Box>)

/** Collects the text apps expose for what is visible right now. Call from a worker thread. */
object UiReader {
    private const val MAX_NODES = 5000
    private const val MAX_MS = 900L

    /** The biggest scrolling part of the current app, or the whole screen. */
    fun scrollArea(service: AccessibilityService): Box {
        val size = service.resources.displayMetrics
        val screen = Box(0, 0, size.widthPixels, size.heightPixels)
        val r = Rect()
        var best: Box? = null
        try {
            val stack = ArrayDeque<AccessibilityNodeInfo>()
            service.rootInActiveWindow?.let(stack::addLast)
            var n = 0
            while (stack.isNotEmpty() && n++ < 1500) {
                val node = stack.removeLast()
                if (node.isScrollable && node.isVisibleToUser) {
                    node.getBoundsInScreen(r)
                    val b = r.toBox()
                    if (b.area > (best?.area ?: 0)) best = b
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let(stack::addLast)
            }
        } catch (e: RuntimeException) { }
        return best?.takeIf { it.area > screen.area / 5 } ?: screen
    }

    fun read(service: AccessibilityService): ScreenText {
        if (Build.VERSION.SDK_INT >= 33) service.clearCache()
        val out = mutableListOf<UiText>()
        val bars = mutableListOf<Box>()
        val screen = service.resources.displayMetrics.let { it.widthPixels.toLong() * it.heightPixels }
        val above = mutableListOf<Box>() // windows covering the ones below them
        val deadline = SystemClock.uptimeMillis() + MAX_MS
        var count = 0
        val r = Rect()

        fun walk(root: AccessibilityNodeInfo, window: Box) {
            val stack = ArrayDeque<AccessibilityNodeInfo>()
            stack.addLast(root)
            while (stack.isNotEmpty() && count < MAX_NODES && SystemClock.uptimeMillis() < deadline) {
                val n = stack.removeLast()
                count++
                if (n.isVisibleToUser && !n.isPassword) {
                    val text = n.text?.toString()?.takeIf { it.isNotBlank() }
                    val label = n.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                    if (text != null || label != null) {
                        n.getBoundsInScreen(r)
                        val b = r.toBox()
                        if (b.w > 1 && b.h > 1 && b.hits(window) && above.none { it.has(b.cx, b.cy) })
                            out += UiText((text ?: label)!!, b, text == null)
                    }
                }
                for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let(stack::addLast)
            }
        }

        try {
            for (w in service.windows.sortedByDescending { it.layer }) {
                if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                w.getBoundsInScreen(r)
                val box = r.toBox()
                // A tall system window is a notification panel, which people do want to copy from.
                if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
                    (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && box.area < screen / 8)) bars += box
                w.root?.let { walk(it, box) }
                above += box
            }
            if (out.isEmpty()) service.rootInActiveWindow?.let { above.clear(); it.getBoundsInScreen(r); walk(it, r.toBox()) }
        } catch (e: RuntimeException) {
            // The app closed or changed while being read. OCR still covers the picture.
        }
        return ScreenText(out, bars)
    }
}
