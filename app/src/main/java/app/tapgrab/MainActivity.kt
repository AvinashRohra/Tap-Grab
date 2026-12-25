package app.tapgrab

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var setup: LinearLayout
    private lateinit var ready: LinearLayout
    private lateinit var power: Switch
    private lateinit var tryIt: View

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = Prefs(this)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false; addView(page) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left + dp(20), i.top + dp(24), i.right + dp(20), i.bottom + dp(24))
            WindowInsets.CONSUMED
        }

        page.addView(label(getString(R.string.app_name), 32f, true))
        page.addView(label("Copy text from anything on your screen.", 16f, false), gap(4))

        setup = card(page)
        setup.addView(label("Allow access first", 20f, true))
        setup.addView(label("1. Tap Open settings, choose Tap & Grab under Downloaded apps, and switch it on.", 15f, false), gap(8))
        setup.addView(label("2. If the switch is greyed out or says Restricted setting: tap App info below, then the menu at the top or bottom of that page, then Allow restricted settings. Android does this for apps installed outside the Play Store.", 15f, false), gap(8))
        setup.addView(row(
            button("Open settings", true) { go(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            button("App info", false) { appInfo() }), gap(14))

        ready = card(page)
        power = Switch(this).apply {
            text = "Copy from screen"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.ink))
            minHeight = dp(48)
            isChecked = prefs.on
            setOnCheckedChangeListener { _, c ->
                CopyService.instance?.setOn(c)
                tryIt.visibility = if (c) View.VISIBLE else View.GONE
            }
        }
        ready.addView(power, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        ready.addView(label("When this is on, a small button floats over your apps. Tap the floating button to freeze the screen, then select text the usual way. Tap Scroll & copy for a long page. Hold the button to copy everything on screen. Drag it anywhere along the edge.", 15f, false), gap(8))
        tryIt = row(button("Try it on this screen", true) { CopyService.instance?.capture(false) })
        ready.addView(tryIt, gap(14))
        ready.addView(label("Add the same switch to Quick Settings to turn it on and off from the notification bar. Turning it on there also picks up the screen you are on.", 15f, false), gap(14))
        if (Build.VERSION.SDK_INT >= 33) ready.addView(row(button("Add to Quick Settings", false) { addTile() }), gap(4))
        else ready.addView(label("Pull down the notification bar twice, tap the edit pencil, and drag Tap & Grab in.", 15f, false), gap(4))

        val options = card(page)
        options.addView(toggle("Read Hindi and Marathi in pictures", "Off: English is read a little faster", prefs.hindi) { prefs.hindi = it })

        val image = card(page)
        image.addView(label("From a photo", 20f, true))
        image.addView(label("Pick one here, or share any picture to Tap & Grab.", 15f, false), gap(8))
        image.addView(row(button("Choose a photo", false) { pick() }), gap(8))

        val keep = card(page)
        keep.addView(label("If it stops working", 20f, true))
        keep.addView(label("Xiaomi and some other phones close background apps. In App info, turn on Autostart and set Battery saver to No restrictions.", 15f, false), gap(8))
        keep.addView(row(button("App info", false) { appInfo() }), gap(8))

        page.addView(label("Works offline. The app has no internet permission, so what it reads stays on your phone.", 14f, false), gap(20))
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        // The service can take a moment to connect after being switched on.
        setup.postDelayed(::refresh, 700)
    }

    private fun refresh() {
        val on = CopyService.instance != null
        power.isChecked = prefs.on // may have been changed from Quick Settings
        tryIt.visibility = if (prefs.on) View.VISIBLE else View.GONE
        setup.visibility = if (on) View.GONE else View.VISIBLE
        ready.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < 33) return
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, CopyTile::class.java), getString(R.string.tile_label),
            Icon.createWithResource(this, R.drawable.ic_lift), mainExecutor
        ) { r ->
            when (r) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> toast("Tile added")
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> toast("The tile is already there")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun pick() = try {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 1)
    } catch (e: Exception) { toast("No photo picker found") }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data ?: return
        startActivity(Intent(this, ImageActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun appInfo() = go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private fun go(i: Intent) = try { startActivity(i) } catch (e: Exception) { toast("Couldn't open that settings page") }

    // --- Small view helpers ---

    private fun label(s: String, sp: Float, strong: Boolean) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(getColor(if (strong) R.color.ink else R.color.ink2))
        if (strong) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setLineSpacing(0f, 1.15f)
    }

    private fun gap(top: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun card(page: LinearLayout) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(getColor(R.color.card), 20, getColor(R.color.line))
        setPadding(dp(18), dp(18), dp(18), dp(14))
        page.addView(this, gap(16))
    }

    private fun row(vararg v: View) = LinearLayout(this).apply { v.forEach(::addView) }

    @Suppress("UseSwitchCompatOrMaterialCode")
    private fun toggle(title: String, note: String, on: Boolean, set: (Boolean) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(Switch(this@MainActivity).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(getColor(R.color.ink))
            minHeight = dp(48)
            isChecked = on
            setOnCheckedChangeListener { _, c -> set(c) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(label(note, 14f, false))
    }
}
