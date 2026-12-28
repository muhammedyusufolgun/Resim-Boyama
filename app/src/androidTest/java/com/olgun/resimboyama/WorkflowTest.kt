package com.olgun.resimboyama

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class WorkflowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun root(activity: MainActivity) = activity.window.decorView

    private fun allViews(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(allViews(view.getChildAt(i)))
    }

    private fun button(activity: MainActivity, label: String): Button =
        allViews(root(activity)).filterIsInstance<Button>().first { it.text.toString() == label }

    private fun image(activity: MainActivity, description: String): ImageView =
        allViews(root(activity)).filterIsInstance<ImageView>().first { it.contentDescription == description }

    private fun fixture(): Bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply {
        eraseColor(Color.WHITE)
        for (y in 25..94) for (x in 30..129) setPixel(x, y, Color.rgb(50, 120, 200))
    }

    private fun waitFor(scenario: ActivityScenario<MainActivity>, message: String, condition: (MainActivity) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20000
        while (SystemClock.uptimeMillis() < deadline) {
            var ok = false
            scenario.onActivity { ok = condition(it) }
            if (ok) return
            SystemClock.sleep(150)
        }
        fail(message)
    }

    // Send a single Android touch (down/up) to the actual visible ImageView.
    private fun tapOnce(scenario: ActivityScenario<MainActivity>, description: String) {
        scenario.onActivity { activity ->
            val target = image(activity, description)
            assertTrue(target.isShown)
            assertTrue(target.width > 0 && target.height > 0)
            val x = target.width / 2f
            val y = target.height / 2f
            val now = SystemClock.uptimeMillis()
            val down = now - 40
            val events = arrayOf(
                MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0),
                MotionEvent.obtain(down, now, MotionEvent.ACTION_UP, x, y, 0)
            )
            events.forEach { event ->
                try {
                    event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    assertTrue(target.dispatchTouchEvent(event))
                } finally { event.recycle() }
            }
        }
        instrumentation.waitForIdleSync()
    }

    @Test fun cameraAndGallerySingleTapFullscreenAndTitleReset() {
        val context = instrumentation.targetContext
        val cameraCalled = AtomicBoolean(false)
        val galleryCalled = AtomicBoolean(false)
        val imageFile = File(File(context.filesDir, "camera").apply { mkdirs() }, "test_gallery.jpg")
        imageFile.outputStream().use { stream -> fixture().compress(Bitmap.CompressFormat.JPEG, 95, stream) }
        val galleryUri = FileProvider.getUriForFile(context, context.packageName + ".camera", imageFile)
        val monitor = object : Instrumentation.ActivityMonitor() {
            @Suppress("DEPRECATION")
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                return when (intent.action) {
                    MediaStore.ACTION_IMAGE_CAPTURE -> {
                        cameraCalled.set(true)
                        val uri = if (Build.VERSION.SDK_INT >= 33)
                            intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java)
                        else intent.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)
                        checkNotNull(uri)
                        assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
                        assertEquals(uri, intent.clipData?.getItemAt(0)?.uri)
                        context.contentResolver.openOutputStream(uri)!!.use { stream ->
                            check(fixture().compress(Bitmap.CompressFormat.JPEG, 95, stream))
                        }
                        Instrumentation.ActivityResult(Activity.RESULT_OK, null)
                    }
                    Intent.ACTION_OPEN_DOCUMENT -> {
                        galleryCalled.set(true)
                        Instrumentation.ActivityResult(Activity.RESULT_OK,
                            Intent().setData(galleryUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }
                    else -> null
                }
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity {
                    assertTrue(button(it, "Kamera").isEnabled)
                    assertFalse(button(it, "Boyama İndir").isEnabled)
                    button(it, "Kamera").performClick()
                }
                waitFor(scenario, "Camera result did not produce a coloring image") {
                    cameraCalled.get() && button(it, "Boyama İndir").isEnabled &&
                    image(it, "Oluşturulan boyama sayfası").drawable != null
                }
                tapOnce(scenario, "Oluşturulan boyama sayfası")
                waitFor(scenario, "Single tap did not open landscape full screen") {
                    val full = image(it, "Tam ekran boyama sayfası")
                    full.isShown && full.hasWindowFocus() && full.width > full.height &&
                    it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                }
                // Wait for the display/window-manager rotation transition as well as
                // the Activity configuration change. Slow emulators can finish drawing
                // the status/task bar several frames after the landscape configuration.
                SystemClock.sleep(3000)
                instrumentation.waitForIdleSync()
                tapOnce(scenario, "Tam ekran boyama sayfası")
                waitFor(scenario, "Single tap did not restore the main layout") {
                    button(it, "Kamera").isShown && !image(it, "Tam ekran boyama sayfası").isShown &&
                    button(it, "Boyama İndir").isEnabled
                }
                scenario.onActivity { button(it, "Foto").performClick() }
                waitFor(scenario, "Chosen stored photo did not produce a coloring image") {
                    galleryCalled.get() && button(it, "Boyama İndir").isEnabled &&
                    image(it, "Seçilen orijinal fotoğraf").drawable != null
                }
                scenario.onActivity { activity ->
                    val title = allViews(root(activity)).filterIsInstance<TextView>()
                        .first { it.text.toString() == "Resim Boyama" }
                    assertTrue(title.performClick())
                }
                waitFor(scenario, "Title click did not clear both previews") {
                    image(it, "Seçilen orijinal fotoğraf").drawable == null &&
                    image(it, "Oluşturulan boyama sayfası").drawable == null &&
                    !button(it, "Boyama İndir").isEnabled &&
                    button(it, "Kamera").isEnabled && button(it, "Foto").isEnabled
                }
                scenario.recreate()
                waitFor(scenario, "Cleared previews reappeared after recreation") {
                    image(it, "Seçilen orijinal fotoğraf").drawable == null &&
                    image(it, "Oluşturulan boyama sayfası").drawable == null &&
                    !button(it, "Boyama İndir").isEnabled
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            imageFile.delete()
        }
    }
}
