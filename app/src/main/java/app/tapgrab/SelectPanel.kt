package app.tapgrab

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** The picture, its text and the toolbar. Used over other apps and for shared images. */
@SuppressLint("ViewConstructor")
class SelectPanel(context: Context, bitmap: Bitmap, private val close: () -> Unit) : FrameLayout(context) {
    private val prefs = Prefs(context)
    private val view = SelectView(context, bitmap)
    private val status = TextView(context)
    private val card = LinearLayout(context)
    private val actions = LinearLayout(context)
    private val actionScroll = HorizontalScrollView(context)
    private val mode: TextView
    private val all: TextView
    private val flow: TextView
    private var words: List<Item> = emptyList()
    private var elements: List<Item> = emptyList()
    private var showElements = false
    private var ready = false

    init {
        isFocusableInTouchMode = true
        addView(view, LayoutParams(MATCH_PARENT, MATCH_PARENT))

        card.orientation = LinearLayout.VERTICAL
        card.background = context.rounded(context.getColor(R.color.card), 24, context.getColor(R.color.line))
        card.elevation = context.dp(8).toFloat()
        card.setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
        card.isClickable = true // touches on the card must not reach the picture

        status.setTextColor(context.getColor(R.color.ink))
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        status.maxLines = 3
        status.ellipsize = TextUtils.TruncateAt.END
        status.setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        card.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        flow = context.button("", false) { prefs.flow = !prefs.flow; refresh() }
        actions.addView(context.button("Copy", true) { finishWith { context.copyText(it) } })
        actions.addView(context.button("Share", false) { finishWith { context.shareText(it) } })
        actions.addView(context.button("Search", false) { finishWith { context.searchWeb(it) } })
        actions.addView(flow)
        actions.addView(context.button("Clear", false) { view.clear() })
        actionScroll.isHorizontalScrollBarEnabled = false
        actionScroll.addView(actions)
        card.addView(actionScroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val base = LinearLayout(context)
        mode = context.button("Words", false) {
            showElements = !showElements
            view.setItems(if (showElements) elements else words)
        }
        all = context.button("Select all", false) { view.selectAll() }
        base.addView(all)
        base.addView(mode)
        base.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        base.addView(context.button("Close", false) { close() })
        card.addView(base, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        addView(card, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = context.dp(12); rightMargin = context.dp(12)
        })
        view.onChange = ::refresh
        setOnApplyWindowInsetsListener { _, insets ->
            val i = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            (card.layoutParams as LayoutParams).apply {
                topMargin = i.top + context.dp(8)
                bottomMargin = i.bottom + context.dp(12)
                leftMargin = i.left + context.dp(12)
                rightMargin = i.right + context.dp(12)
            }
            card.requestLayout()
            insets
        }
        refresh()
    }

    fun show(words: List<Item>, elements: List<Item>) {
        this.words = words
        this.elements = elements
        ready = true
        showElements = words.isEmpty() && elements.isNotEmpty()
        view.setItems(if (showElements) elements else words)
    }

    private fun refresh() {
        val n = view.count()
        val any = view.items.isNotEmpty()
        status.text = when {
            !ready -> "Reading the text…"
            !any -> "No text found here. Protected video and some banking apps show up black to other apps."
            n == 0 && showElements -> "Tap a button, label or paragraph to select all of its text."
            n == 0 -> "Tap a word or drag across several. Double tap takes the paragraph."
            else -> view.text(prefs.flow)
        }
        actionScroll.visibility = if (n > 0) View.VISIBLE else View.GONE
        all.visibility = if (any) View.VISIBLE else View.GONE
        mode.visibility = if (words.isNotEmpty() && elements.isNotEmpty()) View.VISIBLE else View.GONE
        mode.text = if (showElements) "Pick words" else "Pick elements"
        flow.text = if (prefs.flow) "Keep line breaks" else "Join lines"
        // Move away from the text being selected.
        val lp = card.layoutParams as? LayoutParams ?: return
        val g = if (n > 0 && view.lastTouchY > 0.6f) Gravity.TOP else Gravity.BOTTOM
        if (lp.gravity != g) { lp.gravity = g; card.layoutParams = lp }
    }

    private fun finishWith(act: (String) -> Unit) {
        val s = view.text(prefs.flow)
        if (s.isEmpty()) return
        act(s)
        close()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) close()
            return true
        }
        return super.dispatchKeyEvent(e)
    }
}
