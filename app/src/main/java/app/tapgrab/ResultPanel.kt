package app.tapgrab

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The text collected by Scroll and copy. It is already on the clipboard when this opens. */
@SuppressLint("ViewConstructor")
class ResultPanel(context: Context, private val items: List<Item>, private val close: () -> Unit) : FrameLayout(context) {
    private val prefs = Prefs(context)
    private val body = TextView(context)
    private val format: TextView
    private fun text() = Smart.text(items, prefs.format) { true }

    init {
        isFocusableInTouchMode = true
        setBackgroundColor(0x99000000.toInt())
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.rounded(context.getColor(R.color.card), 24, context.getColor(R.color.line))
            setPadding(context.dp(8), context.dp(12), context.dp(8), context.dp(8))
        }
        val words = items.sumOf { i -> i.text.split(' ').count { it.isNotEmpty() } }
        card.addView(line("Copied $words words", 18f, true))
        body.setTextColor(context.getColor(R.color.ink))
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        body.setLineSpacing(0f, 1.2f)
        body.setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
        card.addView(ScrollView(context).apply { addView(body) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        format = context.button("", false) {
            val f = Smart.Format.values()
            prefs.format = f[(prefs.format.ordinal + 1) % f.size]
            refresh()
            context.copyText(text())
        }
        val row = LinearLayout(context)
        row.addView(context.button("Done", true) { close() })
        row.addView(context.button("Edit", false) {
            EditActivity.text = text()
            context.startActivity(Intent(context, EditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            close()
        })
        row.addView(format)
        row.addView(context.button("Share", false) { context.shareText(text()); close() })
        card.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(card, LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.BOTTOM))
        setOnApplyWindowInsetsListener { _, insets ->
            val i = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            setPadding(i.left + context.dp(12), i.top + context.dp(48), i.right + context.dp(12), i.bottom + context.dp(12))
            insets
        }
        refresh()
    }

    private fun line(s: String, sp: Float, strong: Boolean) = TextView(context).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(context.getColor(R.color.ink))
        if (strong) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(context.dp(12), 0, context.dp(12), 0)
    }

    private fun refresh() {
        body.text = text()
        format.text = "Format: ${prefs.format.label}"
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) close()
            return true
        }
        return super.dispatchKeyEvent(e)
    }
}

/** A plain editor, so grabbed text can be trimmed or corrected before pasting. */
class EditActivity : Activity() {
    companion object { var text = "" }
    private lateinit var edit: EditText

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        edit = EditText(this).apply {
            setText(EditActivity.text)
            setTextColor(getColor(R.color.ink))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.TOP
            background = null
            contentDescription = "Grabbed text"
        }
        page.addView(edit, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val row = LinearLayout(this)
        row.addView(button("Copy", true) { copyText(edit.text.toString()); finish() })
        row.addView(button("Share", false) { shareText(edit.text.toString()) })
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(button("Close", false) { finish() })
        page.addView(row)
        page.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(i.left + dp(16), i.top + dp(16), i.right + dp(16), i.bottom + dp(12))
            WindowInsets.CONSUMED
        }
        setContentView(page)
    }
}
