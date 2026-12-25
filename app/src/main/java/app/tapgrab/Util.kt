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
import android.os.PersistableBundle
import android.net.Uri
import android.util.TypedValue
import android.widget.TextView
import android.widget.Toast

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

/** [secret]: one-time codes are hidden in the system's clipboard preview. */
fun Context.copyText(s: String, secret: Boolean = false) {
    val clip = ClipData.newPlainText("Copied text", s)
    if (secret) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    Grabs.remember(s)
    // Android 13 and later show their own confirmation.
    if (Build.VERSION.SDK_INT < 33) toast("Copied")
}

/** The last thing copied, so text from the next screen can be added to it. Kept in memory only. */
object Grabs {
    private var text = ""
    private var at = 0L
    val last: String get() = if (System.currentTimeMillis() - at < 10 * 60_000) text else ""
    fun remember(s: String) { text = s; at = System.currentTimeMillis() }
}

/** What else can be done with a recognised thing, or null. */
fun Entity.action(): String? = when (kind) {
    Kind.PHONE -> "Call"
    Kind.EMAIL -> "Email"
    Kind.URL -> "Open"
    Kind.ADDRESS -> "Map"
    else -> null
}

fun Context.act(e: Entity) = open(when (e.kind) {
    Kind.PHONE -> Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", e.value, null)) // opens the dialler, does not call
    Kind.EMAIL -> Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", e.value, null))
    Kind.ADDRESS -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(e.value)))
    else -> Intent(Intent.ACTION_VIEW, Uri.parse(if (e.value.startsWith("http", true)) e.value else "https://" + e.value))
})

fun Context.translate(s: String) = open(Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, s))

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
    var format: Smart.Format
        get() = Smart.Format.values().getOrElse(p.getInt("format", 0)) { Smart.Format.SMART }
        set(v) = p.edit().putInt("format", v.ordinal).apply()
    /** Bubble position: which side, and height as a fraction of the screen. */
    var bubbleRight: Boolean
        get() = p.getBoolean("right", true)
        set(v) = p.edit().putBoolean("right", v).apply()
    var bubbleY: Float
        get() = p.getFloat("y", 0.45f)
        set(v) = p.edit().putFloat("y", v).apply()
}
