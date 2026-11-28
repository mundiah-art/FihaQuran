package com.fiha.quran

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** Layar awal: minta izin penyimpanan & unduh assets bila belum lengkap. */
class MainActivity : Activity(), AssetDownloader.Listener {

    private lateinit var info: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var primary: Button
    private lateinit var secondary: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(20)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val title = TextView(this).apply {
            text = "FihaQuran"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        info = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(16), 0, dp(16))
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            visibility = View.GONE
        }
        status = TextView(this).apply {
            textSize = 13f
            setPadding(0, dp(8), 0, dp(16))
        }
        primary = Button(this)
        secondary = Button(this)

        listOf(title, info, progress, status, primary, secondary).forEach {
            col.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        AssetDownloader.listener = this
        refresh()
    }

    override fun onPause() {
        AssetDownloader.listener = null
        super.onPause()
    }

    private fun refresh() {
        if (!Storage.hasPermission(this)) {
            info.text = "FihaQuran menyimpan gambar mushaf di folder publik:\n\n" +
                "${Storage.root.absolutePath}\n\n" +
                "Folder ini tetap ada walau aplikasi di-uninstall, jadi tidak perlu unduh ulang. " +
                "Untuk itu dibutuhkan izin \"Akses semua file\"."
            progress.visibility = View.GONE
            status.text = ""
            primary.setup("Berikan izin") { requestStoragePermission() }
            secondary.visibility = View.GONE
            return
        }

        if (AssetDownloader.isRunning) {
            render(AssetDownloader.state)
            return
        }

        if (Storage.isComplete()) {
            startActivity(Intent(this, ReaderActivity::class.java))
            finish()
            return
        }

        val have = Storage.availableCount()
        info.text = "Gambar mushaf belum lengkap: $have / ${QuranData.TOTAL_PAGES} halaman.\n\n" +
            "Akan diunduh dan disimpan di:\n${Storage.pagesDir.absolutePath}\n\n" +
            "Atau salin sendiri file page001.png – page604.png ke folder itu, lalu tekan \"Cek ulang\"."
        progress.visibility = View.GONE
        val st = AssetDownloader.state
        status.text = if (st.phase == AssetDownloader.Phase.ERROR) "⚠ ${st.message}" else ""
        primary.setup("Unduh assets") {
            AssetDownloader.start(BuildConfig.ASSETS_URL)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            render(AssetDownloader.state)
        }
        secondary.setup("Cek ulang") { refresh() }
    }

    private fun render(s: AssetDownloader.State) {
        when (s.phase) {
            AssetDownloader.Phase.DOWNLOADING, AssetDownloader.Phase.EXTRACTING -> {
                progress.visibility = View.VISIBLE
                if (s.total > 0) {
                    progress.isIndeterminate = false
                    progress.progress = (s.done * 1000 / s.total).toInt()
                } else {
                    progress.isIndeterminate = true
                }
                status.text = if (s.phase == AssetDownloader.Phase.DOWNLOADING) {
                    if (s.done == 0L) s.message
                    else "Mengunduh: ${formatMb(s.done)}" + if (s.total > 0) " / ${formatMb(s.total)}" else ""
                } else {
                    "Mengekstrak: ${s.done} / ${s.total} file"
                }
                primary.setup("Batal") { AssetDownloader.cancel() }
                secondary.visibility = View.GONE
            }
            AssetDownloader.Phase.DONE, AssetDownloader.Phase.ERROR -> {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (!AssetDownloader.isRunning) refresh()
            }
            AssetDownloader.Phase.IDLE -> Unit
        }
    }

    override fun onStateChanged(state: AssetDownloader.State) = render(state)

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                )
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }
}
