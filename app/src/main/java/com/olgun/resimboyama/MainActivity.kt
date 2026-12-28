package com.olgun.resimboyama

import android.app.Activity
import android.content.ClipData
import android.content.pm.ActivityInfo
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.text.TextUtils
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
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
        private const val TAKE_PHOTO = 103
        private const val MAX_SIDE = 2048
    }

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var original: ImageView
    private lateinit var coloring: ImageView
    private lateinit var camera: Button
    private lateinit var select: Button
    private lateinit var mainContent: ScrollView
    private lateinit var fullscreenView: ImageView
    private lateinit var download: Button
    private lateinit var progress: ProgressBar
    private var selectedUri: Uri? = null
    private var pendingSaveUri: Uri? = null
    private var pendingCapturePath: String? = null
    private var activeCapturePath: String? = null
    private var fullscreen = false
    private var restoreFullscreen = false
    private var returnOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var output: Bitmap? = null
    private var generation = 0
    private var loading = false
    private var saving = false

    private val ink = Color.rgb(30, 34, 34)
    private val lightGray = Color.rgb(188, 192, 192)
    private val green = Color.rgb(211, 241, 211)
    private val lightBlue = Color.rgb(207, 233, 255)
    private val lightRed = Color.rgb(255, 210, 210)

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(value: Int): Int = dp(value.toFloat())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        selectedUri = savedInstanceState?.getString("selectedUri")?.let(Uri::parse)
        pendingSaveUri = savedInstanceState?.getString("pendingSaveUri")?.let(Uri::parse)
        pendingCapturePath = savedInstanceState?.getString("pendingCapturePath")
        activeCapturePath = savedInstanceState?.getString("activeCapturePath")
        restoreFullscreen = savedInstanceState?.getBoolean("fullscreen", false) == true
        if (restoreFullscreen) returnOrientation = savedInstanceState?.getInt("returnOrientation", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        pruneCameraFiles()
        refreshButtons()
        selectedUri?.let(::loadImage)
    }

    // Keep ordinary system insets on older devices. Target 35 uses
    // edge-to-edge on Android 15+, so apply its safe areas after attachment.
    @Suppress("DEPRECATION")
    private fun configureWindow(root: View) {
        if (Build.VERSION.SDK_INT >= 35) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
            root.post {
                if (!isDestroyed) {
                    val appearance = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    window.insetsController?.setSystemBarsAppearance(appearance, appearance)
                    root.requestApplyInsets()
                }
            }
        } else {
            window.statusBarColor = Color.WHITE
            window.navigationBarColor = Color.WHITE
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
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
        mainContent = root
        val shell = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        shell.addView(root, FrameLayout.LayoutParams(-1, -1))
        fullscreenView = ImageView(this).apply {
            setBackgroundColor(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Tam ekran boyama sayfası"
            visibility = View.GONE
            isFocusable = true
            if (Build.VERSION.SDK_INT >= 30) {
                setOnApplyWindowInsetsListener { view, insets ->
                    val cutout = insets.getInsets(WindowInsets.Type.displayCutout())
                    view.setPadding(cutout.left, cutout.top, cutout.right, cutout.bottom)
                    insets
                }
            }
        }
        shell.addView(fullscreenView, FrameLayout.LayoutParams(-1, -1))
        setContentView(shell)
        configureWindow(root)
        fullscreenView.setOnClickListener { exitFullscreen() }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(12))
            gravity = Gravity.TOP
        }
        root.addView(page, FrameLayout.LayoutParams(-1, -2))

        val title = textLabel("Resim Boyama", 20f, Color.WHITE, true).apply {
            background = rounded(Color.BLACK, 19)
            isFocusable = true
            setOnClickListener { resetPreviews() }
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

        fun addPanel(column: LinearLayout, label: String, description: String): Pair<ImageView, FrameLayout> {
            val heading = textLabel(label, 12f, ink, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            column.addView(heading, LinearLayout.LayoutParams(-1, dp(23)))
            val square = FrameLayout(this).apply {
                background = rounded(Color.WHITE, 2, lightGray)
                setPadding(dp(1), dp(1), dp(1), dp(1))
            }
            column.addView(square, LinearLayout.LayoutParams(-1, dp(140)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = description
            }
            square.addView(image, FrameLayout.LayoutParams(-1, -1))
            return image to square
        }

        val originalPanel = addPanel(left, "Orijinal Fotoğraf", "Seçilen orijinal fotoğraf")
        original = originalPanel.first
        val resultPanel = addPanel(right, "Boyama Sayfası", "Oluşturulan boyama sayfası")
        coloring = resultPanel.first
        coloring.isFocusable = true
        coloring.setOnClickListener { showFullscreen() }
        progress = ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(Color.rgb(62,125,62))
            visibility = View.GONE
            contentDescription = "Boyama sayfası hazırlanıyor"
        }
        resultPanel.second.addView(progress, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))

        camera = makeButton("Kamera", lightBlue) { takePhoto() }
        select = makeButton("Foto", green) { chooseImage() }
        download = makeButton("Boyama İndir", lightRed) { saveImage() }

        val cameraRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
        }
        // Both control rows use the exact same measured width as their preview square.
        // The spacing is inside the left row, so the buttons never overflow the square.
        left.addView(cameraRow, LinearLayout.LayoutParams(-1, dp(26)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(6)
        })
        cameraRow.addView(camera, LinearLayout.LayoutParams(0, -1, 0.5f))
        cameraRow.addView(select, LinearLayout.LayoutParams(0, -1, 0.5f).apply { leftMargin = dp(6) })

        right.addView(download, LinearLayout.LayoutParams(-1, dp(26)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(6)
        })
        // Use only stock Android widgets. Compute exact sizes after the width
        // is known and whenever the available display width changes.
        fun resizePanels() {
            val side = min(left.width, right.width)
            if (side <= 0) return
            for (square in listOf(originalPanel.second, resultPanel.second)) {
                val params = square.layoutParams
                if (params.width != side || params.height != side) {
                    params.width = side
                    params.height = side
                    square.layoutParams = params
                }
            }
            for (control in listOf(cameraRow, download)) {
                val params = control.layoutParams
                if (params.width != side) {
                    params.width = side
                    control.layoutParams = params
                }
            }
        }
        previews.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> resizePanels() }
        previews.post { resizePanels() }
        refreshButtons()

        val signature = textLabel("Muhammed Yusuf OLGUN", 12f, Color.rgb(155, 159, 159))
        page.addView(signature, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    }

    private fun makeButton(label: String, fill: Int, action: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(ink)
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setMinWidth(0)
        setMinimumWidth(0)
        setMinHeight(0)
        setMinimumHeight(0)
        setPadding(dp(4), 0, dp(4), 0)
        stateListAnimator = null
        backgroundTintList = null
        background = rounded(fill, 7)
        setOnClickListener { action() }
    }

    private fun refreshButtons() {
        val canChoose = !loading && !saving && pendingCapturePath == null
        camera.isEnabled = canChoose
        select.isEnabled = canChoose
        download.isEnabled = output != null && !loading && !saving
        download.alpha = if (download.isEnabled) 1f else 0.65f
        progress.visibility = if (loading) View.VISIBLE else View.GONE
    }

    // Reset the workspace without deleting user-selected originals or saved PNGs.
    // Invalidate in-flight conversions so a late background result cannot repopulate it.
    private fun resetPreviews() {
        generation++
        restoreFullscreen = false
        if (fullscreen) exitFullscreen()
        val uri = selectedUri
        if (uri != null && activeCapturePath == null) {
            try {
                contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
        }
        selectedUri = null
        pendingSaveUri = null
        activeCapturePath?.let { File(it).delete() }
        activeCapturePath = null
        pendingCapturePath?.let { File(it).delete() }
        pendingCapturePath = null
        loading = false
        output = null
        original.setImageDrawable(null)
        coloring.setImageDrawable(null)
        fullscreenView.setImageDrawable(null)
        refreshButtons()
    }

    private fun showFullscreen(keepOrientation: Boolean = false) {
        val bitmap = output ?: return
        if (fullscreen) return
        if (!keepOrientation) returnOrientation = requestedOrientation
        fullscreen = true
        fullscreenView.setImageBitmap(bitmap)
        mainContent.visibility = View.GONE
        fullscreenView.visibility = View.VISIBLE
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        hideSystemBars()
        fullscreenView.requestApplyInsets()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(WindowInsets.Type.systemBars())
            }
        } else {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    @Suppress("DEPRECATION")
    private fun exitFullscreen() {
        if (!fullscreen) return
        fullscreen = false
        restoreFullscreen = false
        fullscreenView.visibility = View.GONE
        fullscreenView.setImageDrawable(null)
        mainContent.visibility = View.VISIBLE
        requestedOrientation = returnOrientation
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.show(WindowInsets.Type.systemBars())
        }
        configureWindow(mainContent)
        mainContent.requestApplyInsets()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && fullscreen) hideSystemBars()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (fullscreen) exitFullscreen() else super.onBackPressed()
    }

    private fun cameraDirectory(): File = File(filesDir, "camera")

    private fun cameraUri(file: File): Uri =
        FileProvider.getUriForFile(this, "${packageName}.camera", file)

    private fun pruneCameraFiles() {
        cameraDirectory().listFiles()?.forEach { file ->
            if (file.absolutePath != activeCapturePath && file.absolutePath != pendingCapturePath &&
                file.name.startsWith("capture_")) file.delete()
        }
    }

    private fun takePhoto() {
        if (pendingCapturePath != null || loading || saving) return
        try {
            val directory = cameraDirectory()
            check(directory.isDirectory || directory.mkdirs())
            val photo = File.createTempFile("capture_", ".jpg", directory)
            pendingCapturePath = photo.absolutePath
            val uri = cameraUri(photo)
            refreshButtons()
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                clipData = ClipData.newRawUri("Resim Boyama", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            startActivityForResult(intent, TAKE_PHOTO)
        } catch (_: Exception) {
            pendingCapturePath?.let { File(it).delete() }
            pendingCapturePath = null
            refreshButtons()
            toast("Kamera açılamadı.")
        }
    }

    @Suppress("DEPRECATION")
    private fun acceptCameraPhoto(resultCode: Int, data: Intent?) {
        val file = pendingCapturePath?.let(::File)
        pendingCapturePath = null
        if (file == null) {
            refreshButtons()
            return
        }
        try {
            val uri = cameraUri(file)
            revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if (resultCode != RESULT_OK) {
                file.delete()
                refreshButtons()
                return
            }
            // Most camera apps honor EXTRA_OUTPUT and write the full resolution image.
            // A thumbnail-only camera is supported as a compatibility fallback.
            if (file.length() == 0L) {
                val thumbnail = if (Build.VERSION.SDK_INT >= 33)
                    data?.getParcelableExtra("data", Bitmap::class.java)
                else data?.getParcelableExtra<Bitmap>("data")
                if (thumbnail == null) error("Kamera görüntüsü boş")
                file.outputStream().use { check(thumbnail.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            }
            check(file.length() > 0L)
            val oldPath = activeCapturePath
            activeCapturePath = file.absolutePath
            if (oldPath != null && oldPath != activeCapturePath) File(oldPath).delete()
            loadImage(uri)
        } catch (_: Exception) {
            file.delete()
            if (activeCapturePath == file.absolutePath) activeCapturePath = null
            refreshButtons()
            toast("Çekilen fotoğraf açılamadı.")
        }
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
        if (requestCode == TAKE_PHOTO) {
            acceptCameraPhoto(resultCode, data)
            return
        }
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            OPEN_IMAGE -> {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                catch (_: Exception) {}
                val oldCamera = activeCapturePath
                activeCapturePath = null
                oldCamera?.let { File(it).delete() }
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
            catch (_: Exception) {}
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
                    if (restoreFullscreen) {
                        restoreFullscreen = false
                        showFullscreen(keepOrientation = true)
                    }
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
        outState.putString("pendingCapturePath",pendingCapturePath)
        outState.putString("activeCapturePath",activeCapturePath)
        outState.putBoolean("fullscreen",fullscreen || restoreFullscreen)
        outState.putInt("returnOrientation",returnOrientation)
    }

    override fun onDestroy() {
        generation++
        executor.shutdown()
        super.onDestroy()
    }
}
