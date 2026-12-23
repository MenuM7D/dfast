package dfast.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dfast.app.ui.play.PlayerDock
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * The player's clock, drawn the way the screen draws it: the dock over a bright frame, in both themes.
 *
 * The theme sweep of 2026-12-22 named this label the lowest-contrast text on the screen but could not say which view
 * it was. It is the dock's time text, and this test photographs it and measures it, so the claim is a number and a
 * picture rather than an opinion: the ratio is read from the drawn pixels in the label's own area, and both frames are
 * written next to the app's files so a person can look at them.
 */
@RunWith(AndroidJUnit4::class)
class DockContrastTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext
    private val dir: File get() = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "shots").apply { mkdirs() }

    /** WCAG AA for large-ish text is 3.0; this label is 13sp bold, so 3.0 is the floor and 4.5 the target. */
    private val floor = 3.0

    @Test fun clockOverABrightFrameLightTheme() = measure("light", night = false)

    @Test fun clockOverABrightFrameDarkTheme() = measure("dark", night = true)

    private fun measure(tag: String, night: Boolean) {
        inst.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
            if (night) androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES else androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO) }
        val w = 1080; val h = 720
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        // a deliberately bright "video frame": a warm gradient, the worst case a white clock can land on
        val p = Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(0xFFFFF3C4.toInt(), 0xFFBFE3FF.toInt(), 0xFFFFFFFF.toInt()), null, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)

        lateinit var dock: PlayerDock
        inst.runOnMainSync {
            dock = PlayerDock(ctx).apply {
                fullscreen = true
                playerProvider = { null }              // the loading state: 0:00 / --:--
                infoProvider = { Triple("A long video", "Channel", false) }
                canPrev = { true }
            }
            dock.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            dock.layout(0, 0, w, h)
            dock.draw(canvas)
        }

        val file = File(dir, "dock-clock-$tag.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // the label lives at the bottom start of the dock, above the seek bar: read that strip only
        val x0 = 10; val x1 = (w * 0.42f).toInt(); val y0 = (h * 0.80f).toInt(); val y1 = (h * 0.93f).toInt()
        var maxL = 0.0; var minL = 1.0
        for (y in y0 until y1) for (x in x0 until x1) {
            val c = bmp.getPixel(x, y)
            val l = luminance(Color.red(c), Color.green(c), Color.blue(c))
            if (l > maxL) maxL = l
            if (l < minL) minL = l
        }
        val ratio = (maxL + 0.05) / (minL + 0.05)
        val line = "$tag: brightest=%.3f darkest=%.3f ratio=%.2f (floor %.1f) file=%s".format(maxL, minL, ratio, floor, file.absolutePath)
        File(dir, "dock-clock-$tag.txt").writeText(line)
        android.util.Log.d("DockContrast", line)
        println("DockContrast $line")
        assertTrue(line, ratio >= floor)
    }

    private fun luminance(r: Int, g: Int, b: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)
    }
}
