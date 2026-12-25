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
class SelectPanel(context: Context, bitmap: Bitmap, scroll: ((List<Item>, Item?) -> Unit)?, private val close: () -> Unit) : FrameLayout(context) {
    private val prefs = Prefs(context)
    private val view = SelectView(context, bitmap)
    private val status = TextView(context)
    private val card = LinearLayout(context)
    private val chips = LinearLayout(context)
    private val chipScroll = HorizontalScrollView(context)
    private val actions = LinearLayout(context)
    private val actionScroll = HorizontalScrollView(context)
    private val scrollOn: TextView
    private val all: TextView
    private val format: TextView
    private val special: TextView
    private val full: TextView
    private val add: TextView
    private var words: List<Item> = emptyList()
    private var found: List<Entity> = emptyList()
    private var ready = false
    private var canScroll = false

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
        status.maxLines = 4
        status.ellipsize = TextUtils.TruncateAt.END
        status.setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        card.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        chipScroll.isHorizontalScrollBarEnabled = false
        chipScroll.addView(chips)
        card.addView(chipScroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        special = context.button("", false) { one()?.let { context.act(it); close() } }
        full = context.button("Full text", false) { cutOff()?.let { context.copyText(it); close() } }
        add = context.button("Add to last", false) {
            finishWith { s -> context.copyText(Smart.stitch(Grabs.last, s)); context.toast("Added to your last copy") }
        }
        format = context.button("", false) {
            val f = Smart.Format.values()
            prefs.format = f[(prefs.format.ordinal + 1) % f.size]
            refresh()
        }
        actions.addView(context.button("Copy", true) { finishWith { context.copyText(it, one()?.kind == Kind.OTP) } })
        actions.addView(special)
        actions.addView(full)
        actions.addView(add)
        actions.addView(format)
        actions.addView(context.button("Share", false) { finishWith { context.shareText(it) } })
        actions.addView(context.button("Search", false) { finishWith { context.searchWeb(it) } })
        actions.addView(context.button("Translate", false) { finishWith { context.translate(it) } })
        actionScroll.isHorizontalScrollBarEnabled = false
        actionScroll.addView(actions)
        card.addView(actionScroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val base = LinearLayout(context)
        all = context.button("Select all", false) { if (view.any()) view.clear() else view.selectAll() }
        // Starts at the selection, or at the top of the page when nothing is selected.
        scrollOn = context.button("Scroll & copy", false) { scroll?.invoke(words, view.first()) }
        scrollOn.visibility = View.GONE
        canScroll = scroll != null
        base.addView(all)
        base.addView(scrollOn)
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

    fun show(words: List<Item>, found: List<Entity>) {
        this.words = words
        this.found = found
        ready = true
        chips.removeAllViews()
        for (e in Smart.suggestions(words, found)) {
            val short = e.value.replace('\n', ' ').let { if (it.length > 28) it.take(27) + "…" else it }
            val chip = context.button("${e.kind.label}  $short", false) { context.copyText(e.value, e.kind == Kind.OTP); close() }
            chip.background = context.rounded(context.getColor(R.color.bg), 24, context.getColor(R.color.line))
            chip.contentDescription = "Copy ${e.kind.label}: ${e.value}"
            chips.addView(chip, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = context.dp(8) })
        }
        view.setItems(words, found)
    }

    /** The recognised thing that is exactly what is selected. */
    private fun one(): Entity? = Smart.only(words, found) { view.isWhole(it) }.takeIf { it != null && view.count() == it.items.count() }

    /** The complete text, when everything selected is part of one text the app cut short. */
    private fun cutOff(): String? =
        view.chosenItems().map { it.full }.distinct().singleOrNull()

    private fun selected(): String = one()?.value ?: view.text(prefs.format)

    private fun refresh() {
        val n = view.count()
        val any = view.items.isNotEmpty()
        status.text = when {
            !ready -> "Reading the text…"
            !any -> "No text found here. Protected video and some banking apps show up black to other apps."
            n == 0 && chips.childCount > 0 -> "Tap one to copy it, or drag across any text."
            n == 0 -> "Tap a word or drag across the text you want."
            else -> selected()
        }
        chipScroll.visibility = if (n == 0 && chips.childCount > 0) View.VISIBLE else View.GONE
        actionScroll.visibility = if (n > 0) View.VISIBLE else View.GONE
        val e = if (n > 0) one() else null
        special.text = e?.action() ?: ""
        special.visibility = if (e?.action() != null) View.VISIBLE else View.GONE
        full.visibility = if (n > 0 && cutOff() != null) View.VISIBLE else View.GONE
        add.visibility = if (Grabs.last.isNotEmpty()) View.VISIBLE else View.GONE
        format.text = "Format: ${prefs.format.label}"
        format.visibility = if (n > 1 && e == null) View.VISIBLE else View.GONE
        all.text = if (n > 0) "Clear" else "Select all"
        all.visibility = if (any) View.VISIBLE else View.GONE
        scrollOn.visibility = if (canScroll && ready) View.VISIBLE else View.GONE
        // Move away from the text being selected.
        val lp = card.layoutParams as? LayoutParams ?: return
        val g = if (n > 0 && view.lastTouchY > 0.6f) Gravity.TOP else Gravity.BOTTOM
        if (lp.gravity != g) { lp.gravity = g; card.layoutParams = lp }
    }

    private fun finishWith(act: (String) -> Unit) {
        val s = selected()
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
