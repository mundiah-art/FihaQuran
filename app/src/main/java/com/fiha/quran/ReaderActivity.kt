package com.fiha.quran

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.LruCache
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Layar baca Mushaf 604 halaman dengan HorizontalPager RTL (geser layaknya membuka mushaf asli),
 * double-tap & pinch-to-zoom, mode malam, bookmark, dan slider halaman.
 */
class ReaderActivity : ComponentActivity() {

    companion object {
        const val EXTRA_PAGE = "page"
    }

    private lateinit var prefs: Prefs
    private val bitmapCache = LruCache<Int, Bitmap>(7)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val initialPage = (savedInstanceState?.getInt(EXTRA_PAGE)
            ?: intent.getIntExtra(EXTRA_PAGE, prefs.lastPage))
            .coerceIn(1, QuranData.TOTAL_PAGES)

        val screenWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1080)

        setContent {
            MaterialTheme {
                ReaderScreen(
                    initialPage = initialPage,
                    prefs = prefs,
                    loadPageBitmap = { page -> loadBitmap(page, screenWidth) },
                    onBack = { finish() }
                )
            }
        }
    }

    private suspend fun loadBitmap(page: Int, reqWidth: Int): Bitmap? {
        bitmapCache.get(page)?.let { return it }
        return withContext(Dispatchers.IO) {
            bitmapCache.get(page)?.let { return@withContext it }
            val file = Storage.pageFile(page)
            if (!file.exists()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= reqWidth) sample *= 2
            val bmp = BitmapFactory.decodeFile(
                file.path,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
            if (bmp != null) bitmapCache.put(page, bmp)
            bmp
        }
    }

    override fun onDestroy() {
        bitmapCache.evictAll()
        super.onDestroy()
    }
}

private val InvertColorMatrix = ColorMatrix(
    floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f
    )
)

private val PaperBackground = Color(0xFFFBF8EF)
private val NightBackground = Color(0xFF0E0E0E)
private val OverlayBarColor = Color(0xD91A1A1A)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReaderScreen(
    initialPage: Int,
    prefs: Prefs,
    loadPageBitmap: suspend (Int) -> Bitmap?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialPage - 1,
        pageCount = { QuranData.TOTAL_PAGES }
    )

    var showBars by remember { mutableStateOf(true) }
    var nightMode by remember { mutableStateOf(prefs.nightMode) }
    val currentPage = pagerState.currentPage + 1
    var isBookmarked by remember(currentPage) { mutableStateOf(prefs.isBookmarked(currentPage)) }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage + 1 }
            .distinctUntilChanged()
            .collect { page ->
                prefs.lastPage = page
                isBookmarked = prefs.isBookmarked(page)
            }
    }

    val currentSurah = QuranData.surahForPage(currentPage)
    val currentJuz = QuranData.juzForPage(currentPage)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (nightMode) NightBackground else PaperBackground)
    ) {
        // RTL HorizontalPager agar geser ke kanan = halaman berikutnya (seperti Mushaf cetak)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize()
            ) { pageIndex ->
                val pageNumber = pageIndex + 1
                MushafPageView(
                    pageNumber = pageNumber,
                    nightMode = nightMode,
                    loadPageBitmap = loadPageBitmap,
                    onSingleTap = { showBars = !showBars }
                )
            }
        }

        // Top Bar Overlay
        AnimatedVisibility(
            visible = showBars,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(OverlayBarColor)
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Kembali",
                        tint = Color.White
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = "${currentSurah.number}. Surat ${currentSurah.name}",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                    Text(
                        text = "Juz' $currentJuz  •  Halaman $currentPage",
                        fontSize = 12.sp,
                        color = Color(0xFFCFD8DC)
                    )
                }

                IconButton(
                    onClick = {
                        val added = prefs.toggleBookmark(currentPage)
                        isBookmarked = added
                        Toast.makeText(
                            context,
                            if (added) "Halaman $currentPage ditambahkan ke Penanda"
                            else "Penanda halaman $currentPage dihapus",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Default.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = "Penanda",
                        tint = if (isBookmarked) Color(0xFF64B5F6) else Color.White
                    )
                }

                IconButton(
                    onClick = {
                        nightMode = !nightMode
                        prefs.nightMode = nightMode
                    }
                ) {
                    Icon(
                        imageVector = if (nightMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = "Mode Malam",
                        tint = Color.White
                    )
                }
            }
        }

        // Bottom Bar Overlay (Page Slider RTL)
        AnimatedVisibility(
            visible = showBars,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(OverlayBarColor)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Juz' $currentJuz",
                        fontSize = 12.sp,
                        color = Color(0xFFCFD8DC)
                    )
                    Text(
                        text = "Halaman $currentPage / ${QuranData.TOTAL_PAGES}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                    Text(
                        text = currentSurah.name,
                        fontSize = 12.sp,
                        color = Color(0xFFCFD8DC)
                    )
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    var sliderValue by remember(currentPage) { mutableFloatStateOf(currentPage.toFloat()) }
                    Slider(
                        value = sliderValue,
                        onValueChange = { sliderValue = it },
                        onValueChangeFinished = {
                            val target = sliderValue.roundToInt().coerceIn(1, QuranData.TOTAL_PAGES)
                            scope.launch { pagerState.scrollToPage(target - 1) }
                        },
                        valueRange = 1f..QuranData.TOTAL_PAGES.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF64B5F6),
                            activeTrackColor = Color(0xFF1976D2),
                            inactiveTrackColor = Color(0xFF546E7A)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun MushafPageView(
    pageNumber: Int,
    nightMode: Boolean,
    loadPageBitmap: suspend (Int) -> Bitmap?,
    onSingleTap: () -> Unit
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = pageNumber) {
        value = loadPageBitmap(pageNumber)
    }

    var scale by remember(pageNumber) { mutableFloatStateOf(1f) }
    var offset by remember(pageNumber) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(pageNumber) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2f
                        }
                    }
                )
            }
            .let { mod ->
                if (scale > 1.01f) {
                    mod.pointerInput(pageNumber) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 3.5f)
                            scale = newScale
                            offset = if (newScale > 1.01f) offset + pan else Offset.Zero
                        }
                    }
                } else {
                    mod
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Halaman $pageNumber",
                contentScale = ContentScale.Fit,
                colorFilter = if (nightMode) ColorFilter.colorMatrix(InvertColorMatrix) else null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        } else {
            CircularProgressIndicator(color = QuranColors.PrimaryAccent)
        }
    }
}
