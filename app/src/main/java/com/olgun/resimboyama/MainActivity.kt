package com.olgun.resimboyama

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    companion object {
        private const val OPEN_IMAGE = 101
        private const val SAVE_IMAGE = 102
        private const val MAX_SIDE = 2048
    }

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var original: ImageView
    private lateinit var coloring: ImageView
    private lateinit var select: Button
    private lateinit var download: Button
    private lateinit var progress: ProgressBar
    private var selectedUri: Uri? = null
    private var pendingSaveUri: Uri? = null
    private var output: Bitmap? = null
    private var generation = 0
    private var loading = false
    private var saving = false

    private val ink = Color.rgb(30, 34, 34)
    private val lightGray = Color.rgb(188, 192, 192)
    private val green = Color.rgb(211, 241, 211)

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(value: Int): Int = dp(value.toFloat())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWindow()
        buildUi()
        selectedUri = savedInstanceState?.getString("selectedUri")?.let(Uri::parse)
        pendingSaveUri = savedInstanceState?.getString("pendingSaveUri")?.let(Uri::parse)
        selectedUri?.let(::loadImage)
    }

    @Suppress("DEPRECATION")
    private fun configureWindow() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }

    private fun rounded(fill: Int, radius: Int = 0, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun textLabel(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
        }

    private fun buildUi() {
        val root = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            isFillViewport = true
            clipToPadding = false
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(root)
        root.requestApplyInsets()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(12))
            gravity = Gravity.TOP
        }
        root.addView(page, FrameLayout.LayoutParams(-1, -2))

        val title = textLabel("Resim Boyama", 20f, Color.WHITE, true).apply {
            background = rounded(Color.BLACK, 19)
        }
        page.addView(title, LinearLayout.LayoutParams(-1, dp(42)))

        val frame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.WHITE, 4, lightGray)
            setPadding(dp(6), dp(7), dp(6), dp(5))
        }
        page.addView(frame, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val previews = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.TOP
        }
        frame.addView(previews, LinearLayout.LayoutParams(-1, -2))
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        previews.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        // 2 mm at the Android reference density is approximately 13 dp.
        previews.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(13) })

        fun addPanel(column: LinearLayout, label: String, description: String): Pair<ImageView, SquareFrame> {
            val heading = textLabel(label, 13f, ink, true).apply {
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, TypedValue.COMPLEX_UNIT_SP)
            }
            column.addView(heading, LinearLayout.LayoutParams(-1, dp(23)))
            val square = SquareFrame().apply {
                background = rounded(Color.WHITE, 2, lightGray)
                setPadding(dp(1), dp(1), dp(1), dp(1))
            }
            column.addView(square, LinearLayout.LayoutParams(-1, -2))
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = description
            }
            square.addView(image, FrameLayout.LayoutParams(-1, -1))
            return image to square
        }

        original = addPanel(left, "Orijinal Fotoğraf", "Seçilen orijinal fotoğraf").first
        val resultPanel = addPanel(right, "Boyama Sayfası", "Oluşturulan boyama sayfası")
        coloring = resultPanel.first
        progress = ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(Color.rgb(62,125,62))
            visibility = View.GONE
            contentDescription = "Boyama sayfası hazırlanıyor"
        }
        resultPanel.second.addView(progress, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))

        select = makeButton("Resim Seç") { chooseImage() }
        download = makeButton("Boyama İndir") { saveImage() }
        fun addButton(column: LinearLayout, button: Button) {
            val holder = FrameLayout(this)
            column.addView(holder, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(2) })
            holder.addView(button, FrameLayout.LayoutParams(-2, dp(34), Gravity.CENTER))
        }
        addButton(left, select)
        addButton(right, download)
        refreshButtons()

        val signature = textLabel("Muhammed Yusuf OLGUN", 12f, Color.rgb(155, 159, 159))
        page.addView(signature, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    }

    private inner class SquareFrame : FrameLayout(this@MainActivity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val side = View.MeasureSpec.getSize(widthMeasureSpec)
            val exact = View.MeasureSpec.makeMeasureSpec(side, View.MeasureSpec.EXACTLY)
            super.onMeasure(exact, exact)
        }
    }

    private inner class CompactButton : Button(this@MainActivity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val available = if (View.MeasureSpec.getMode(widthMeasureSpec) == View.MeasureSpec.UNSPECIFIED)
                dp(132) else View.MeasureSpec.getSize(widthMeasureSpec)
            val width = min(dp(132), available)
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), heightMeasureSpec)
        }
    }

    private fun makeButton(label: String, action: () -> Unit): Button = CompactButton().apply {
        text = label
        isAllCaps = false
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, TypedValue.COMPLEX_UNIT_SP)
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(Color.rgb(100,115,100), Color.rgb(24,60,26))))
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        maxLines = 1
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(6), 0, dp(6), 0)
        stateListAnimator = null
        backgroundTintList = null
        background = RippleDrawable(ColorStateList.valueOf(0x22358035),
            rounded(green, 7), rounded(Color.WHITE, 7))
        setOnClickListener { action() }
    }

    private fun refreshButtons() {
        select.isEnabled = !loading && !saving
        download.isEnabled = output != null && !loading && !saving
        progress.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun chooseImage() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }, OPEN_IMAGE)
        } catch (_: Exception) { toast("Fotoğraf seçici açılamadı.") }
    }

    @Deprecated("Legacy activity result API kept for dependency-free Android support.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            OPEN_IMAGE -> {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                catch (_: SecurityException) {}
                loadImage(uri)
            }
            SAVE_IMAGE -> {
                val bitmap = output
                if (bitmap != null) writeDocument(uri, bitmap)
                else if (loading) pendingSaveUri = uri
                else toast("Önce bir resim seçin.")
            }
        }
    }

    private fun loadImage(uri: Uri) {
        if (selectedUri != null && selectedUri != uri) {
            try { contentResolver.releasePersistableUriPermission(selectedUri!!, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) {}
        }
        selectedUri = uri
        val token = ++generation
        loading = true
        output = null
        original.setImageDrawable(null)
        coloring.setImageDrawable(null)
        refreshButtons()
        executor.execute {
            try {
                val photo = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    if (max(w,h)>MAX_SIDE) {
                        val scale = MAX_SIDE.toDouble()/max(w,h)
                        decoder.setTargetSize(max(1,(w*scale).toInt()),max(1,(h*scale).toInt()))
                    }
                }
                val width=photo.width; val height=photo.height
                val pixels=IntArray(width*height)
                photo.getPixels(pixels,0,width,0,0,width,height)
                val lines=ColoringEngine.outline(pixels,width,height)
                val result=Bitmap.createBitmap(lines,width,height,Bitmap.Config.ARGB_8888)
                runOnUiThread {
                    if (isDestroyed || generation!=token) return@runOnUiThread
                    original.setImageBitmap(photo)
                    coloring.setImageBitmap(result)
                    output=result
                    loading=false
                    refreshButtons()
                    pendingSaveUri?.let { target -> pendingSaveUri=null; writeDocument(target,result) }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (isDestroyed || generation!=token) return@runOnUiThread
                    loading=false
                    pendingSaveUri=null
                    refreshButtons()
                    toast("Resim açılamadı veya işlenemedi.")
                }
            } catch (_: OutOfMemoryError) {
                runOnUiThread {
                    if (isDestroyed || generation!=token) return@runOnUiThread
                    loading=false
                    pendingSaveUri=null
                    refreshButtons()
                    toast("Resim çok büyük. Daha küçük bir fotoğraf seçin.")
                }
            }
        }
    }

    private fun fileName(): String = "Boyama_" +
        SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".png"

    private fun saveImage() {
        val bitmap=output ?: return
        if (Build.VERSION.SDK_INT >= 29) {
            saving=true
            refreshButtons()
            executor.execute {
                var uri: Uri?=null
                val name=fileName()
                try {
                    uri=contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME,name)
                        put(MediaStore.MediaColumns.MIME_TYPE,"image/png")
                        put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.MediaColumns.IS_PENDING,1)
                    }) ?: error("Dosya oluşturulamadı")
                    contentResolver.openOutputStream(uri)?.use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    } ?: error("Dosya yazılamadı")
                    check(contentResolver.update(uri,ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING,0)
                    },null,null)>0)
                    finishSave("İndirilenler'e kaydedildi.")
                } catch (_: Exception) {
                    uri?.let { try { contentResolver.delete(it,null,null) } catch (_: Exception) {} }
                    finishSave("Boyama sayfası kaydedilemedi.")
                }
            }
        } else {
            try {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type="image/png"
                    putExtra(Intent.EXTRA_TITLE,fileName())
                },SAVE_IMAGE)
            } catch (_: Exception) { toast("Dosya seçici açılamadı.") }
        }
    }

    private fun writeDocument(uri: Uri, bitmap: Bitmap) {
        saving=true
        refreshButtons()
        executor.execute {
            try {
                contentResolver.openOutputStream(uri,"w")?.use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                } ?: error("Dosya yazılamadı")
                finishSave("Boyama sayfası kaydedildi.")
            } catch (_: Exception) { finishSave("Boyama sayfası kaydedilemedi.") }
        }
    }

    private fun finishSave(message: String) = runOnUiThread {
        if (!isDestroyed) {
            saving=false
            refreshButtons()
            toast(message)
        }
    }

    private fun toast(message: String) = Toast.makeText(this,message,Toast.LENGTH_SHORT).show()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("selectedUri",selectedUri?.toString())
        outState.putString("pendingSaveUri",pendingSaveUri?.toString())
    }

    override fun onDestroy() {
        generation++
        executor.shutdown()
        super.onDestroy()
    }
}
