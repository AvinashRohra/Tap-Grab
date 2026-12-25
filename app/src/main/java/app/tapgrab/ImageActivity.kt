package app.tapgrab

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import kotlin.concurrent.thread
import kotlin.math.max

/** Copies text from a photo or screenshot shared to the app or picked from its main screen. */
class ImageActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val uri = source()
        if (uri == null) { toast("No image received"); finish(); return }
        val hindi = Prefs(this).hindi
        thread {
            try {
                val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val big = max(info.size.width, info.size.height)
                    if (big > 4096) d.setTargetSize(max(1, info.size.width * 4096 / big), max(1, info.size.height * 4096 / big))
                }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) } ?: error("decode failed")
                var panel: SelectPanel? = null
                runOnUiThread {
                    if (!isDestroyed) panel = SelectPanel(this, bmp, ::finish).also { setContentView(it) }
                }
                val words = TextModel.words(Ocr.read(bmp, hindi), emptyList())
                val found = Smart.find(words)
                runOnUiThread { panel?.show(words, emptyList(), found) }
            } catch (e: Exception) {
                runOnUiThread { toast("Couldn't read that image"); finish() }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun source(): Uri? = intent.data ?: if (Build.VERSION.SDK_INT >= 33)
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    else intent.getParcelableExtra(Intent.EXTRA_STREAM)
}
