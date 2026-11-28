package com.fiha.quran

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView

/** Daftar Surah / Juz / Tanda. Mengembalikan nomor halaman ke ReaderActivity. */
class IndexActivity : Activity() {

    companion object {
        const val EXTRA_CURRENT = "current"
    }

    private lateinit var list: ListView
    private val tabs = ArrayList<Button>()
    private var pages: List<Int> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Surah", "Juz", "Tanda").forEachIndexed { i, label ->
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                setOnClickListener { showTab(i) }
            }
            tabs.add(b)
            tabRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        list = ListView(this)
        list.setOnItemClickListener { _, _, pos, _ ->
            pages.getOrNull(pos)?.let { p ->
                setResult(RESULT_OK, Intent().putExtra(ReaderActivity.EXTRA_PAGE, p))
                finish()
            }
        }
        col.addView(tabRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(col)
        showTab(0)
    }

    private fun showTab(tab: Int) {
        tabs.forEachIndexed { i, b -> b.isEnabled = i != tab }
        val current = intent.getIntExtra(EXTRA_CURRENT, 1)
        var selection = 0
        val labels: List<String>

        when (tab) {
            0 -> {
                pages = QuranData.SURAH_START_PAGE.toList()
                labels = QuranData.SURAH_NAMES.mapIndexed { i, name -> "${i + 1}. $name\n      Hal. ${pages[i]}" }
                selection = QuranData.surahIndexForPage(current)
            }
            1 -> {
                pages = QuranData.JUZ_START_PAGE.toList()
                labels = pages.mapIndexed { i, p ->
                    "Juz ${i + 1}\n      Hal. $p • ${QuranData.SURAH_NAMES[QuranData.surahIndexForPage(p)]}"
                }
                selection = QuranData.juzForPage(current) - 1
            }
            else -> {
                pages = Prefs(this).bookmarks()
                labels = if (pages.isEmpty()) {
                    listOf("Belum ada halaman yang ditandai.\nTekan ☆ Tanda saat membaca.")
                } else {
                    pages.map { p ->
                        "★ Halaman $p\n      ${QuranData.SURAH_NAMES[QuranData.surahIndexForPage(p)]} • Juz ${QuranData.juzForPage(p)}"
                    }
                }
            }
        }

        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        list.setSelection((selection - 2).coerceAtLeast(0))
    }
}
