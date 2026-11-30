package com.fiha.quran

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Font khusus Al-Qur'an Rasm Uthmani (Amiri Quran) yang dibundel di dalam APK agar tidak ikut font bawaan HP (HyperOS/dll). */
val MushafArabicFontFamily = FontFamily(Font(R.font.mushaf_arabic))

private sealed interface InfoState {
    data object Checking : InfoState
    data class NeedText(val have: Int) : InfoState
    data class Downloading(val done: Int, val total: Int) : InfoState
    data object Analyzing : InfoState
    data class Ready(val result: MutashabihatEngine.Result) : InfoState
    data class Failed(val message: String) : InfoState
}

private fun surahName(n: Int): String =
    QuranData.SURAHS.getOrNull(n - 1)?.name ?: "Surat $n"

private fun verseLabel(key: String): String {
    val parts = key.split(":")
    val s = parts.getOrNull(0)?.toIntOrNull() ?: return key
    return "QS. ${surahName(s)} ($key)"
}

/**
 * Menyimpan catatan hafalan pribadi per coretan stabilo di `/sdcard/FihaQuran/notes/stroke_<id>.txt`.
 */
object StrokeNoteStore {
    private val notesDir: File
        get() = File(Storage.root, "notes")

    private fun noteFile(strokeId: Long): File =
        File(notesDir, "stroke_$strokeId.txt")

    fun loadNote(strokeId: Long): String {
        val f = noteFile(strokeId)
        return if (f.exists()) runCatching { f.readText() }.getOrDefault("") else ""
    }

    fun saveNote(strokeId: Long, text: String) {
        runCatching {
            if (!notesDir.exists()) notesDir.mkdirs()
            val f = noteFile(strokeId)
            if (text.isBlank()) {
                if (f.exists()) f.delete()
            } else {
                f.writeText(text)
            }
        }
    }
}

/**
 * Popup "Ayat Mirip (Mutasyabihat)":
 * - Menampilkan lafaz ayat yang distabilo dengan font khusus Mushaf (Amiri Quran).
 * - Menampilkan daftar ayat lain di Al-Qur'an yang memiliki kemiripan lafaz/frasa.
 * - Kata-kata yang SAMA / MIRIP dengan yang distabilo justru disorot warna MERAH TEBAL mencolok
 *   agar mata langsung menangkap bagian yang mirip dalam sekejap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StrokeInfoSheet(
    page: Int,
    stroke: HighlightManager.BrushStroke,
    prefs: Prefs,
    onOpenPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<InfoState>(InfoState.Checking) }
    var retry by remember { mutableIntStateOf(0) }

    LaunchedEffect(stroke.id, retry) {
        val ready = withContext(Dispatchers.IO) { QuranTextRepository.isComplete() }
        if (!ready) {
            state = InfoState.NeedText(withContext(Dispatchers.IO) { QuranTextRepository.availableCount() })
            return@LaunchedEffect
        }
        state = InfoState.Analyzing
        var err: String? = null
        val result = try {
            withContext(Dispatchers.Default) { MutashabihatEngine.analyze(page, stroke, context) }
        } catch (e: Throwable) {
            err = e.message ?: e.javaClass.simpleName
            null
        }
        state = if (result != null) {
            InfoState.Ready(result)
        } else {
            InfoState.Failed(
                err ?: "Coretan tidak bisa dipetakan ke ayat. Coba sapu tepat di atas baris teks ayat."
            )
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = QuranColors.SurfacePrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Ayat Mirip (Mutasyabihat)",
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = QuranColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))

            when (val s = state) {
                InfoState.Checking, InfoState.Analyzing -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = QuranColors.PrimaryAccent
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Mencari kemiripan ayat…", fontSize = 14.sp, color = QuranColors.TextSecondary)
                    }
                }

                is InfoState.NeedText -> {
                    Text(
                        text = "Untuk mendeteksi kalimat ayat yang distabilo dan mencari kemiripannya di seluruh Al-Qur'an (secara offline), " +
                            "unduh data teks 604 halaman sekali saja (~2 MB) ke:\n${QuranTextRepository.textDir.absolutePath}\n\n" +
                            "Tersedia: ${s.have} / ${QuranData.TOTAL_PAGES} halaman.",
                        fontSize = 14.sp,
                        color = QuranColors.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                state = InfoState.Downloading(0, QuranData.TOTAL_PAGES)
                                val failed = QuranTextRepository.downloadAll { d, t ->
                                    state = InfoState.Downloading(d, t)
                                }
                                MutashabihatEngine.invalidate()
                                if (failed > 0) {
                                    state = InfoState.Failed(
                                        "$failed halaman gagal diunduh. Periksa koneksi internet lalu tekan Coba Lagi."
                                    )
                                } else {
                                    retry++
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = QuranColors.PrimaryAccent),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Unduh Data Teks Al-Qur'an (Sekali Saja)")
                    }
                }

                is InfoState.Downloading -> {
                    Text(
                        text = "Mengunduh data teks: ${s.done} / ${s.total} halaman",
                        fontSize = 14.sp,
                        color = QuranColors.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth(),
                        color = QuranColors.PrimaryAccent
                    )
                }

                is InfoState.Failed -> {
                    Text(text = s.message, fontSize = 14.sp, color = Color(0xFFD32F2F))
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { retry++ },
                        colors = ButtonDefaults.buttonColors(containerColor = QuranColors.PrimaryAccent),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Coba Lagi")
                    }
                }

                is InfoState.Ready -> ReadyContent(
                    strokeId = stroke.id,
                    result = s.result,
                    onOpenPage = onOpenPage
                )
            }
        }
    }
}

@Composable
private fun ReadyContent(
    strokeId: Long,
    result: MutashabihatEngine.Result,
    onOpenPage: (Int) -> Unit
) {
    var personalNote by remember(strokeId) { mutableStateOf(StrokeNoteStore.loadNote(strokeId)) }

    Text(
        text = "Kalimat Ayat yang Distabilo",
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = QuranColors.TextSecondary
    )
    Text(
        text = result.queryKeys.joinToString(", ") { verseLabel(it) } +
            "  •  Baris ${result.lines.joinToString(", ")}",
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = QuranColors.PrimaryAccent,
        modifier = Modifier.padding(top = 2.dp)
    )

    // Lafaz yang distabilo dengan Font Mushaf & warna merah tebal agar selaras dengan sorotan di bawah
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Text(
            text = result.queryWords.joinToString(" "),
            fontFamily = MushafArabicFontFamily,
            fontSize = 23.sp,
            lineHeight = 44.sp,
            color = if (QuranColors.isDark) Color(0xFFFF8A80) else Color(0xFFC62828),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .background(
                    if (QuranColors.isDark) Color(0xFF2C2612) else Color(0xFFFFF9C4),
                    RoundedCornerShape(8.dp)
                )
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }

    if (result.usedWholeVerse) {
        Text(
            text = "Coretan pendek (1–2 kata), menampilkan seluruh ayat yang tersentuh.",
            fontSize = 12.sp,
            color = QuranColors.TextSecondary,
            modifier = Modifier.padding(top = 6.dp)
        )
    }

    Spacer(modifier = Modifier.height(10.dp))

    // Kolom catatan pribadi penghafal (opsional, otomatis tersimpan saat diketik)
    OutlinedTextField(
        value = personalNote,
        onValueChange = {
            personalNote = it
            StrokeNoteStore.saveNote(strokeId, it)
        },
        label = { Text("Catatan Hafalan Pribadi (Opsional)", fontSize = 12.5.sp) },
        placeholder = { Text("Tulis pengingat/catatan untuk ayat ini…", fontSize = 12.5.sp) },
        modifier = Modifier.fillMaxWidth()
    )

    // =================================================================================
    // KARTU KITAB ASRĀR AL-TAKRĀR FĪ AL-QUR’ĀN (IMAM AL-KIRMĀNĪ — TAWJĪH MUTASYĀBIHĀT)
    // =================================================================================
    if (result.asrarInsights.isNotEmpty()) {
        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)
        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "📖 Tinjauan Kitab Asrār al-Takrār (Al-Kirmānī)",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = QuranColors.TextPrimary
        )
        Text(
            text = "Kajian Imam Mahmūd bin Hamzah al-Kirmānī (w. 505 H) tentang keunikan lafaz, rahasia perbedaan, dan pengulangan ayat ini:",
            fontSize = 12.sp,
            color = QuranColors.TextSecondary,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
        )

        val goldBorder = if (QuranColors.isDark) Color(0x88D4AF37) else Color(0xFFB8860B)
        val goldBg = if (QuranColors.isDark) Color(0xFF231E12) else Color(0xFFFFFBF0)
        val badgeBg = if (QuranColors.isDark) Color(0xFF3A3018) else Color(0xFFF5E6C4)
        val badgeTextCol = if (QuranColors.isDark) Color(0xFFFFD54F) else Color(0xFF6D4C00)

        result.asrarInsights.forEach { insight ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
                    .background(goldBg, RoundedCornerShape(10.dp))
                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Bab #${insight.id} • سورة ${insight.surahNameAr}",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeTextCol
                    )
                    Text(
                        text = insight.differenceLabelId,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = badgeTextCol,
                        modifier = Modifier
                            .background(badgeBg, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text(
                        text = "﴿ ${insight.phraseAr} ﴾",
                        fontFamily = MushafArabicFontFamily,
                        fontSize = 20.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (QuranColors.isDark) Color(0xFFFFD54F) else Color(0xFF8D5B00),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    )
                    Text(
                        text = insight.explanationAr,
                        fontFamily = MushafArabicFontFamily,
                        fontSize = 18.5.sp,
                        lineHeight = 34.sp,
                        color = QuranColors.TextPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
    HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)
    Spacer(modifier = Modifier.height(10.dp))

    Text(
        text = "Kajian Lafaz Terkait & Ayat Mirip (${result.matches.size})",
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = QuranColors.TextPrimary
    )

    if (result.matches.isEmpty()) {
        Text(
            text = "Tidak ditemukan lafaz terkait atau ayat lain dengan kemiripan frasa ≥ 50%.",
            fontSize = 14.sp,
            color = QuranColors.TextSecondary,
            modifier = Modifier.padding(top = 6.dp)
        )
    } else {
        Text(
            text = "Menampilkan ayat rujukan dari Tinjauan Kitab Asrār al-Takrār, Rujukan Huffaz, serta ayat dengan kemiripan lafaz ≥ 50% (disorot MERAH). Ketuk kartu untuk membuka halamannya.",
            fontSize = 12.sp,
            color = QuranColors.TextSecondary,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
        )
        result.matches.forEach { match ->
            // JUSTU KATA YANG COCOK (w.matched == true) YANG DISOROT MERAH MENCOLOK!
            val annotated = buildAnnotatedString {
                match.words.forEachIndexed { i, w ->
                    if (i > 0) append(" ")
                    if (w.matched) {
                        withStyle(
                            SpanStyle(
                                color = if (QuranColors.isDark) Color(0xFFFF8A80) else Color(0xFFD32F2F),
                                background = if (QuranColors.isDark) Color(0xFF3E3516) else Color(0xFFFFF59D),
                                fontWeight = FontWeight.Bold
                            )
                        ) {
                            append(w.text)
                        }
                    } else {
                        withStyle(
                            SpanStyle(
                                color = QuranColors.TextPrimary
                            )
                        ) {
                            append(w.text)
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
                    .background(QuranColors.CardSubtle, RoundedCornerShape(10.dp))
                    .clickable { onOpenPage(match.verse.page) }
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = verseLabel(match.verse.key),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = QuranColors.PrimaryAccent
                    )
                    Text(
                        text = when {
                            match.isAsrarAlTakrar -> "📖 Asrār al-Takrār  •  Hal. ${match.verse.page}"
                            match.isCuratedHuffaz -> "📚 Rujukan Huffaz  •  Hal. ${match.verse.page}"
                            else -> "Hal. ${match.verse.page}  •  Kemiripan ${(match.score * 100).toInt()}%"
                        },
                        fontSize = 11.5.sp,
                        fontWeight = if (match.isAsrarAlTakrar || match.isCuratedHuffaz) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            match.isAsrarAlTakrar -> if (QuranColors.isDark) Color(0xFFFFD54F) else Color(0xFF8D5B00)
                            match.isCuratedHuffaz -> Color(0xFF2E7D32)
                            else -> QuranColors.TextSecondary
                        }
                    )
                }
                if (!match.asrarNoteAr.isNullOrBlank()) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Text(
                            text = "💡 ${match.asrarNoteAr}",
                            fontFamily = MushafArabicFontFamily,
                            fontSize = 16.sp,
                            lineHeight = 28.sp,
                            color = if (QuranColors.isDark) Color(0xFFFFD54F) else Color(0xFF795548),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                        )
                    }
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text(
                        text = annotated,
                        fontFamily = MushafArabicFontFamily,
                        fontSize = 22.sp,
                        lineHeight = 42.sp,
                        color = QuranColors.TextPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    )
                }
            }
        }
    }
}
