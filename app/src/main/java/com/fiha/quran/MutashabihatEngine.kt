package com.fiha.quran

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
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
 * Mesin Hybrid Pencari Ayat Mirip (Mutasyabihat):
 * 1. Rujukan Kitab Huffaz (`assets/mutashabiha_data.json` dari Waqar144 / Qari Idrees Al-Asim, CC0 1.0):
 *    Menampilkan pasangan ayat yang paling sering mengecoh para penghafal Al-Qur'an.
 * 2. Pencocokan Frasa 3-Kata & Longest Common Subsequence (LCS) atas seluruh 6.236 ayat Al-Qur'an:
 *    Menemukan kemiripan spesifik pada potongan kalimat yang digaris stabilo dan menyorot kata-kata yang SAMA.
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
        val isCuratedHuffaz: Boolean,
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

    /** Peta dari verseKey ("2:2") -> daftar verseKey pasangannya menurut dataset Waqar144/Qari Idrees Al-Asim. */
    @Volatile
    private var curatedMap: Map<String, Set<String>>? = null

    private val surahAyahOffsets: IntArray by lazy {
        val offsets = IntArray(QuranData.SURAHS.size)
        var acc = 0
        for (i in QuranData.SURAHS.indices) {
            offsets[i] = acc
            acc += QuranData.SURAHS[i].ayahCount
        }
        offsets
    }

    /**
     * Mengubah indeks ayat 0-based (0..6235) dari `mutashabiha_data.json` (Waqar144 / Qari Idrees Al-Asim)
     * menjadi format `"surah:ayah"` 1-based (misal: `0 -> "1:1"`, `9 -> "2:3"`, `40 -> "2:34"`).
     */
    private fun absoluteAyahToKey(zeroBasedAyah: Int): String? {
        val absAyah = zeroBasedAyah + 1
        if (absAyah < 1 || absAyah > 6236) return null
        var sIdx = 0
        for (i in surahAyahOffsets.indices) {
            if (surahAyahOffsets[i] < absAyah) {
                sIdx = i
            } else {
                break
            }
        }
        val surahNum = sIdx + 1
        val ayahNum = absAyah - surahAyahOffsets[sIdx]
        return "$surahNum:$ayahNum"
    }

    @Synchronized
    private fun ensureCuratedMap(context: Context?): Map<String, Set<String>> {
        curatedMap?.let { return it }
        if (context == null) return emptyMap()
        val map = HashMap<String, MutableSet<String>>()
        try {
            val jsonText = context.assets.open("mutashabiha_data.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val keys = root.keys()
            while (keys.hasNext()) {
                val paraKey = keys.next()
                val arr = root.optJSONArray(paraKey) ?: continue
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val srcObj = item.optJSONObject("src") ?: continue
                    val srcKeys = extractAyahKeys(srcObj.opt("ayah"))
                    val mutsArr = item.optJSONArray("muts") ?: continue
                    val targetKeys = mutableListOf<String>()
                    for (j in 0 until mutsArr.length()) {
                        val mutObj = mutsArr.optJSONObject(j) ?: continue
                        targetKeys.addAll(extractAyahKeys(mutObj.opt("ayah")))
                    }
                    // Relasi dua arah (bidirectional): src <-> target
                    for (sk in srcKeys) {
                        val srcSet = map.getOrPut(sk) { LinkedHashSet() }
                        for (tk in targetKeys) {
                            if (tk != sk) {
                                srcSet.add(tk)
                                map.getOrPut(tk) { LinkedHashSet() }.add(sk)
                            }
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        curatedMap = map
        return map
    }

    private fun extractAyahKeys(raw: Any?): List<String> {
        return when (raw) {
            is Number -> listOfNotNull(absoluteAyahToKey(raw.toInt()))
            is JSONArray -> {
                val list = ArrayList<String>(raw.length())
                for (i in 0 until raw.length()) {
                    val n = raw.optInt(i, -1)
                    if (n >= 0) absoluteAyahToKey(n)?.let { list.add(it) }
                }
                list
            }
            else -> emptyList()
        }
    }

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
    fun analyze(
        page: Int,
        stroke: HighlightManager.BrushStroke,
        context: Context? = null
    ): Result? {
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

        // Token dari seluruh ayat yang tersentuh (dipakai saat menyorot kata yang sama pada pasangan kitab Huffaz)
        val fullSelectedTokens = buildList {
            for (k in selectedKeys) {
                idx.byKey[k]?.let { addAll(idx.verses[it].tokens) }
            }
        }.ifEmpty { qTokens }

        // 1. Ambil daftar pasangan ayat dari dataset Waqar144 / Qari Idrees Al-Asim
        val curated = ensureCuratedMap(context)
        val curatedTargetKeys = LinkedHashSet<String>()
        for (sk in selectedKeys) {
            curated[sk]?.let { curatedTargetKeys.addAll(it) }
        }
        curatedTargetKeys.removeAll(selectedKeys.toSet())

        val matches = ArrayList<Match>()
        val addedKeys = HashSet<String>()

        for (targetKey in curatedTargetKeys) {
            val vi = idx.byKey[targetKey] ?: continue
            val v = idx.verses[vi]
            // Sorot kata yang sama dengan coretan, atau jika tidak ada, dengan seluruh ayat yang tersentuh
            var matchedIdx = lcsMatchedIndices(qTokens, v.tokens)
            if (matchedIdx.size < 2) {
                matchedIdx = lcsMatchedIndices(fullSelectedTokens, v.tokens)
            }
            val denom = min(fullSelectedTokens.size, v.tokens.size).coerceAtLeast(1)
            val lcsScore = (matchedIdx.size.toFloat() / denom).coerceIn(0.35f, 0.99f)
            matches.add(
                Match(
                    verse = v,
                    score = lcsScore,
                    isCuratedHuffaz = true,
                    words = v.words.mapIndexed { i, w -> CandidateWord(w, i in matchedIdx) }
                )
            )
            addedKeys.add(v.key)
        }

        // 2. Pencocokan frasa 3-kata & LCS lokal untuk frasa yang digaris stabilo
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
            .filter { idx.verses[it.key].key !in selfSet && idx.verses[it.key].key !in addedKeys }
            .sortedByDescending { it.value }
            .take(60)

        val algorithmicMatches = ArrayList<Match>()
        for ((vi, cnt) in ranked) {
            val v = idx.verses[vi]
            val matchedIdx = lcsMatchedIndices(qTokens, v.tokens)
            val lcs = matchedIdx.size
            if (lcs < min(3, m)) continue
            val coverage = if (qGramCount > 0) min(1f, cnt.toFloat() / qGramCount) else 1f
            val score = 0.7f * (lcs.toFloat() / m) + 0.3f * coverage
            if (score < 0.3f) continue
            algorithmicMatches.add(
                Match(
                    verse = v,
                    score = score,
                    isCuratedHuffaz = false,
                    words = v.words.mapIndexed { i, w -> CandidateWord(w, i in matchedIdx) }
                )
            )
        }
        algorithmicMatches.sortByDescending { it.score }
        matches.addAll(algorithmicMatches)

        return Result(
            queryKeys = selectedKeys,
            queryWords = qWords,
            lines = mapped.lines,
            usedWholeVerse = wholeVerse,
            matches = matches.take(12)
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
