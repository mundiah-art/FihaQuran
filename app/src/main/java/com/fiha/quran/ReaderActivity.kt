package com.fiha.quran

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.LruCache
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.abs

/** Pembaca mushaf per halaman. Geser ke KANAN = halaman berikutnya (arah baca Arab). */
class ReaderActivity : Activity() {

    companion object {
        const val EXTRA_PAGE = "page"
        private const val REQ_INDEX = 10
        private val INVERT = ColorMatrixColorFilter(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        private val PAPER = Color.rgb(0xFB, 0xF7, 0xEC)
        private const val BAR_BG = 0xCC000000.toInt()
    }

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var image: ImageView
    private lateinit var topBar: LinearLayout
    private lateinit var titleText: TextView
    private lateinit var subText: TextView
    private lateinit var bottomBar: LinearLayout
    private lateinit var bookmarkBtn: TextView
    private lateinit var nightBtn: TextView
    private lateinit var gestures: GestureDetector

    private var page = 1
    private var barsVisible = true
    private val cache = LruCache<Int, Bitmap>(5)
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Storage.hasPermission(this)) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        prefs = Prefs(this)
        page = (savedInstanceState?.getInt(EXTRA_PAGE) ?: intent.getIntExtra(EXTRA_PAGE, prefs.lastPage))
            .coerceIn(1, QuranData.TOTAL_PAGES)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        applyNightMode()
        goTo(page, 0, force = true)
    }

    private fun buildUi() {
        root = FrameLayout(this)
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BAR_BG)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        titleText = TextView(this).apply { setTextColor(Color.WHITE); textSize = 17f }
        subText = TextView(this).apply { setTextColor(0xFFCCCCCC.toInt()); textSize = 13f }
        topBar.addView(titleText)
        topBar.addView(subText)
        root.addView(topBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(BAR_BG)
        }
        bookmarkBtn = barButton("☆ Tanda") { toggleBookmark() }
        nightBtn = barButton("🌙 Malam") {
            prefs.nightMode = !prefs.nightMode
            applyNightMode()
        }
        bottomBar.addView(barButton("☰ Daftar") { openIndex() }, weightParams())
        bottomBar.addView(bookmarkBtn, weightParams())
        bottomBar.addView(nightBtn, weightParams())
        bottomBar.addView(barButton("# Hal.") { showGoToDialog() }, weightParams())
        root.addView(bottomBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        root.setOnApplyWindowInsetsListener { _, insets ->
            val (top, bottom) = systemBarInsets(insets)
            topBar.setPadding(dp(16), dp(10) + top, dp(16), dp(10))
            bottomBar.setPadding(0, 0, 0, bottom)
            insets
        }

        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                toggleBars()
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (abs(velocityX) < abs(velocityY) || abs(velocityX) < 500f) return false
                if (velocityX > 0) goTo(page + 1, +1) else goTo(page - 1, -1)
                return true
            }
        })
        image.setOnTouchListener { _, ev -> gestures.onTouchEvent(ev) }

        setContentView(root)
    }

    @Suppress("DEPRECATION")
    private fun systemBarInsets(insets: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val i = insets.getInsets(WindowInsets.Type.systemBars())
            i.top to i.bottom
        } else {
            insets.systemWindowInsetTop to insets.systemWindowInsetBottom
        }

    private fun barButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(0, dp(14), 0, dp(14))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    // ---------------------------------------------------------------- halaman

    private fun goTo(target: Int, direction: Int, force: Boolean = false) {
        if (target !in 1..QuranData.TOTAL_PAGES) return
        if (target == page && !force) return
        page = target
        updateBars()

        val cached = cache.get(target)
        if (cached != null) {
            display(cached, direction)
        } else {
            executor.execute {
                val bmp = decode(target)
                main.post {
                    if (bmp != null) cache.put(target, bmp)
                    if (target == page && !isDestroyed) {
                        if (bmp != null) display(bmp, direction) else showMissing(target)
                    }
                }
            }
        }
        prefetch(target)
    }

    private fun prefetch(center: Int) {
        for (n in intArrayOf(center + 1, center - 1)) {
            if (n in 1..QuranData.TOTAL_PAGES && cache.get(n) == null) {
                executor.execute {
                    val bmp = decode(n) ?: return@execute
                    main.post { cache.put(n, bmp) }
                }
            }
        }
    }

    private fun decode(p: Int): Bitmap? {
        val f = Storage.pageFile(p)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        val screenW = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= screenW) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun display(bmp: Bitmap, direction: Int) {
        image.setImageBitmap(bmp)
        if (direction != 0 && image.width > 0) {
            image.animate().cancel()
            image.translationX = -direction * image.width * 0.25f
            image.alpha = 0.4f
            image.animate().translationX(0f).alpha(1f).setDuration(180).start()
        }
    }

    private fun showMissing(p: Int) {
        image.setImageDrawable(null)
        Toast.makeText(this, "Halaman $p tidak ditemukan di ${Storage.pagesDir.path}", Toast.LENGTH_LONG).show()
    }

    // ---------------------------------------------------------------- UI

    private fun updateBars() {
        val s = QuranData.surahIndexForPage(page)
        titleText.text = "${s + 1}. ${QuranData.SURAH_NAMES[s]}"
        subText.text = "Juz ${QuranData.juzForPage(page)} • Halaman $page / ${QuranData.TOTAL_PAGES}"
        bookmarkBtn.text = if (prefs.isBookmarked(page)) "★ Tanda" else "☆ Tanda"
    }

    private fun toggleBars() {
        barsVisible = !barsVisible
        val v = if (barsVisible) View.VISIBLE else View.GONE
        topBar.visibility = v
        bottomBar.visibility = v
        applySystemUi()
    }

    @Suppress("DEPRECATION")
    private fun applySystemUi() {
        window.decorView.systemUiVisibility = if (barsVisible) 0 else
            (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
    }

    private fun applyNightMode() {
        val night = prefs.nightMode
        root.setBackgroundColor(if (night) Color.BLACK else PAPER)
        image.colorFilter = if (night) INVERT else null
        nightBtn.text = if (night) "☀ Siang" else "🌙 Malam"
    }

    private fun toggleBookmark() {
        val added = prefs.toggleBookmark(page)
        updateBars()
        Toast.makeText(this, if (added) "Halaman $page ditandai" else "Tanda dihapus", Toast.LENGTH_SHORT).show()
    }

    private fun openIndex() {
        @Suppress("DEPRECATION")
        startActivityForResult(
            Intent(this, IndexActivity::class.java).putExtra(IndexActivity.EXTRA_CURRENT, page),
            REQ_INDEX
        )
    }

    private fun showGoToDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1 – ${QuranData.TOTAL_PAGES}"
            setText(page.toString())
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle("Lompat ke halaman")
            .setView(input)
            .setPositiveButton("Buka") { _, _ ->
                val p = input.text.toString().toIntOrNull()
                if (p != null && p in 1..QuranData.TOTAL_PAGES) goTo(p, 0)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_INDEX && resultCode == RESULT_OK) {
            val p = data?.getIntExtra(EXTRA_PAGE, -1) ?: -1
            if (p in 1..QuranData.TOTAL_PAGES) goTo(p, 0)
        }
        if (::prefs.isInitialized) updateBars()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(EXTRA_PAGE, page)
    }

    override fun onPause() {
        super.onPause()
        if (::prefs.isInitialized) prefs.lastPage = page
    }

    override fun onDestroy() {
        executor.shutdownNow()
        cache.evictAll()
        super.onDestroy()
    }
}
