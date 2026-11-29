package com.fiha.quran

import android.content.Context
import android.view.View
import android.widget.Button
import java.util.Locale
import kotlin.math.roundToInt

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

fun Button.setup(label: String, onClick: () -> Unit) {
    text = label
    isAllCaps = false
    visibility = View.VISIBLE
    setOnClickListener { onClick() }
}

fun formatMb(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0)

private val ARABIC_DIGITS = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')

/** Mengubah angka integer (misal 604) menjadi angka Arab Timur (٦٠٤). */
fun Int.toArabicDigits(): String {
    val s = this.toString()
    val sb = StringBuilder(s.length)
    for (ch in s) {
        if (ch in '0'..'9') {
            sb.append(ARABIC_DIGITS[ch - '0'])
        } else {
            sb.append(ch)
        }
    }
    return sb.toString()
}

/**
 * Menghitung nomor halaman di dalam Juz (٠ / ١ s/d ٢٠) untuk sebuah halaman mushaf (1..604).
 * - Khusus halaman 1 (Surat Al-Fatihah) adalah halaman 0 (٠) di dalam Juz 1, sehingga
 *   awal Surat Al-Baqarah (halaman 2) menjadi halaman 1 (١) hingga halaman 21 menjadi halaman 20 (٢٠).
 * - Setiap Juz 2..29 standar Mushaf Madinah terdiri dari 20 halaman:
 *   Awal juz = halaman ١ (1), akhir juz = halaman ٢٠ (20).
 */
fun pageInJuzTwenty(page: Int): Pair<Int, Int> {
    if (page == 1) return 1 to 0
    val juz = QuranData.juzForPage(page)
    val startPage = if (juz == 1) 2 else QuranData.JUZ_START_PAGE[juz - 1]
    val endPage = if (juz < 30) QuranData.JUZ_START_PAGE[juz] - 1 else QuranData.TOTAL_PAGES
    val rawOffset = (page - startPage + 1).coerceAtLeast(1)
    val span = (endPage - startPage + 1).coerceAtLeast(1)
    // Sekarang Juz 1 (hal 2..21) dan Juz 2..29 semuanya memiliki span = 20 halaman persis (1..20)!
    val pageInJuz = when {
        page == startPage -> 1
        page == endPage -> 20
        span == 20 -> rawOffset
        else -> rawOffset.coerceIn(1, 20)
    }
    return juz to pageInJuz
}
