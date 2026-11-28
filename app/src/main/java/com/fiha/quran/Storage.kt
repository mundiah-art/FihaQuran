package com.fiha.quran

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File
import java.util.Locale

/** Lokasi assets: /sdcard/FihaQuran/pages/page001.png ... page604.png */
object Storage {

    @Suppress("DEPRECATION")
    val root: File
        get() = File(Environment.getExternalStorageDirectory(), "FihaQuran")

    val pagesDir: File
        get() = File(root, "pages")

    fun pageFile(page: Int): File =
        File(pagesDir, String.format(Locale.ROOT, "page%03d.png", page))

    fun missingPages(): List<Int> =
        (1..QuranData.TOTAL_PAGES).filter { !pageFile(it).exists() }

    fun isComplete(): Boolean =
        (1..QuranData.TOTAL_PAGES).all { pageFile(it).exists() }

    fun availableCount(): Int = QuranData.TOTAL_PAGES - missingPages().size

    fun hasPermission(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
}
