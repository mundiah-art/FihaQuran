package com.fiha.quran

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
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
 * - Menggunakan 100% glyph asli dari `QPC2BSML.ttf` (`assets/qpc_v2_bsml.ttf`), termasuk:
 *   1. **Bingkai Ornamen Surah Asli (`header-box`)**: Codepoint `U+FC20` (`64544`, `\uFC20`)
 *   2. **Kaligrafi Kata "سُورَةُ" + 114 Nama Surah Asli**:
 *      - Kata `"سُورَةُ"`: `U+FB8B` (`64395`)
 *      - Surah 1..37: `U+FB8C` (`64396`) .. `U+FBB0` (`64432`)
 *      - Surah 38..114: `U+FBD3` (`64467`) .. `U+FC1F` (`64543`)
 *   3. **Kaligrafi Basmalah Asli**: `U+FB51 U+FB52 U+FB53` (`ﭑﭒﭓ`) atau ligatur penuh `U+FC21` (`\uFC21`).
 * - Mengadopsi algoritma tata letak `quran/quran.com-images` (`lib/Quran/Image/Page.pm`):
 *   - `width = 1024`, `height = 1656` (`1024 * PHI`)
 *   - Baris teks tidak diberi spasi buatan berlebih karena setiap glyph halaman QPC V2 sudah
 *     memiliki lebar advance proporsional asli dari King Fahd Complex (cukup diratakan di tengah / justified tipis).
 */
object QpcV2PageRenderer {

    private const val PAGE_WIDTH = 1024
    private const val PAGE_HEIGHT = 1656

    private const val QUL_V2_TTF_BASE = "https://static-cdn.tarteel.ai/qul/fonts/quran_fonts/v2/ttf"
    private const val ZONETEC_V2_JSON_BASE =
        "https://raw.githubusercontent.com/zonetecde/mushaf-layout/refs/heads/v2/mushaf/QPC2"

    /** Codepoint glyph bingkai ornamen header Surah asli di QPC2BSML.ttf (`64544`). */
    private const val GLYPH_HEADER_BOX: Char = '\uFC20'

    /** Codepoint glyph kaligrafi kata "سُورَةُ" di QPC2BSML.ttf (`64395`). */
    private const val GLYPH_SURAH_PREFIX: Char = '\uFB8B'

    /**
     * Mengembalikan karakter glyph kaligrafi nama Surah (1..114) di dalam `QPC2BSML.ttf`
     * sesuai tabel database `quran/quran.com-images` (`sql/02-database.sql`).
     */
    fun surahCalligraphyGlyph(surahNumber: Int): Char {
        val s = surahNumber.coerceIn(1, 114)
        val code = if (s <= 37) {
            64395 + s // 1 -> 64396 (0xFB8C) .. 37 -> 64432 (0xFBB0)
        } else {
            64467 + (s - 38) // 38 -> 64467 (0xFBD3) .. 114 -> 64543 (0xFC1F)
        }
        return code.toChar()
    }

    @Volatile
    private var cachedBasmalaTypeface: Typeface? = null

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
     * menggunakan font `qpc_v2_p604.ttf`, `qpc_v2_bsml.ttf`, dan `qpc_v2_p604.json` yang sudah dibundel di `assets/`.
     */
    suspend fun loadV2Preview604(context: Context): Bitmap? = withContext(Dispatchers.IO) {
        cachedV2Preview604?.let { if (!it.isRecycled) return@withContext it }
        val (pageTypeface, pageJson) = loadPageFontAndJson(context, 604) ?: return@withContext null
        val basmalaTypeface = getBasmalaTypeface(context)
        val bmp = renderV2MushafBitmap(
            pageNumber = 604,
            pageJson = pageJson,
            pageTypeface = pageTypeface,
            basmalaTypeface = basmalaTypeface
        )
        cachedV2Preview604 = bmp
        bmp
    }

    /**
     * Memuat atau merender halaman `page` (1..604) untuk edisi **KFGQPC V2 (1421H Madani)**.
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

        val rendered = renderV2MushafBitmap(
            pageNumber = page,
            pageJson = pageJson,
            pageTypeface = pageTypeface,
            basmalaTypeface = basmalaTypeface
        )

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
                    Thread.sleep(250L * (attempt + 1))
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
     * dengan 6 worker paralel agar jauh lebih cepat dan sesudahnya 100% instan seperti Classic.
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

            val gate = Semaphore(6)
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
     * Merender 1 halaman Mushaf KFGQPC V2 (1421H Madani) beresolusi `1024x1656`
     * persis seperti algoritma `quran/quran.com-images` (`lib/Quran/Image/Page.pm`):
     * - Bingkai Surah memakai glyph `U+FC20` (`header-box`) dari `QPC2BSML.ttf`
     * - Nama Surah di dalam bingkai memakai glyph kaligrafi asli `U+FB8C..U+FC1F` + `U+FB8B` (`سُورَةُ`) dari `QPC2BSML.ttf`
     * - Basmalah memakai glyph `ﭑﭒﭓ` dari `QPC2BSML.ttf`
     * - Teks ayat memakai font halaman `p{page}.ttf` (`QPC V2 1421H`) yang dirangkai rapat sesuai advance glyph aslinya.
     */
    private fun renderV2MushafBitmap(
        pageNumber: Int,
        pageJson: JSONObject,
        pageTypeface: Typeface,
        basmalaTypeface: Typeface
    ): Bitmap {
        val bmp = Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val isSpecialOpeningPage = pageNumber <= 2
        val totalSlots = if (isSpecialOpeningPage) 8 else 15

        // Di Page.pm: width = 1024, ptsize = int(1024 / 21) = 48pt (pada 96 DPI ~ 64px)
        val padX = if (isSpecialOpeningPage) 110f else 44f
        val topMargin = if (isSpecialOpeningPage) 250f else 48f
        val bottomMargin = if (isSpecialOpeningPage) 250f else 58f
        val contentH = PAGE_HEIGHT - topMargin - bottomMargin
        val slotH = contentH / totalSlots.toFloat()

        val inkColor = Color.BLACK

        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = pageTypeface
            color = inkColor
            textSize = if (pageNumber == 270) 60f else 64f
        }

        val bsmlOrnamentsPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = basmalaTypeface
            color = inkColor
        }

        val boundsRect = Rect()

        val linesArr = pageJson.optJSONArray("lines") ?: return bmp
        val lineObjects = ArrayList<JSONObject>(linesArr.length())
        for (i in 0 until linesArr.length()) {
            linesArr.optJSONObject(i)?.let { lineObjects.add(it) }
        }

        for (idx in lineObjects.indices) {
            val lineObj = lineObjects[idx]
            val lineNum = lineObj.optInt("line", idx + 1).coerceIn(1, totalSlots)
            val type = lineObj.optString("type", "text")

            val slotTop = topMargin + (lineNum - 1) * slotH
            val slotCenterY = slotTop + slotH * 0.5f

            when (type) {
                "surah-header" -> {
                    val surahCode = lineObj.optString("surah", "").toIntOrNull() ?: 1
                    drawAuthenticQpcSurahHeader(
                        canvas = canvas,
                        centerY = slotCenterY,
                        surahNumber = surahCode,
                        paint = bsmlOrnamentsPaint,
                        boundsRect = boundsRect
                    )
                }

                "basmala" -> {
                    // Di database quran.com-images: Basmalah adalah glyph U+FB53, U+FB52, U+FB51
                    // atau ligatur utuh U+FC21 (gid 519). Kita gambar dengan ukuran proporsional Page.pm (64px).
                    val bsmlStr = "ﭓﭒﭑ"
                    drawCenteredGlyphString(
                        canvas = canvas,
                        text = bsmlStr,
                        centerX = PAGE_WIDTH * 0.5f,
                        centerY = slotCenterY,
                        textSize = 64f,
                        paint = bsmlOrnamentsPaint,
                        boundsRect = boundsRect
                    )
                }

                "text" -> {
                    val wordsArr = lineObj.optJSONArray("words") ?: continue
                    val wordGlyphs = ArrayList<String>(wordsArr.length())
                    for (wIdx in 0 until wordsArr.length()) {
                        val wObj = wordsArr.optJSONObject(wIdx) ?: continue
                        val g = wObj.optString("qpcV2", "").trim()
                        if (g.isNotEmpty()) {
                            // Di dalam QPC V2 JSON, kata dan nomor ayat dipisahkan spasi ("ﱄ ﱅ"),
                            // sedangkan di Page.pm semua glyph pada satu baris digabung langsung tanpa karakter spasi ASCII
                            for (part in g.split(' ')) {
                                val clean = part.trim()
                                if (clean.isNotEmpty()) wordGlyphs.add(clean)
                            }
                        }
                    }
                    if (wordGlyphs.isEmpty()) continue

                    drawAuthenticQpcV2TextLine(
                        canvas = canvas,
                        glyphs = wordGlyphs,
                        left = padX,
                        right = PAGE_WIDTH - padX,
                        centerY = slotCenterY,
                        baseSize = if (pageNumber == 270) 60f else 64f,
                        paint = glyphPaint,
                        boundsRect = boundsRect
                    )
                }
            }
        }

        return bmp
    }

    /**
     * Menggambar Header Surah 100% identik dengan `quran.com-images` (`Page.pm` + `02-database.sql`):
     * 1. Menggambar ornamen bingkai penuh `header-box` (`U+FC20`) dengan `ptsize * 1.8` (~115px) tepat di tengah halaman.
     * 2. Menggambar kaligrafi nama Surah (`surahCalligraphyGlyph(surahNumber)`) + kata `"سُورَةُ"` (`U+FB8B`)
     *    di tengah dalam bingkai ornamen tersebut!
     */
    private fun drawAuthenticQpcSurahHeader(
        canvas: Canvas,
        centerY: Float,
        surahNumber: Int,
        paint: Paint,
        boundsRect: Rect
    ) {
        // 1. Gambar ornamen bingkai `header-box` (U+FC20)
        // Di Page.pm: $glyph->{ptsize} = $page->{ptsize} * 1.8;
        // Lebar glyph U+FC20 adalah 16286 unit (pada upem=2048 -> ~7.95 * textSize).
        // Agar lebar bingkai ~936px (sama persis dengan page604.png Classic!), textSize = 936 / 7.952 = 117.7f
        val frameStr = GLYPH_HEADER_BOX.toString()
        drawCenteredGlyphString(
            canvas = canvas,
            text = frameStr,
            centerX = PAGE_WIDTH * 0.5f,
            centerY = centerY,
            textSize = 117.5f,
            paint = paint,
            boundsRect = boundsRect
        )

        // 2. Gambar kaligrafi nama Surah + "سُورَةُ" di tengah bingkai:
        // Di database 02-database.sql: posisi 1 (kanan) = U+FB8B ("سُورَةُ"), posisi 2 (kiri) = glyph nama surah.
        // Karena digambar dari kiri ke kanan di koordinat X, urutannya: [NamaSurah][SurahPrefix]
        val surahGlyph = surahCalligraphyGlyph(surahNumber)
        val titleGlyphs = "$surahGlyph$GLYPH_SURAH_PREFIX"
        drawCenteredGlyphString(
            canvas = canvas,
            text = titleGlyphs,
            centerX = PAGE_WIDTH * 0.5f,
            centerY = centerY + 3f,
            textSize = 63f,
            paint = paint,
            boundsRect = boundsRect
        )
    }

    /**
     * Menggambar string glyph dari font QPC tepat di tengah `(centerX, centerY)` berdasarkan
     * *tight ink bounding box* (`Paint.getTextBounds`), persis seperti cara kerja `GD::Image->stringFT` di `Page.pm`.
     */
    private fun drawCenteredGlyphString(
        canvas: Canvas,
        text: String,
        centerX: Float,
        centerY: Float,
        textSize: Float,
        paint: Paint,
        boundsRect: Rect
    ) {
        paint.textSize = textSize
        paint.textAlign = Paint.Align.LEFT
        paint.getTextBounds(text, 0, text.length, boundsRect)
        if (boundsRect.width() <= 0) return
        val drawX = centerX - boundsRect.width() * 0.5f - boundsRect.left
        val drawY = centerY - boundsRect.height() * 0.5f - boundsRect.top
        canvas.drawText(text, drawX, drawY, paint)
    }

    /**
     * Menggambar 1 baris teks ayat QPC V2 (1421H Madani) persis seperti `Page.pm` di `quran/quran.com-images`:
     * - Di `Page.pm`, setiap glyph dalam satu baris digambar berurutan dari kanan ke kiri
     *   tanpa karakter spasi tambahan karena lebar advance tiap glyph PUA (`U+FC41..`) di dalam font `p{page}.ttf`
     *   memang sudah dirancang pas membentuk 1 baris Mushaf Madinah!
     * - Seluruh baris kemudian diposisikan tepat di tengah horizontal halaman (`(page.width - line.width) / 2`).
     */
    private fun drawAuthenticQpcV2TextLine(
        canvas: Canvas,
        glyphs: List<String>,
        left: Float,
        right: Float,
        centerY: Float,
        baseSize: Float,
        paint: Paint,
        boundsRect: Rect
    ) {
        val availWidth = (right - left).coerceAtLeast(100f)
        paint.textSize = baseSize
        paint.textAlign = Paint.Align.LEFT

        // Di Page.pm, glyph urutan pertama di JSON adalah kata paling kanan, dan glyph terakhir adalah paling kiri.
        // Jika digabung dalam urutan visual kiri-ke-kanan (reversed) atau digambar satu per satu dari kanan ke kiri
        // dengan advance width asli font (`measureText`), kerning & ligatur kaligrafinya menyatu sempurna!
        val advances = FloatArray(glyphs.size) { i -> paint.measureText(glyphs[i]) }
        var totalAdvance = advances.sum()

        // Jika total lebar advance sedikit melebihi lebar area halaman (936px), skala halus agar pas 100%
        if (totalAdvance > availWidth) {
            val scale = (availWidth / totalAdvance).coerceIn(0.78f, 1.0f)
            paint.textSize = baseSize * scale
            for (i in glyphs.indices) {
                advances[i] = paint.measureText(glyphs[i])
            }
            totalAdvance = advances.sum()
        }

        // Hitung baseline vertikal menggunakan bounding box tinta baris
        val sampleStr = glyphs.joinToString("")
        paint.getTextBounds(sampleStr, 0, sampleStr.length, boundsRect)
        val baseline = if (boundsRect.height() > 0) {
            centerY - boundsRect.height() * 0.5f - boundsRect.top
        } else {
            val fm = paint.fontMetrics
            centerY - (fm.ascent + fm.descent) * 0.5f
        }

        // Posisikan seluruh baris tepat di tengah halaman (sama dengan `$coord_x = ($page->{width} - $width) / 2` di Page.pm)
        var curRight = (PAGE_WIDTH + totalAdvance) * 0.5f
        for (i in glyphs.indices) {
            val w = advances[i]
            canvas.drawText(glyphs[i], curRight - w, baseline, paint)
            curRight -= w
        }
    }
}
