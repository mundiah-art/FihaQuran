package com.fiha.quran

import kotlin.math.max
import kotlin.math.min

object ArabicText {
    /**
     * Normalisasi untuk perbandingan: buang harakat, tanda baca Al-Qur'an, dan tatwil,
     * serta samakan bentuk alif dan ya.
     */
    fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            val c = ch.code
            if (c in 0x064B..0x065F || c in 0x0610..0x061A || c in 0x06D6..0x06ED ||
                c in 0x08D3..0x08FF || c == 0x0670 || c == 0x0640 || c == 0x200C || c == 0x200D
            ) continue
            when (ch) {
                '\u0671', '\u0623', '\u0625', '\u0622' -> sb.append('\u0627') // ٱ أ إ آ -> ا
                '\u0649' -> sb.append('\u064A') // ى -> ي
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}

/**
 * [PERCOBAAN] Mencari ayat yang mirip secara lokal (tanpa AI, tanpa internet) dengan
 * pencocokan frasa 3-kata dan Longest Common Subsequence atas seluruh 6.236 ayat.
 *
 * Hasilnya deterministik dan bisa diperiksa; bukan tebakan model bahasa.
 */
object MutashabihatEngine {

    class VerseEntry(
        val key: String,
        val surah: Int,
        val ayah: Int,
        val page: Int,
        val words: List<String>,
        val tokens: List<String>
    )

    class CandidateWord(val text: String, val matched: Boolean)

    class Match(
        val verse: VerseEntry,
        val score: Float,
        val words: List<CandidateWord>
    )

    class Result(
        val queryKeys: List<String>,
        val queryWords: List<String>,
        val lines: List<Int>,
        val usedWholeVerse: Boolean,
        val matches: List<Match>
    )

    private class Index(
        val verses: List<VerseEntry>,
        val byKey: HashMap<String, Int>,
        val grams: HashMap<String, IntArray>
    )

    @Volatile
    private var index: Index? = null

    @Synchronized
    fun invalidate() {
        index = null
    }

    @Synchronized
    private fun ensureIndex(): Index? {
        index?.let { return it }
        if (!QuranTextRepository.isComplete()) return null

        val order = ArrayList<String>()
        val wordsByKey = HashMap<String, ArrayList<String>>()
        val pageByKey = HashMap<String, Int>()
        for (p in 1..QuranData.TOTAL_PAGES) {
            val ws = QuranTextRepository.pageWords(p) ?: return null
            for (w in ws) {
                if (w.isEnd) continue
                val list = wordsByKey.getOrPut(w.verseKey) {
                    order.add(w.verseKey)
                    pageByKey[w.verseKey] = p
                    ArrayList()
                }
                list.add(w.text)
            }
        }

        val verses = ArrayList<VerseEntry>(order.size)
        val byKey = HashMap<String, Int>(order.size * 2)
        val gramMap = HashMap<String, ArrayList<Int>>()
        for (key in order) {
            val ws = wordsByKey[key] ?: continue
            val tokens = ws.map { w ->
                val n = ArabicText.normalize(w)
                if (n.isEmpty()) w else n
            }
            val parts = key.split(":")
            val entry = VerseEntry(
                key = key,
                surah = parts[0].toInt(),
                ayah = parts[1].toInt(),
                page = pageByKey[key] ?: 1,
                words = ws,
                tokens = tokens
            )
            val idx = verses.size
            verses.add(entry)
            byKey[key] = idx
            if (tokens.size >= 3) {
                val seen = HashSet<String>()
                for (i in 0..tokens.size - 3) {
                    val g = tokens[i] + " " + tokens[i + 1] + " " + tokens[i + 2]
                    if (seen.add(g)) gramMap.getOrPut(g) { ArrayList() }.add(idx)
                }
            }
        }
        val grams = HashMap<String, IntArray>(gramMap.size * 2)
        for ((g, l) in gramMap) grams[g] = l.toIntArray()

        val built = Index(verses, byKey, grams)
        index = built
        return built
    }

    /** @return null jika data teks belum lengkap atau coretan tidak bisa dipetakan ke kata. */
    fun analyze(page: Int, stroke: HighlightManager.BrushStroke): Result? {
        val idx = ensureIndex() ?: return null
        val mapped = StrokeVerseMapper.map(page, stroke) ?: return null
        if (mapped.words.isEmpty()) return null

        val selectedKeys = mapped.words.map { it.verseKey }.distinct()
        var qWords = mapped.words.map { it.text }
        var qTokens = qWords.map { normalizedOrSelf(it) }
        var wholeVerse = false

        // Coretan terlalu pendek (< 3 kata) -> bandingkan seluruh ayat yang tersentuh
        if (qTokens.size < 3) {
            val ws = ArrayList<String>()
            for (k in selectedKeys) idx.byKey[k]?.let { ws.addAll(idx.verses[it].words) }
            if (ws.isNotEmpty()) {
                qWords = ws
                qTokens = ws.map { normalizedOrSelf(it) }
                wholeVerse = true
            }
        }

        val m = qTokens.size
        val candidates = HashMap<Int, Int>()
        val qGramCount = max(0, m - 2)
        if (m >= 3) {
            val seen = HashSet<String>()
            for (i in 0..m - 3) {
                val g = qTokens[i] + " " + qTokens[i + 1] + " " + qTokens[i + 2]
                if (!seen.add(g)) continue
                idx.grams[g]?.forEach { v -> candidates[v] = (candidates[v] ?: 0) + 1 }
            }
        } else {
            val q = qTokens.joinToString(" ")
            for ((i, v) in idx.verses.withIndex()) {
                if (" ${v.tokens.joinToString(" ")} ".contains(" $q ")) candidates[i] = 1
            }
        }

        val selfSet = selectedKeys.toSet()
        val ranked = candidates.entries
            .filter { idx.verses[it.key].key !in selfSet }
            .sortedByDescending { it.value }
            .take(60)

        val matches = ArrayList<Match>()
        for ((vi, cnt) in ranked) {
            val v = idx.verses[vi]
            val matchedIdx = lcsMatchedIndices(qTokens, v.tokens)
            val lcs = matchedIdx.size
            if (lcs < min(3, m)) continue
            val coverage = if (qGramCount > 0) min(1f, cnt.toFloat() / qGramCount) else 1f
            val score = 0.7f * (lcs.toFloat() / m) + 0.3f * coverage
            if (score < 0.3f) continue
            matches.add(
                Match(
                    verse = v,
                    score = score,
                    words = v.words.mapIndexed { i, w -> CandidateWord(w, i in matchedIdx) }
                )
            )
        }
        matches.sortByDescending { it.score }

        return Result(
            queryKeys = selectedKeys,
            queryWords = qWords,
            lines = mapped.lines,
            usedWholeVerse = wholeVerse,
            matches = matches.take(10)
        )
    }

    private fun normalizedOrSelf(w: String): String {
        val n = ArabicText.normalize(w)
        return if (n.isEmpty()) w else n
    }

    /** Indeks (pada [b]) dari kata yang termasuk Longest Common Subsequence antara [a] dan [b]. */
    private fun lcsMatchedIndices(a: List<String>, b: List<String>): Set<Int> {
        val n = a.size
        val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else max(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val res = HashSet<Int>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            if (a[i] == b[j]) {
                res.add(j)
                i++
                j++
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                i++
            } else {
                j++
            }
        }
        return res
    }
}
