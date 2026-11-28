package com.fiha.quran

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("fiha_quran", Context.MODE_PRIVATE)

    var lastPage: Int
        get() = sp.getInt(KEY_LAST_PAGE, 1).coerceIn(1, QuranData.TOTAL_PAGES)
        set(value) = sp.edit().putInt(KEY_LAST_PAGE, value).apply()

    var nightMode: Boolean
        get() = sp.getBoolean(KEY_NIGHT, false)
        set(value) = sp.edit().putBoolean(KEY_NIGHT, value).apply()

    /** Efek interaktif membalik lembaran kertas buku (Page Curl) seperti aplikasi pembaca buku/PDF. */
    var pageCurlEnabled: Boolean
        get() = sp.getBoolean(KEY_PAGE_CURL, true)
        set(value) = sp.edit().putBoolean(KEY_PAGE_CURL, value).apply()

    private fun rawBookmarks(): Set<String> = sp.getStringSet(KEY_BOOKMARKS, null) ?: emptySet()

    fun bookmarks(): List<Int> = rawBookmarks().mapNotNull { it.toIntOrNull() }.sorted()

    fun isBookmarked(page: Int): Boolean = rawBookmarks().contains(page.toString())

    /** @return true jika ditambahkan, false jika dihapus. */
    fun toggleBookmark(page: Int): Boolean {
        val set = HashSet(rawBookmarks())
        val key = page.toString()
        val added = if (set.remove(key)) false else set.add(key)
        sp.edit().putStringSet(KEY_BOOKMARKS, set).apply()
        return added
    }

    private companion object {
        const val KEY_LAST_PAGE = "last_page"
        const val KEY_NIGHT = "night_mode"
        const val KEY_PAGE_CURL = "page_curl_enabled"
        const val KEY_BOOKMARKS = "bookmarks"
    }
}
