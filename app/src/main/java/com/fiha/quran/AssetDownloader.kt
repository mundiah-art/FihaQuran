package com.fiha.quran

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/**
 * Mengunduh zip assets (bisa dilanjutkan bila terputus) lalu mengekstrak
 * ke /sdcard/FihaQuran/pages dengan nama page001.png ... page604.png.
 */
object AssetDownloader {

    enum class Phase { IDLE, DOWNLOADING, EXTRACTING, DONE, ERROR }

    data class State(
        val phase: Phase = Phase.IDLE,
        val done: Long = 0,
        val total: Long = 0,
        val message: String = ""
    )

    fun interface Listener {
        fun onStateChanged(state: State)
    }

    @Volatile
    var state = State()
        private set

    @Volatile
    var isRunning = false
        private set

    /** Hanya diakses dari main thread. */
    var listener: Listener? = null

    @Volatile
    private var cancelled = false
    private var lastPost = 0L
    private val main = Handler(Looper.getMainLooper())
    private val imageExt = setOf("png", "jpg", "jpeg", "webp")

    fun start(url: String) {
        if (isRunning) return
        isRunning = true
        cancelled = false
        state = State(Phase.DOWNLOADING, message = "Menyiapkan…")
        thread(name = "FihaQuran-Download") {
            try {
                work(url)
                publish(State(Phase.DONE, message = "Selesai"), force = true)
            } catch (e: Throwable) {
                val msg = if (cancelled) "Dibatalkan" else (e.message ?: e.javaClass.simpleName)
                publish(State(Phase.ERROR, message = msg), force = true)
            } finally {
                isRunning = false
                main.post { listener?.onStateChanged(state) }
            }
        }
    }

    fun cancel() {
        cancelled = true
    }

    private fun publish(s: State, force: Boolean = false) {
        state = s
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastPost < 150) return
        lastPost = now
        main.post { listener?.onStateChanged(s) }
    }

    private fun work(url: String) {
        val root = Storage.root
        if (!root.exists() && !root.mkdirs()) throw IOException("Gagal membuat folder ${root.path}")
        File(root, ".nomedia").let { if (!it.exists()) it.createNewFile() } // jangan tampil di Galeri

        val zip = File(root, "quran-pages.zip")
        val part = File(root, "quran-pages.zip.part")
        if (!zip.exists()) {
            ResumableZipHelper.downloadWithResume(
                url = url,
                partFile = part,
                userAgent = "FihaQuran",
                httpErrorLabel = "saat mengunduh.\nURL: $url",
                isCancelled = { cancelled },
                onProgress = { done, total ->
                    publish(State(Phase.DOWNLOADING, done, total, "Mengunduh…"))
                }
            )
            if (!part.renameTo(zip)) throw IOException("Gagal menyimpan file unduhan")
        }
        ResumableZipHelper.extractPageImages(
            zipFile = zip,
            pagesDir = Storage.pagesDir,
            allowedExt = imageExt,
            targetFileForPage = Storage::pageFile,
            isCancelled = { cancelled },
            onProgress = { done, total ->
                publish(State(Phase.EXTRACTING, done, total, "Mengekstrak…"))
            }
        )
        zip.delete()

        val missing = Storage.missingPages()
        if (missing.isNotEmpty()) {
            throw IOException("${missing.size} halaman tidak ada di zip (contoh: ${missing.take(5).joinToString()})")
        }
    }
}

/**
 * Helper bersama untuk mengunduh ZIP dengan dukungan HTTP Range resume dan mengekstrak
 * file gambar halaman (`page001.png` .. `page604.png`) secara atomik.
 * Dipakai oleh [AssetDownloader] (Classic) dan [QpcV2PageRenderer] (1421H Madani).
 */
internal object ResumableZipHelper {
    private val digitsRegex = Regex("\\d+")

    fun downloadWithResume(
        url: String,
        partFile: File,
        userAgent: String,
        httpErrorLabel: String,
        isCancelled: () -> Boolean,
        onProgress: (done: Long, total: Long) -> Unit
    ) {
        var existing = if (partFile.exists()) partFile.length() else 0L
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            val append = when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_PARTIAL -> true
                HttpURLConnection.HTTP_OK -> {
                    existing = 0L
                    false
                }
                416 -> return // file .part sudah lengkap
                else -> throw IOException("HTTP $code $httpErrorLabel")
            }
            val len = conn.contentLengthLong
            val total = if (len > 0) existing + len else -1L
            var done = existing
            conn.inputStream.use { input ->
                FileOutputStream(partFile, append).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) throw IOException("Dibatalkan")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
            if (total > 0 && done < total) {
                throw IOException("Unduhan terputus. Tekan Unduh lagi untuk melanjutkan.")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun extractPageImages(
        zipFile: File,
        pagesDir: File,
        allowedExt: Set<String>,
        targetFileForPage: (Int) -> File,
        isCancelled: () -> Boolean,
        onProgress: (done: Long, total: Long) -> Unit
    ) {
        if (!pagesDir.exists() && !pagesDir.mkdirs()) throw IOException("Gagal membuat ${pagesDir.path}")

        ZipFile(zipFile).use { zf ->
            val entries = zf.entries().toList().filter {
                !it.isDirectory && it.name.substringAfterLast('.').lowercase() in allowedExt
            }
            if (entries.isEmpty()) throw IOException("Zip tidak berisi gambar halaman")

            val total = entries.size.toLong()
            entries.forEachIndexed { i, entry ->
                if (isCancelled()) throw IOException("Dibatalkan")
                val base = entry.name.substringAfterLast('/')
                val num = digitsRegex.findAll(base).lastOrNull()?.value?.toIntOrNull()
                if (num != null && num in 1..QuranData.TOTAL_PAGES) {
                    val target = targetFileForPage(num)
                    val tmp = File(pagesDir, target.name + ".tmp")
                    zf.getInputStream(entry).use { input ->
                        FileOutputStream(tmp).use { input.copyTo(it, 64 * 1024) }
                    }
                    if (!tmp.renameTo(target)) {
                        target.delete()
                        tmp.renameTo(target)
                    }
                }
                onProgress((i + 1).toLong(), total)
            }
        }
    }
}
