package app.tapgrab

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.app.SearchManager
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.util.TypedValue
import android.widget.TextView
import android.widget.Toast

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

fun Context.copyText(s: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Copied text", s))
    // Android 13 and later show their own confirmation.
    if (Build.VERSION.SDK_INT < 33) toast("Copied")
}

fun Context.shareText(s: String) = open(
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), null)
)

fun Context.searchWeb(s: String) = open(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, s.take(400)))

private fun Context.open(i: Intent) {
    try {
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        toast("No app found for that")
    }
}

fun Context.rounded(color: Int, radiusDp: Int, stroke: Int = 0): Drawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
    if (stroke != 0) setStroke(dp(1), stroke)
}

/** A text button with a 48dp touch target. */
fun Context.button(label: String, filled: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    setTypeface(typeface, android.graphics.Typeface.BOLD)
    gravity = android.view.Gravity.CENTER
    minHeight = dp(48)
    minWidth = dp(48)
    setPadding(dp(14), 0, dp(14), 0)
    val ink = getColor(if (filled) R.color.on_accent else R.color.accent)
    setTextColor(ink)
    val shape = rounded(if (filled) getColor(R.color.accent) else 0, 24)
    val mask = rounded(-1, 24)
    background = RippleDrawable(ColorStateList.valueOf((ink and 0xFFFFFF) or 0x33000000), shape, mask)
    isClickable = true
    isFocusable = true
    setOnClickListener { onClick() }
}

class Prefs(c: Context) {
    private val p = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    /** The on/off switch, shared by the app and the Quick Settings tile. */
    var on: Boolean
        get() = p.getBoolean("on", true)
        set(v) = p.edit().putBoolean("on", v).apply()
    var hindi: Boolean
        get() = p.getBoolean("hindi", true)
        set(v) = p.edit().putBoolean("hindi", v).apply()
    var flow: Boolean
        get() = p.getBoolean("flow", false)
        set(v) = p.edit().putBoolean("flow", v).apply()
    /** Bubble position: which side, and height as a fraction of the screen. */
    var bubbleRight: Boolean
        get() = p.getBoolean("right", true)
        set(v) = p.edit().putBoolean("right", v).apply()
    var bubbleY: Float
        get() = p.getFloat("y", 0.45f)
        set(v) = p.edit().putFloat("y", v).apply()
}
