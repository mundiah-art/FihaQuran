package com.fiha.quran

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

/**
 * Engine Renderer & Downloader untuk Mushaf Madinah **KFGQPC V2 (1421H Madani)**:
 * - Sumber Layout JSON: `zonetecde/mushaf-layout` (branch `v2`, folder `mushaf/QPC2/page-XXX.json`)
 * - Sumber Font Glyph Halaman: `qul.tarteel.ai` / `fonts.quran.ws` (`v2/ttf/p{page}.ttf`)
 * - Sumber Font Basmalah: `QPC2BSML.ttf` (dibundel di `assets/qpc_v2_bsml.ttf`)
 * - Contoh Halaman 604 (Surat Al-Ikhlas & Mu'awwidzatain: Al-Falaq, An-Nas) dibundel penuh di dalam APK
 *   sehingga perbandingan visual Classic vs V2 1421H Madani di Pengaturan dapat langsung dilihat secara offline!
 */
object QpcV2PageRenderer {

    private const val PAGE_WIDTH = 1024
    private const val PAGE_HEIGHT = 1656

    private const val QUL_V2_TTF_BASE = "https://static-cdn.tarteel.ai/qul/fonts/quran_fonts/v2/ttf"
    private const val ZONETEC_V2_JSON_BASE =
        "https://raw.githubusercontent.com/zonetecde/mushaf-layout/refs/heads/v2/mushaf/QPC2"

    @Volatile
    private var cachedBasmalaTypeface: Typeface? = null

    @Volatile
    private var cachedArabicHeaderTypeface: Typeface? = null

    @Volatile
    private var cachedClassicPreview604: Bitmap? = null

    @Volatile
    private var cachedV2Preview604: Bitmap? = null

    val isBatchDownloading = AtomicBoolean(false)

    @Volatile
    var batchDoneCount: Int = 0
        private set

    @Volatile
    var batchTotalCount: Int = QuranData.TOTAL_PAGES
        private set

    private fun getBasmalaTypeface(context: Context): Typeface {
        cachedBasmalaTypeface?.let { return it }
        val tf = Typeface.createFromAsset(context.assets, "qpc_v2_bsml.ttf")
        cachedBasmalaTypeface = tf
        return tf
    }

    private fun getArabicHeaderTypeface(context: Context): Typeface {
        cachedArabicHeaderTypeface?.let { return it }
        val tf = runCatching {
            androidx.core.content.res.ResourcesCompat.getFont(context, R.font.mushaf_arabic)
        }.getOrNull() ?: Typeface.SERIF
        cachedArabicHeaderTypeface = tf
        return tf
    }

    /**
     * Memuat gambar contoh Halaman 604 (Surat Al-Ikhlas, Al-Falaq, An-Nas) versi Classic.
     */
    suspend fun loadClassicPreview604(context: Context): Bitmap? = withContext(Dispatchers.IO) {
        cachedClassicPreview604?.let { if (!it.isRecycled) return@withContext it }
        val sdFile = Storage.pageFile(604)
        val bmp = if (sdFile.exists()) {
            BitmapFactory.decodeFile(sdFile.path)
        } else {
            runCatching {
                context.assets.open("preview_classic_604.png").use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        cachedClassicPreview604 = bmp
        bmp
    }

    /**
     * Memuat gambar contoh Halaman 604 (Surat Al-Ikhlas, Al-Falaq, An-Nas) versi KFGQPC V2 (1421H Madani)
     * menggunakan font `qpc_v2_p604.ttf` dan `qpc_v2_p604.json` yang sudah dibundel di `assets/`.
     */
    suspend fun loadV2Preview604(context: Context): Bitmap? = withContext(Dispatchers.IO) {
        cachedV2Preview604?.let { if (!it.isRecycled) return@withContext it }
        val bmp = loadOrRenderPage(context, 604, reqWidth = 1024)
        cachedV2Preview604 = bmp
        bmp
    }

    /**
     * Memuat atau merender halaman `page` (1..604) untuk edisi **KFGQPC V2 (1421H Madani)**:
     * 1. Jika sudah ada cache bitmap PNG di `/sdcard/FihaQuran/v2_1421h/pages/pageNNN.png`, langsung decode.
     * 2. Jika belum ada, ambil `page-NNN.json` dan `pNNN.ttf` (untuk halaman 604 diambil langsung dari `assets/`,
     *    untuk halaman 1..603 diunduh otomatis dari CDN & disimpan di `/sdcard/FihaQuran/v2_1421h/`),
     *    lalu render menjadi Bitmap `1024x1656` dan simpan sebagai PNG agar pembukaan berikutnya instan & 100% offline.
     */
    suspend fun loadOrRenderPage(
        context: Context,
        page: Int,
        reqWidth: Int
    ): Bitmap? = withContext(Dispatchers.IO) {
        val cachedPng = Storage.v2PageFile(page)
        if (cachedPng.exists() && cachedPng.length() > 1024) {
            decodeSampledFile(cachedPng, reqWidth)?.let { return@withContext it }
        }

        val (pageTypeface, pageJson) = loadPageFontAndJson(context, page) ?: return@withContext null
        val basmalaTypeface = getBasmalaTypeface(context)
        val headerTypeface = getArabicHeaderTypeface(context)

        val rendered = renderV2MushafBitmap(
            pageNumber = page,
            pageJson = pageJson,
            pageTypeface = pageTypeface,
            basmalaTypeface = basmalaTypeface,
            headerTypeface = headerTypeface
        )

        // Simpan hasil render ke /sdcard/FihaQuran/v2_1421h/pages/pageNNN.png jika izin penyimpanan tersedia
        if (Storage.hasPermission(context)) {
            runCatching {
                val dir = Storage.v2PagesDir
                if (!dir.exists()) dir.mkdirs()
                File(Storage.v2RootDir, ".nomedia").let { if (!it.exists()) it.createNewFile() }
                val tmp = File(dir, cachedPng.name + ".tmp")
                FileOutputStream(tmp).use { out ->
                    rendered.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (!tmp.renameTo(cachedPng)) {
                    cachedPng.delete()
                    tmp.renameTo(cachedPng)
                }
            }
        }

        rendered
    }

    private fun decodeSampledFile(file: File, reqWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqWidth) sample *= 2
        return BitmapFactory.decodeFile(
            file.path,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    private fun loadPageFontAndJson(context: Context, page: Int): Pair<Typeface, JSONObject>? {
        return try {
            if (page == 604) {
                val tf = Typeface.createFromAsset(context.assets, "qpc_v2_p604.ttf")
                val jsonStr = context.assets.open("qpc_v2_p604.json").bufferedReader().use { it.readText() }
                return tf to JSONObject(jsonStr)
            }

            val fontsDir = if (Storage.hasPermission(context)) {
                Storage.v2FontsDir
            } else {
                File(context.filesDir, "v2_1421h/fonts")
            }
            val jsonDir = if (Storage.hasPermission(context)) {
                Storage.v2JsonDir
            } else {
                File(context.filesDir, "v2_1421h/json")
            }
            if (!fontsDir.exists()) fontsDir.mkdirs()
            if (!jsonDir.exists()) jsonDir.mkdirs()

            val fontFile = File(fontsDir, String.format(Locale.ROOT, "p%03d.ttf", page))
            val jsonFile = File(jsonDir, String.format(Locale.ROOT, "page-%03d.json", page))

            if (!fontFile.exists() || fontFile.length() < 512) {
                downloadToFile("$QUL_V2_TTF_BASE/p$page.ttf", fontFile)
            }
            if (!jsonFile.exists() || jsonFile.length() < 32) {
                val padded = String.format(Locale.ROOT, "%03d", page)
                downloadToFile("$ZONETEC_V2_JSON_BASE/page-$padded.json", jsonFile)
            }

            val tf = Typeface.createFromFile(fontFile)
            val jsonObj = JSONObject(jsonFile.readText())
            tf to jsonObj
        } catch (_: Throwable) {
            null
        }
    }

    private fun downloadToFile(urlStr: String, target: File) {
        val tmp = File(target.parentFile, target.name + ".part")
        var lastError: Throwable? = null
        repeat(3) { attempt ->
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 25_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "FihaQuran-Android")
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("HTTP ${conn.responseCode} untuk $urlStr")
                }
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { out ->
                        input.copyTo(out, 32 * 1024)
                    }
                }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    tmp.renameTo(target)
                }
                return
            } catch (e: Throwable) {
                lastError = e
                try {
                    Thread.sleep(300L * (attempt + 1))
                } catch (_: InterruptedException) {
                }
            } finally {
                conn.disconnect()
            }
        }
        throw (lastError ?: IOException("Gagal mengunduh $urlStr"))
    }

    /**
     * Mengunduh dan merender seluruh 604 halaman KFGQPC V2 (1421H Madani) ke `/sdcard/FihaQuran/v2_1421h/pages`
     * agar siap dibaca 100% secara offline.
     */
    suspend fun downloadAllV2Pages(
        context: Context,
        onProgress: (done: Int, total: Int) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        if (!isBatchDownloading.compareAndSet(false, true)) return@withContext 0
        try {
            val missing = (1..QuranData.TOTAL_PAGES).filter { p ->
                val f = Storage.v2PageFile(p)
                !f.exists() || f.length() < 1024
            }
            val total = QuranData.TOTAL_PAGES
            val alreadyDone = total - missing.size
            val doneCounter = AtomicInteger(alreadyDone)
            val failCounter = AtomicInteger(0)
            batchTotalCount = total
            batchDoneCount = alreadyDone
            onProgress(alreadyDone, total)

            val gate = Semaphore(4)
            coroutineScope {
                missing.map { page ->
                    async {
                        gate.withPermit {
                            if (!isBatchDownloading.get()) return@withPermit
                            val bmp = loadOrRenderPage(context, page, reqWidth = PAGE_WIDTH)
                            if (bmp == null) {
                                failCounter.incrementAndGet()
                            }
                            val d = doneCounter.incrementAndGet()
                            batchDoneCount = d
                            onProgress(d, total)
                        }
                    }
                }.awaitAll()
            }
            failCounter.get()
        } finally {
            isBatchDownloading.set(false)
        }
    }

    fun cancelBatchDownload() {
        isBatchDownloading.set(false)
    }

    /**
     * Merender 1 halaman Mushaf KFGQPC V2 (1421H Madani) beresolusi `1024x1656`:
     * - Latar transparan dengan tinta hitam pekat (`#141414`), kompatibel dengan Mode Malam (`InvertColorMatrix`)
     *   maupun deteksi baris Stabilo Kuas Organik (`PageLayoutAnalyzer`).
     * - Mengikuti spesifikasi `zonetecde/mushaf-layout#v2` dan `zonetecde/mushaf-svelte`:
     *   15 baris per halaman (8 baris di tengah untuk halaman 1 & 2), header Surah berornamen klasik Madani,
     *   kaligrafi Basmalah (`QPC2BSML.ttf`), dan perataan penuh kanan-kiri (*justified*) pada baris ayat.
     */
    private fun renderV2MushafBitmap(
        pageNumber: Int,
        pageJson: JSONObject,
        pageTypeface: Typeface,
        basmalaTypeface: Typeface,
        headerTypeface: Typeface
    ): Bitmap {
        val bmp = Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val isSpecialOpeningPage = pageNumber <= 2
        val totalSlots = if (isSpecialOpeningPage) 8 else 15

        val padX = if (isSpecialOpeningPage) 118f else 56f
        val topMargin = if (isSpecialOpeningPage) 290f else 66f
        val bottomMargin = if (isSpecialOpeningPage) 290f else 74f
        val contentW = PAGE_WIDTH - padX * 2f
        val contentH = PAGE_HEIGHT - topMargin - bottomMargin
        val slotH = contentH / totalSlots.toFloat()

        val inkColor = Color.rgb(18, 18, 18)

        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = pageTypeface
            color = inkColor
            textSize = if (isSpecialOpeningPage) 60f else 56f
        }

        val basmalaPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = basmalaTypeface
            color = inkColor
            textAlign = Paint.Align.CENTER
            textSize = 52f
        }

        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = headerTypeface
            color = inkColor
            textAlign = Paint.Align.CENTER
            textSize = 37f
            isFakeBoldText = true
        }

        val frameStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.rgb(42, 42, 42)
            strokeWidth = 2.6f
        }

        val frameFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(18, 120, 105, 75)
        }

        val linesArr = pageJson.optJSONArray("lines") ?: return bmp
        val lineObjects = ArrayList<JSONObject>(linesArr.length())
        for (i in 0 until linesArr.length()) {
            linesArr.optJSONObject(i)?.let { lineObjects.add(it) }
        }

        // Pada halaman 1 & 2, bingkai berornamen mengelilingi 8 baris teks utama
        if (isSpecialOpeningPage) {
            val frameRect = RectF(
                padX - 38f,
                topMargin - 54f,
                PAGE_WIDTH - padX + 38f,
                PAGE_HEIGHT - bottomMargin + 54f
            )
            frameStrokePaint.strokeWidth = 3.5f
            canvas.drawRoundRect(frameRect, 22f, 22f, frameStrokePaint)
            val innerRect = RectF(
                frameRect.left + 10f,
                frameRect.top + 10f,
                frameRect.right - 10f,
                frameRect.bottom - 10f
            )
            frameStrokePaint.strokeWidth = 1.6f
            canvas.drawRoundRect(innerRect, 16f, 16f, frameStrokePaint)
        }

        for (idx in lineObjects.indices) {
            val lineObj = lineObjects[idx]
            val nextLineObj = lineObjects.getOrNull(idx + 1)
            val lineNum = lineObj.optInt("line", idx + 1).coerceIn(1, totalSlots)
            val type = lineObj.optString("type", "text")

            val slotTop = topMargin + (lineNum - 1) * slotH
            val slotCenterY = slotTop + slotH * 0.5f

            when (type) {
                "surah-header" -> {
                    val rawTitle = lineObj.optString("text", "")
                    val surahCode = lineObj.optString("surah", "").toIntOrNull()
                    val surahMeta = if (surahCode != null && surahCode in 1..114) {
                        QuranData.SURAHS[surahCode - 1]
                    } else null

                    drawMadaniSurahHeaderBanner(
                        canvas = canvas,
                        left = padX,
                        right = PAGE_WIDTH - padX,
                        centerY = slotCenterY,
                        bandHeight = (slotH * 0.84f).coerceAtMost(78f),
                        arabicTitle = rawTitle,
                        surahNumber = surahMeta?.number,
                        ayahCount = surahMeta?.ayahCount,
                        textPaint = headerTextPaint,
                        strokePaint = frameStrokePaint,
                        fillPaint = frameFillPaint
                    )
                }

                "basmala" -> {
                    val bsmlGlyph = lineObj.optString("qpcV2", "ﭑﭒﭓ").ifBlank { "ﭑﭒﭓ" }
                    val fm = basmalaPaint.fontMetrics
                    val baseline = slotCenterY - (fm.ascent + fm.descent) * 0.5f
                    canvas.drawText(bsmlGlyph, PAGE_WIDTH * 0.5f, baseline, basmalaPaint)
                }

                "text" -> {
                    val wordsArr = lineObj.optJSONArray("words") ?: continue
                    val wordGlyphs = ArrayList<String>(wordsArr.length())
                    for (wIdx in 0 until wordsArr.length()) {
                        val wObj = wordsArr.optJSONObject(wIdx) ?: continue
                        val g = wObj.optString("qpcV2", "").trim()
                        if (g.isNotEmpty()) {
                            // Jika satu entry berisi kata + nomor ayat (dipisah spasi "ﱄ ﱅ"),
                            // pisahkan menjadi token glyph individual agar jarak antar elemen merata rapi
                            for (part in g.split(' ')) {
                                val clean = part.trim()
                                if (clean.isNotEmpty()) wordGlyphs.add(clean)
                            }
                        }
                    }
                    if (wordGlyphs.isEmpty()) continue

                    val nextIsSurahHeader = nextLineObj?.optString("type") == "surah-header"
                    // Aturan perataan Mushaf Madinah (sesuai zonetecde/mushaf-svelte):
                    // - Halaman 1 & 2 rata tengah
                    // - Baris terakhir surat (diikuti surah-header) atau baris pendek di akhir Juz 30 rata tengah
                    val shouldJustify = !isSpecialOpeningPage &&
                        !nextIsSurahHeader &&
                        !(pageNumber >= 600 && (lineNum >= 14 || wordGlyphs.size <= 5))

                    drawQpcV2TextLine(
                        canvas = canvas,
                        glyphs = wordGlyphs,
                        left = padX,
                        right = PAGE_WIDTH - padX,
                        centerY = slotCenterY,
                        baseSize = if (isSpecialOpeningPage) 60f else 56f,
                        justify = shouldJustify,
                        paint = glyphPaint
                    )
                }
            }
        }

        return bmp
    }

    private fun drawQpcV2TextLine(
        canvas: Canvas,
        glyphs: List<String>,
        left: Float,
        right: Float,
        centerY: Float,
        baseSize: Float,
        justify: Boolean,
        paint: Paint
    ) {
        val availWidth = (right - left).coerceAtLeast(100f)
        paint.textSize = baseSize
        paint.textAlign = Paint.Align.LEFT

        val widths = FloatArray(glyphs.size) { i -> paint.measureText(glyphs[i]) }
        var totalGlyphWidth = widths.sum()
        val minGap = 8f
        val minRequired = totalGlyphWidth + minGap * (glyphs.size - 1).coerceAtLeast(0)

        // Jika baris padat melebihi lebar halaman, perkecil font secara proporsional agar tidak pernah terpotong
        if (minRequired > availWidth) {
            val scale = (availWidth / minRequired).coerceIn(0.72f, 1.0f)
            paint.textSize = baseSize * scale
            for (i in glyphs.indices) {
                widths[i] = paint.measureText(glyphs[i])
            }
            totalGlyphWidth = widths.sum()
        }

        val fm = paint.fontMetrics
        val baseline = centerY - (fm.ascent + fm.descent) * 0.5f

        if (!justify || glyphs.size <= 1) {
            val gap = 14f
            val lineW = totalGlyphWidth + gap * (glyphs.size - 1).coerceAtLeast(0)
            var curRight = (left + right + lineW) * 0.5f
            for (i in glyphs.indices) {
                val w = widths[i]
                canvas.drawText(glyphs[i], curRight - w, baseline, paint)
                curRight -= (w + gap)
            }
        } else {
            val naturalGap = 15f
            val maxAllowedGap = 46f
            val rawGap = (availWidth - totalGlyphWidth) / (glyphs.size - 1).toFloat()

            // Jika baris sangat pendek (rawGap terlalu lebar), rata tengahkan dengan jarak proporsional
            if (rawGap > maxAllowedGap) {
                val gap = min(rawGap, 24f)
                val lineW = totalGlyphWidth + gap * (glyphs.size - 1)
                var curRight = (left + right + lineW) * 0.5f
                for (i in glyphs.indices) {
                    val w = widths[i]
                    canvas.drawText(glyphs[i], curRight - w, baseline, paint)
                    curRight -= (w + gap)
                }
            } else {
                val gap = rawGap.coerceAtLeast(min(naturalGap, 6f))
                var curRight = right
                for (i in glyphs.indices) {
                    val w = widths[i]
                    val drawX = if (i == glyphs.lastIndex) left else (curRight - w)
                    canvas.drawText(glyphs[i], drawX, baseline, paint)
                    curRight -= (w + gap)
                }
            }
        }
    }

    private fun drawMadaniSurahHeaderBanner(
        canvas: Canvas,
        left: Float,
        right: Float,
        centerY: Float,
        bandHeight: Float,
        arabicTitle: String,
        surahNumber: Int?,
        ayahCount: Int?,
        textPaint: Paint,
        strokePaint: Paint,
        fillPaint: Paint
    ) {
        val top = centerY - bandHeight * 0.5f
        val bottom = centerY + bandHeight * 0.5f
        val outerRect = RectF(left, top, right, bottom)
        val innerRect = RectF(left + 6f, top + 6f, right - 6f, bottom - 6f)

        // Latar ornamen lembut + bingkai ganda khas Mushaf Madinah
        canvas.drawRoundRect(outerRect, 14f, 14f, fillPaint)
        strokePaint.strokeWidth = 2.4f
        canvas.drawRoundRect(outerRect, 14f, 14f, strokePaint)
        strokePaint.strokeWidth = 1.2f
        canvas.drawRoundRect(innerRect, 10f, 10f, strokePaint)

        // Medali ornamen di sisi kiri & kanan bingkai
        val wingW = 78f
        val leftMedallion = RectF(left + 14f, top + 11f, left + 14f + wingW, bottom - 11f)
        val rightMedallion = RectF(right - 14f - wingW, top + 11f, right - 14f, bottom - 11f)
        canvas.drawRoundRect(leftMedallion, 18f, 18f, strokePaint)
        canvas.drawRoundRect(rightMedallion, 18f, 18f, strokePaint)

        val smallTextSize = 20f
        val origSize = textPaint.textSize

        if (surahNumber != null) {
            textPaint.textSize = smallTextSize
            val fmSmall = textPaint.fontMetrics
            val smallBase = centerY - (fmSmall.ascent + fmSmall.descent) * 0.5f
            canvas.drawText("رقمها ${surahNumber.toArabicDigits()}", rightMedallion.centerX(), smallBase, textPaint)
        }
        if (ayahCount != null) {
            textPaint.textSize = smallTextSize
            val fmSmall = textPaint.fontMetrics
            val smallBase = centerY - (fmSmall.ascent + fmSmall.descent) * 0.5f
            canvas.drawText("آياتها ${ayahCount.toArabicDigits()}", leftMedallion.centerX(), smallBase, textPaint)
        }

        // Nama Surat di tengah bingkai
        textPaint.textSize = origSize
        val fm = textPaint.fontMetrics
        val baseline = centerY - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(arabicTitle, (left + right) * 0.5f, baseline, textPaint)
    }
}
