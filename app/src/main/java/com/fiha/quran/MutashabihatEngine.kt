package com.fiha.quran

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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

    /**
     * Kerangka huruf konsonan (*Rasm Skeleton*) untuk menjembatani perbedaan penulisan
     * **Rasm Utsmani** (di database teks mushaf) dan **Rasm Imla'i** (di kitab klasik seperti *Asrār al-Takrār*):
     * - Membuang seluruh tanda baca, tatwil (`\u0640`), variasi Alif (`ا أ إ آ ٱ`), Hamzah (`ء ؤ ئ`),
     *   dan Alif Maqsurah / Ya (`ى ي`) sehingga:
     *   `ٱلصَّلَوٰةَ` == `الصلاة` (`لصله`), `ٱلسَّمَـٰوَٰتِ` == `السماوات` (`لسموت`),
     *   `لَـَٔايَـٰتٍ` == `لآيات` (`لت`), `سَـٰحِرٍ` == `ساحر` (`سحر`), `ءَامَنُوا۟` == `آمنوا` (`من`).
     */
    fun rasmSkeleton(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            val c = ch.code
            if (c !in 0x0621..0x064A && c != 0x0671) continue
            if (c == 0x0640) continue
            when (ch) {
                '\u0621', '\u0622', '\u0623', '\u0624', '\u0625', '\u0626',
                '\u0627', '\u0671', '\u0649', '\u064A' -> continue
                '\u0629' -> sb.append('\u0647')
                else -> sb.append(ch)
            }
        }
        var out = sb.toString()
        if (out.endsWith("\u0648\u0647")) {
            out = out.dropLast(2) + "\u0647"
        }
        if (out.length > 2 && out.endsWith("\u0648")) {
            out = out.dropLast(1)
        }
        return out
    }
}

/**
 * Mesin Hybrid Pencari Ayat Mirip (Mutasyabihat):
 * 1. Kitab Klasik *Asrār al-Takrār fī al-Qur’ān / Al-Burhān fī Tawjīh Mutasyābih al-Qur’ān*
 *    karya Imam Mahmūd bin Hamzah al-Kirmānī (w. ~505 H) (`assets/asrar_al_takrar.json` /
 *    `/sdcard/FihaQuran/asrar-al-takrar-mutashabihat.json`, 588 bab):
 *    Menampilkan rahasia/alasan tata bahasa & makna (*tawjīh*) mengapa suatu ayat memakai tambahan
 *    huruf (*ziyādah*), pengurangan (*nuqṣān*), pergantian kata (*ibdāl*), pendahuluan (*taqdīm*),
 *    atau pengulangan (*takrār*), sekaligus mencari ayat-ayat pembandingnya.
 * 2. Rujukan Kitab Huffaz (`assets/mutashabiha_data.json` dari Waqar144 / Qari Idrees Al-Asim, CC0 1.0):
 *    Menampilkan pasangan ayat yang paling sering mengecoh para penghafal Al-Qur'an.
 * 3. Pencocokan Frasa 3-Kata & Longest Common Subsequence (LCS) atas seluruh 6.236 ayat Al-Qur'an
 *    dengan ambang batas ketat **≥ 50% (`0.50f`)**:
 *    Hanya menampilkan ayat-ayat yang benar-benar memiliki kemiripan tinggi (≥ 50%) dengan bagian yang distabilo.
 */
object MutashabihatEngine {

    /** Ambang batas minimal kemiripan untuk pencocokan matematis murni (50%). */
    private const val MIN_MATH_SIMILARITY = 0.50f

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
        val isAsrarAlTakrar: Boolean = false,
        val asrarNoteAr: String? = null,
        val words: List<CandidateWord>
    )

    class AsrarAlTakrarInsight(
        val id: Int,
        val surahNumber: Int,
        val surahNameAr: String,
        val phraseAr: String,
        val differenceType: String,
        val differenceLabelId: String,
        val explanationAr: String
    )

    class Result(
        val queryKeys: List<String>,
        val queryWords: List<String>,
        val lines: List<Int>,
        val usedWholeVerse: Boolean,
        val asrarInsights: List<AsrarAlTakrarInsight>,
        val matches: List<Match>
    )

    private class AsrarRefRaw(
        val surahNumber: Int,
        val surahNameAr: String,
        val ayah: Int?,
        val note: String,
        val resolvedKeys: List<String>,
        val quotedTokensList: List<List<String>>
    )

    private class AsrarEntryRaw(
        val id: Int,
        val surahNumber: Int,
        val surahNameAr: String,
        val phraseAr: String,
        val phraseTokens: List<String>,
        val phraseSkeletons: List<String>,
        val differenceType: String,
        val explanationAr: String,
        val resolvedVerseKeys: Set<String>,
        val refs: List<AsrarRefRaw>
    )

    private class Index(
        val verses: List<VerseEntry>,
        val byKey: HashMap<String, Int>,
        val bySurah: HashMap<Int, IntArray>,
        val trigrams: HashMap<String, IntArray>,
        val bigrams: HashMap<String, IntArray>
    )

    @Volatile
    private var index: Index? = null

    /** Peta dari verseKey ("2:2") -> daftar verseKey pasangannya menurut dataset Waqar144/Qari Idrees Al-Asim. */
    @Volatile
    private var curatedMap: Map<String, Set<String>>? = null

    /** Daftar 588 bab dari Kitab Asrar al-Takrar karya Imam al-Kirmani. */
    @Volatile
    private var asrarEntries: List<AsrarEntryRaw>? = null

    private val braceQuoteRegex = Regex("\\{([^}]+)\\}")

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

    private fun tokenizeArabicPhrase(phrase: String): List<String> {
        return phrase.trim()
            .split(Regex("\\s+"))
            .mapNotNull { w ->
                val norm = ArabicText.normalize(w).replace(Regex("[^\\u0621-\\u064A]"), "")
                norm.ifEmpty { null }
            }
    }

    private fun tokenizeRasmSkeletons(phrase: String): List<String> {
        val rawWords = phrase.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val merged = ArrayList<String>(rawWords.size)
        var i = 0
        while (i < rawWords.size) {
            val clean = rawWords[i].replace(Regex("[^\\u0621-\\u064A\\u0671]"), "")
            if (i + 1 < rawWords.size) {
                val nxt = rawWords[i + 1].replace(Regex("[^\\u0621-\\u064A\\u0671]"), "")
                if ((clean == "يا" || clean == "ويا") &&
                    (nxt.startsWith("أ") || nxt.startsWith("إ") || nxt.startsWith("آ") || nxt.startsWith("ا") ||
                        nxt == "صاحبي" || nxt == "قوم" || nxt == "ابليس")
                ) {
                    merged.add(rawWords[i] + rawWords[i + 1])
                    i += 2
                    continue
                }
                if ((clean == "أو" || clean == "اف" || clean == "أف") && (nxt == "لو" || nxt == "لم" || nxt == "من")) {
                    merged.add(rawWords[i] + rawWords[i + 1])
                    i += 2
                    continue
                }
                if (clean == "فإن" && nxt == "لم") {
                    merged.add("فإلم")
                    i += 2
                    continue
                }
            }
            merged.add(rawWords[i])
            i++
        }
        return merged.map { w ->
            val sk = ArabicText.rasmSkeleton(w)
            sk.ifEmpty { "VOWEL_WORD" }
        }
    }

    private fun differenceTypeToIndonesianLabel(type: String): String {
        return when (type.lowercase()) {
            "ziyadah" -> "Ziyādah (Tambahan Huruf / Lafaz)"
            "nuqsan" -> "Nuqṣān (Pengurangan Lafaz)"
            "ibdal" -> "Ibdāl (Pergantian Kata)"
            "ibdal_harf" -> "Ibdāl Ḥarf (Pergantian Huruf)"
            "taqdim" -> "Taqdīm (Pendahuluan Kata)"
            "ta'khir" -> "Ta’khīr (Pengakhiran Kata)"
            "takrar" -> "Takrār (Pengulangan Lafaz)"
            "gabungan" -> "Gabungan (Ziyādah / Ibdāl / Takrār)"
            else -> "Tawjīh Mutasyābihāt (Rahasia Perbedaan Lafaz)"
        }
    }

    /**
     * Memuat 588 bab Kitab *Asrār al-Takrār fī al-Qur’ān* (Imam al-Kirmānī):
     * - Prioritas 1: Bundel internal `assets/asrar_al_takrar.json` (atau file eksternal
     *   `/sdcard/FihaQuran/asrar-al-takrar-mutashabihat.json` yang sudah diperkaya `resolved_verse_keys`).
     */
    @Synchronized
    private fun ensureAsrarEntries(context: Context?): List<AsrarEntryRaw> {
        asrarEntries?.let { return it }
        val extFile = File(Storage.root, "asrar-al-takrar-mutashabihat.json")
        val jsonText = try {
            val assetText = context?.assets?.open("asrar_al_takrar.json")?.bufferedReader()?.use { it.readText() }
            if (extFile.exists() && extFile.length() > 1024) {
                val extText = extFile.readText()
                if (extText.contains("resolved_verse_keys")) extText else (assetText ?: extText)
            } else {
                assetText
            }
        } catch (_: Throwable) {
            null
        } ?: return emptyList()

        val list = ArrayList<AsrarEntryRaw>(600)
        try {
            val root = JSONObject(jsonText)
            val arr = root.optJSONArray("entries") ?: return emptyList()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optInt("id", i + 1)
                val surahNum = obj.optInt("surah_number", 0)
                if (surahNum !in 1..114) continue
                val surahNameAr = obj.optString("surah_name_ar", "")
                val phraseAr = obj.optString("phrase_ar", obj.optString("phrase_ar_clean", ""))
                val phraseClean = obj.optString("phrase_ar_clean", phraseAr)
                val phraseTokens = tokenizeArabicPhrase(phraseClean)
                val phraseSkeletons = tokenizeRasmSkeletons(phraseClean)
                if (phraseTokens.isEmpty()) continue
                val diffType = obj.optString("difference_type", "tidak_disebutkan")
                val explanationAr = obj.optString("explanation_ar", "")
                if (explanationAr.isBlank()) continue

                val resolvedSet = LinkedHashSet<String>()
                val resArr = obj.optJSONArray("resolved_verse_keys")
                if (resArr != null) {
                    for (k in 0 until resArr.length()) {
                        val vk = resArr.optString(k, "")
                        if (vk.isNotBlank()) resolvedSet.add(vk)
                    }
                }

                val refsArr = obj.optJSONArray("ayah_refs")
                val refs = ArrayList<AsrarRefRaw>(refsArr?.length() ?: 0)
                if (refsArr != null) {
                    for (j in 0 until refsArr.length()) {
                        val rObj = refsArr.optJSONObject(j) ?: continue
                        val rSurah = rObj.optInt("surah_number", 0)
                        if (rSurah !in 1..114) continue
                        val rSurahAr = rObj.optString("surah_name_ar", "")
                        val rAyah = if (rObj.isNull("ayah")) null else rObj.optInt("ayah", -1).takeIf { it > 0 }
                        val rNote = rObj.optString("note", "")
                        val refResolved = ArrayList<String>()
                        val rKeysArr = rObj.optJSONArray("resolved_keys")
                        if (rKeysArr != null) {
                            for (k in 0 until rKeysArr.length()) {
                                val rvk = rKeysArr.optString(k, "")
                                if (rvk.isNotBlank()) {
                                    refResolved.add(rvk)
                                    resolvedSet.add(rvk)
                                }
                            }
                        } else if (rAyah != null) {
                            val rvk = "$rSurah:$rAyah"
                            refResolved.add(rvk)
                            resolvedSet.add(rvk)
                        }
                        val quotes = braceQuoteRegex.findAll(rNote)
                            .map { tokenizeArabicPhrase(it.groupValues[1]) }
                            .filter { it.isNotEmpty() }
                            .toList()
                        refs.add(
                            AsrarRefRaw(
                                surahNumber = rSurah,
                                surahNameAr = rSurahAr,
                                ayah = rAyah,
                                note = rNote,
                                resolvedKeys = refResolved,
                                quotedTokensList = quotes
                            )
                        )
                    }
                }

                list.add(
                    AsrarEntryRaw(
                        id = id,
                        surahNumber = surahNum,
                        surahNameAr = surahNameAr,
                        phraseAr = phraseAr,
                        phraseTokens = phraseTokens,
                        phraseSkeletons = phraseSkeletons,
                        differenceType = diffType,
                        explanationAr = explanationAr,
                        resolvedVerseKeys = resolvedSet,
                        refs = refs
                    )
                )
            }
        } catch (_: Throwable) {
        }
        asrarEntries = list
        return list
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
        val bySurahLists = HashMap<Int, ArrayList<Int>>(128)
        val trigramMap = HashMap<String, ArrayList<Int>>()
        val bigramMap = HashMap<String, ArrayList<Int>>()
        for (key in order) {
            val ws = wordsByKey[key] ?: continue
            val tokens = ws.map { w ->
                val n = ArabicText.normalize(w)
                if (n.isEmpty()) w else n
            }
            val parts = key.split(":")
            val surahNum = parts[0].toInt()
            val entry = VerseEntry(
                key = key,
                surah = surahNum,
                ayah = parts[1].toInt(),
                page = pageByKey[key] ?: 1,
                words = ws,
                tokens = tokens
            )
            val idx = verses.size
            verses.add(entry)
            byKey[key] = idx
            bySurahLists.getOrPut(surahNum) { ArrayList() }.add(idx)
            if (tokens.size >= 2) {
                val seenBi = HashSet<String>()
                for (i in 0..tokens.size - 2) {
                    val bg = tokens[i] + " " + tokens[i + 1]
                    if (seenBi.add(bg)) bigramMap.getOrPut(bg) { ArrayList() }.add(idx)
                }
            }
            if (tokens.size >= 3) {
                val seenTri = HashSet<String>()
                for (i in 0..tokens.size - 3) {
                    val tg = tokens[i] + " " + tokens[i + 1] + " " + tokens[i + 2]
                    if (seenTri.add(tg)) trigramMap.getOrPut(tg) { ArrayList() }.add(idx)
                }
            }
        }
        val bySurah = HashMap<Int, IntArray>(bySurahLists.size * 2)
        for ((s, l) in bySurahLists) bySurah[s] = l.toIntArray()
        val trigrams = HashMap<String, IntArray>(trigramMap.size * 2)
        for ((g, l) in trigramMap) trigrams[g] = l.toIntArray()
        val bigrams = HashMap<String, IntArray>(bigramMap.size * 2)
        for ((g, l) in bigramMap) bigrams[g] = l.toIntArray()

        val built = Index(verses, byKey, bySurah, trigrams, bigrams)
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

        // Jika satu baris mushaf berisi lebih dari 1 ayat dan ujung kuas tidak sengaja menyenggol
        // 1 kata milik ayat tetangga (misal 4 kata di ayat A dan cuma 1 kata di ayat B),
        // saring agar fokus pada ayat utama yang benar-benar dicoret!
        val countByVerse = mapped.words.groupingBy { it.verseKey }.eachCount()
        val dominantCount = countByVerse.values.maxOrNull() ?: 1
        val filteredWords = if (countByVerse.size > 1 && dominantCount >= 2) {
            mapped.words.filter { w ->
                val c = countByVerse[w.verseKey] ?: 0
                c >= 2 && c >= (dominantCount * 0.35f).toInt()
            }.ifEmpty { mapped.words }
        } else {
            mapped.words
        }

        val selectedKeys = filteredWords.map { it.verseKey }.distinct()
        var qWords = filteredWords.map { it.text }
        var qTokens = qWords.map { normalizedOrSelf(it) }
        var wholeVerse = false

        // Hanya jika pengguna hanya mengetuk 1 kata tunggal (< 2 kata), perluas ke seluruh ayat yang diketuk
        if (qTokens.size < 2) {
            val ws = ArrayList<String>()
            for (k in selectedKeys) idx.byKey[k]?.let { ws.addAll(idx.verses[it].words) }
            if (ws.isNotEmpty()) {
                qWords = ws
                qTokens = ws.map { normalizedOrSelf(it) }
                wholeVerse = true
            }
        }

        val m = qTokens.size
        val minRequiredMatch = min(2, m)
        val selfSet = selectedKeys.toSet()
        val selectedSurahs = selectedKeys.mapNotNull { it.substringBefore(':').toIntOrNull() }.toSet()
        val qSkeletons = qWords.map { ArabicText.rasmSkeleton(it).ifEmpty { "VOWEL_WORD" } }

        // =========================================================================
        // 1. KITAB ASRĀR AL-TAKRĀR FĪ AL-QUR’ĀN (IMAM AL-KIRMĀNĪ — 588 BAB)
        //    Setiap bab kini memiliki `resolvedVerseKeys` (100% dari 588 bab terpetakan tepat
        //    ke verseKey "surah:ayah") + pencocokan Rasm Skeleton (Utsmani <-> Imla'i).
        // =========================================================================
        val asrarRawList = ensureAsrarEntries(context)
        val matchedAsrarEntries = ArrayList<AsrarEntryRaw>()

        for (entry in asrarRawList) {
            val hasExactVerseKey = selectedKeys.any { it in entry.resolvedVerseKeys }
            val isMainSurah = entry.surahNumber in selectedSurahs
            val isRefSurah = !isMainSurah && entry.refs.any { it.surahNumber in selectedSurahs }

            if (hasExactVerseKey) {
                // Pastikan bagian ayat yang dicoret memang menyentuh frasa yang dibahas di bab ini
                // (atau jika pengguna mencoret seluruh ayat / >35% frasa)
                val pSkels = entry.phraseSkeletons
                val skelMatchCount = lcsMatchedIndices(pSkels, qSkeletons).size
                val tokMatchCount = lcsMatchedIndices(entry.phraseTokens, qTokens).size
                val bestMatch = max(skelMatchCount, tokMatchCount)
                if (wholeVerse || bestMatch >= 1 || pSkels.size <= 2) {
                    matchedAsrarEntries.add(entry)
                    continue
                }
            }

            if (!isMainSurah && !isRefSurah) continue

            if (isMainSurah) {
                val pSkels = entry.phraseSkeletons
                val minNeed = min(2, pSkels.size)
                val lcsSkel = lcsMatchedIndices(pSkels, qSkeletons).size
                val ratioToPhrase = lcsSkel.toFloat() / pSkels.size.coerceAtLeast(1)
                if (lcsSkel >= minNeed && ratioToPhrase >= 0.50f) {
                    matchedAsrarEntries.add(entry)
                }
            } else {
                val matchingRefs = entry.refs.filter { it.surahNumber in selectedSurahs }
                var hit = false
                for (r in matchingRefs) {
                    if (r.resolvedKeys.any { it in selfSet }) {
                        hit = true
                        break
                    }
                    for (qt in r.quotedTokensList) {
                        val minNeed = min(2, qt.size)
                        val lcsQ = lcsMatchedIndices(qt, qTokens).size
                        if (lcsQ >= minNeed && lcsQ.toFloat() / qt.size.coerceAtLeast(1) >= 0.55f) {
                            hit = true
                            break
                        }
                    }
                    if (hit) break
                }
                if (hit) matchedAsrarEntries.add(entry)
            }
        }

        val asrarInsights = matchedAsrarEntries.distinctBy { it.id }.take(3).map { e ->
            AsrarAlTakrarInsight(
                id = e.id,
                surahNumber = e.surahNumber,
                surahNameAr = e.surahNameAr,
                phraseAr = e.phraseAr,
                differenceType = e.differenceType,
                differenceLabelId = differenceTypeToIndonesianLabel(e.differenceType),
                explanationAr = e.explanationAr
            )
        }

        val matches = ArrayList<Match>()
        val addedKeys = HashSet<String>()

        // Tambahkan semua ayat pasangan/pembanding dari bab Asrar al-Takrar yang cocok
        for (entry in matchedAsrarEntries.take(3)) {
            // a) Pasangan dari setiap ayah_ref yang sudah ter-resolve ke verseKey pasti
            for (ref in entry.refs) {
                val refNoteClean = ref.note.takeIf {
                    it.isNotBlank() &&
                        !it.contains("لم يذكر الكتاب") &&
                        !it.contains("surah utama") &&
                        !it.contains("ayat utama")
                }
                val candidateVks = if (ref.resolvedKeys.isNotEmpty()) {
                    ref.resolvedKeys
                } else {
                    val searchQuotes = if (ref.quotedTokensList.isNotEmpty()) {
                        ref.quotedTokensList
                    } else {
                        listOf(entry.phraseTokens)
                    }
                    listOfNotNull(resolveVerseInSurah(idx, ref.surahNumber, ref.ayah, searchQuotes, qTokens)?.key)
                }
                for (vk in candidateVks) {
                    if (vk in selfSet || !addedKeys.add(vk)) continue
                    val vi = idx.byKey[vk] ?: continue
                    val v = idx.verses[vi]
                    val matchedIdx = rasmAwareMatchedIndices(qWords, v.words).ifEmpty {
                        lcsMatchedIndices(entry.phraseTokens, v.tokens)
                    }
                    val denom = min(qTokens.size, v.tokens.size).coerceAtLeast(1)
                    val sc = (matchedIdx.size.toFloat() / denom).coerceIn(0.60f, 0.99f)
                    matches.add(
                        Match(
                            verse = v,
                            score = sc,
                            isCuratedHuffaz = false,
                            isAsrarAlTakrar = true,
                            asrarNoteAr = refNoteClean ?: "سورة ${ref.surahNameAr}: {${entry.phraseAr}}",
                            words = v.words.mapIndexed { i, w -> CandidateWord(w, i in matchedIdx) }
                        )
                    )
                }
            }
            // b) Semua verseKey lain di resolvedVerseKeys bab ini (misal ayat utama bab ketika pengguna sedang di surat pembanding)
            for (vk in entry.resolvedVerseKeys) {
                if (vk in selfSet || !addedKeys.add(vk)) continue
                val vi = idx.byKey[vk] ?: continue
                val v = idx.verses[vi]
                val matchedIdx = rasmAwareMatchedIndices(qWords, v.words).ifEmpty {
                    lcsMatchedIndices(entry.phraseTokens, v.tokens)
                }
                val denom = min(qTokens.size, v.tokens.size).coerceAtLeast(1)
                val sc = (matchedIdx.size.toFloat() / denom).coerceIn(0.60f, 0.99f)
                matches.add(
                    Match(
                        verse = v,
                        score = sc,
                        isCuratedHuffaz = false,
                        isAsrarAlTakrar = true,
                        asrarNoteAr = "الموضع المقابل في سورة ${entry.surahNameAr}: {${entry.phraseAr}}",
                        words = v.words.mapIndexed { i, w -> CandidateWord(w, i in matchedIdx) }
                    )
                )
            }
        }

        // =========================================================================
        // 2. RUJUKAN KITAB HUFFAZ (WAQAR144 / QARI IDREES AL-ASIM)
        // =========================================================================
        val curated = ensureCuratedMap(context)
        val curatedTargetKeys = LinkedHashSet<String>()
        for (sk in selectedKeys) {
            curated[sk]?.let { curatedTargetKeys.addAll(it) }
        }
        curatedTargetKeys.removeAll(selfSet)

        val huffazMatches = ArrayList<Match>()
        for (targetKey in curatedTargetKeys) {
            if (targetKey in addedKeys) continue
            val vi = idx.byKey[targetKey] ?: continue
            val v = idx.verses[vi]
            val matchedIdx = lcsMatchedIndices(qTokens, v.tokens)
            if (!wholeVerse && matchedIdx.size < minRequiredMatch) continue
            if (matchedIdx.isEmpty()) continue

            val denom = min(qTokens.size, v.tokens.size).coerceAtLeast(1)
            val lcsScore = (matchedIdx.size.toFloat() / denom).coerceIn(0.50f, 0.99f)
            huffazMatches.add(
                Match(
                    verse = v,
                    score = lcsScore,
                    isCuratedHuffaz = true,
                    isAsrarAlTakrar = false,
                    words = v.words.mapIndexed { i, w -> CandidateWord(w, i in matchedIdx) }
                )
            )
            addedKeys.add(v.key)
        }
        huffazMatches.sortByDescending { it.score }
        matches.addAll(huffazMatches)

        // =========================================================================
        // 3. PENCOCOKAN MATEMATIS (3-GRAM / 2-GRAM + LCS) DENGAN BATAS KETAT >= 50%
        // =========================================================================
        val candidates = HashMap<Int, Int>()
        if (m >= 3) {
            val seenTri = HashSet<String>()
            for (i in 0..m - 3) {
                val tg = qTokens[i] + " " + qTokens[i + 1] + " " + qTokens[i + 2]
                if (!seenTri.add(tg)) continue
                idx.trigrams[tg]?.forEach { v -> candidates[v] = (candidates[v] ?: 0) + 3 }
            }
        }
        if (m >= 2) {
            val seenBi = HashSet<String>()
            for (i in 0..m - 2) {
                val bg = qTokens[i] + " " + qTokens[i + 1]
                if (!seenBi.add(bg)) continue
                idx.bigrams[bg]?.forEach { v -> candidates[v] = (candidates[v] ?: 0) + 1 }
            }
        }

        val ranked = candidates.entries
            .filter { idx.verses[it.key].key !in selfSet && idx.verses[it.key].key !in addedKeys }
            .sortedByDescending { it.value }
            .take(80)

        val algorithmicMatches = ArrayList<Match>()
        for ((vi, _) in ranked) {
            val v = idx.verses[vi]
            val matchedIdx = lcsMatchedIndices(qTokens, v.tokens)
            val lcs = matchedIdx.size
            if (lcs < minRequiredMatch) continue
            // Rasio kemiripan terhadap frasa yang distabilo WAJIB >= 50% (MIN_MATH_SIMILARITY)
            val ratio = lcs.toFloat() / m.coerceAtLeast(1)
            if (ratio < MIN_MATH_SIMILARITY) continue
            if (m >= 4 && lcs < 2) continue
            algorithmicMatches.add(
                Match(
                    verse = v,
                    score = ratio.coerceIn(MIN_MATH_SIMILARITY, 1.0f),
                    isCuratedHuffaz = false,
                    isAsrarAlTakrar = false,
                    words = v.words.mapIndexed { i, w -> CandidateWord(w, i in matchedIdx) }
                )
            )
        }
        algorithmicMatches.sortWith(
            compareByDescending<Match> { it.words.count { w -> w.matched } }
                .thenByDescending { it.score }
        )
        matches.addAll(algorithmicMatches)

        return Result(
            queryKeys = selectedKeys,
            queryWords = qWords,
            lines = mapped.lines,
            usedWholeVerse = wholeVerse,
            asrarInsights = asrarInsights,
            matches = matches.take(15)
        )
    }

    /**
     * Mencari ayat spesifik di dalam Surat [surahNumber] berdasarkan nomor ayat eksplisit [explicitAyah]
     * atau berdasarkan daftar kutipan frasa Arab [quoteTokensList] dari kitab *Asrār al-Takrār*.
     */
    private fun resolveVerseInSurah(
        idx: Index,
        surahNumber: Int,
        explicitAyah: Int?,
        quoteTokensList: List<List<String>>,
        fallbackQueryTokens: List<String>
    ): VerseEntry? {
        if (explicitAyah != null) {
            idx.byKey["$surahNumber:$explicitAyah"]?.let { return idx.verses[it] }
        }
        val surahVerseIndices = idx.bySurah[surahNumber] ?: return null
        var bestVerse: VerseEntry? = null
        var bestScore = 0f

        for (qTokens in quoteTokensList) {
            if (qTokens.isEmpty()) continue
            for (vi in surahVerseIndices) {
                val v = idx.verses[vi]
                val lcs = lcsMatchedIndices(qTokens, v.tokens).size
                if (lcs == 0) continue
                val ratio = lcs.toFloat() / qTokens.size.coerceAtLeast(1)
                if (ratio > bestScore && (lcs >= min(2, qTokens.size) || ratio >= 0.65f)) {
                    bestScore = ratio
                    bestVerse = v
                }
            }
            if (bestVerse != null && bestScore >= 0.75f) return bestVerse
        }

        if (bestVerse == null && fallbackQueryTokens.isNotEmpty()) {
            for (vi in surahVerseIndices) {
                val v = idx.verses[vi]
                val lcs = lcsMatchedIndices(fallbackQueryTokens, v.tokens).size
                val ratio = lcs.toFloat() / fallbackQueryTokens.size.coerceAtLeast(1)
                if (ratio > bestScore && lcs >= min(2, fallbackQueryTokens.size) && ratio >= 0.45f) {
                    bestScore = ratio
                    bestVerse = v
                }
            }
        }
        return bestVerse
    }

    private fun normalizedOrSelf(w: String): String {
        val n = ArabicText.normalize(w)
        return if (n.isEmpty()) w else n
    }

    /**
     * Mencocokkan kata-kata pada ayat kandidat [bWords] terhadap kata-kata yang dicoret [aWords]
     * menggunakan perbandingan Rasm Skeleton (sehingga perbedaan 1 huruf awal seperti `وسواء` vs `سواء`
     * atau `فكلا` vs `وكلا` pada Kitab *Asrār al-Takrār* tetap tersorot merah dengan akurat!).
     */
    private fun rasmAwareMatchedIndices(aWords: List<String>, bWords: List<String>): Set<Int> {
        val aSkels = aWords.map { ArabicText.rasmSkeleton(it) }
        val bSkels = bWords.map { ArabicText.rasmSkeleton(it) }
        val n = aSkels.size
        val m = bSkels.size

        fun isRasmSimilar(s1: String, s2: String): Boolean {
            if (s1.isEmpty() || s2.isEmpty()) return false
            if (s1 == s2) return true
            // Variasi awalan huruf 'athaf (wawu / fa') atau lam ta'kid yang sering dibahas di Asrar al-Takrar
            if (s1.length >= 2 && s2.length >= 2) {
                if ((s1[0] == 'و' || s1[0] == 'ف' || s1[0] == 'ل') && s1.substring(1) == s2) return true
                if ((s2[0] == 'و' || s2[0] == 'ف' || s2[0] == 'ل') && s2.substring(1) == s1) return true
                if ((s1[0] == 'و' || s1[0] == 'ف') && (s2[0] == 'و' || s2[0] == 'ف') && s1.substring(1) == s2.substring(1)) return true
            }
            return false
        }

        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (isRasmSimilar(aSkels[i], bSkels[j])) {
                    dp[i + 1][j + 1] + 1
                } else {
                    max(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }
        val res = HashSet<Int>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            if (isRasmSimilar(aSkels[i], bSkels[j])) {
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
