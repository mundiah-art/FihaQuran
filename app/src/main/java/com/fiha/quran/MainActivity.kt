package com.fiha.quran

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// ============================================================================
// 1. DESIGN SYSTEM & COLOR TOKENS
// ============================================================================
object QuranColors {
    val SurfacePrimary = Color(0xFFFFFFFF)
    val SectionHeader = Color(0xFFCFD8DC)
    val PrimaryAccent = Color(0xFF1976D2)
    val InactiveTabText = Color(0xFF78909C)
    val TextPrimary = Color(0xFF212121)
    val TextSecondary = Color(0xFF757575)
    val IconTint = Color(0xFF424242)
    val DividerColor = Color(0xFFE0E0E0)
}

class MainActivity : ComponentActivity(), AssetDownloader.Listener {

    private lateinit var prefs: Prefs
    private var hasPermission by mutableStateOf(false)
    private var assetsComplete by mutableStateOf(false)
    private var availablePages by mutableIntStateOf(0)
    private var downloadState by mutableStateOf(AssetDownloader.state)
    private var lastReadPage by mutableIntStateOf(1)
    private var bookmarks by mutableStateOf<List<Int>>(emptyList())
    private var nightMode by mutableStateOf(false)
    private var pageCurlEnabled by mutableStateOf(true)
    private var updateState by mutableStateOf(AppUpdater.UpdateState())
    private var showUpdateDialog by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        refreshState()

        setContent {
            MaterialTheme {
                QuranMainScreen(
                    hasPermission = hasPermission,
                    assetsComplete = assetsComplete,
                    availablePages = availablePages,
                    downloadState = downloadState,
                    lastReadPage = lastReadPage,
                    bookmarks = bookmarks,
                    nightMode = nightMode,
                    pageCurlEnabled = pageCurlEnabled,
                    updateState = updateState,
                    showUpdateDialog = showUpdateDialog,
                    onRequestPermission = { requestStoragePermission() },
                    onStartDownload = { startAssetDownload() },
                    onCancelDownload = { AssetDownloader.cancel() },
                    onOpenPage = { page -> openReaderPage(page) },
                    onToggleNightMode = { enabled ->
                        prefs.nightMode = enabled
                        nightMode = enabled
                    },
                    onTogglePageCurl = { enabled ->
                        prefs.pageCurlEnabled = enabled
                        pageCurlEnabled = enabled
                    },
                    onRemoveBookmark = { page ->
                        prefs.toggleBookmark(page)
                        bookmarks = prefs.bookmarks()
                    },
                    onCheckUpdates = {
                        showUpdateDialog = true
                        AppUpdater.checkForUpdates(BuildConfig.VERSION_NAME) { st ->
                            updateState = st
                        }
                    },
                    onDownloadUpdate = { release ->
                        AppUpdater.downloadAndInstall(this, release) { st ->
                            updateState = st
                        }
                    },
                    onInstallReadyUpdate = { file ->
                        AppUpdater.installApk(this, file)
                    },
                    onDismissUpdateDialog = {
                        if (updateState.status != AppUpdater.Status.DOWNLOADING) {
                            showUpdateDialog = false
                        }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AssetDownloader.listener = this
        val wasMissingPerm = !hasPermission
        refreshState()
        if (wasMissingPerm && hasPermission && !assetsComplete && !AssetDownloader.isRunning) {
            startAssetDownload()
        }
    }

    override fun onPause() {
        AssetDownloader.listener = null
        super.onPause()
    }

    override fun onStateChanged(state: AssetDownloader.State) {
        downloadState = state
        if (state.phase == AssetDownloader.Phase.DONE || state.phase == AssetDownloader.Phase.ERROR) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            refreshState()
        }
    }

    private fun refreshState() {
        hasPermission = Storage.hasPermission(this)
        if (hasPermission) {
            availablePages = Storage.availableCount()
            assetsComplete = availablePages == QuranData.TOTAL_PAGES
        } else {
            availablePages = 0
            assetsComplete = false
        }
        downloadState = AssetDownloader.state
        lastReadPage = prefs.lastPage
        bookmarks = prefs.bookmarks()
        nightMode = prefs.nightMode
        pageCurlEnabled = prefs.pageCurlEnabled
    }

    private fun startAssetDownload() {
        if (!hasPermission) {
            requestStoragePermission()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        AssetDownloader.start(BuildConfig.ASSETS_URL)
        downloadState = AssetDownloader.state
    }

    private fun openReaderPage(page: Int) {
        if (!hasPermission) {
            Toast.makeText(this, "Izinkan akses penyimpanan terlebih dahulu", Toast.LENGTH_SHORT).show()
            requestStoragePermission()
            return
        }
        if (!Storage.pageFile(page).exists()) {
            if (!AssetDownloader.isRunning) {
                Toast.makeText(this, "Mengunduh halaman mushaf terlebih dahulu…", Toast.LENGTH_SHORT).show()
                startAssetDownload()
            } else {
                Toast.makeText(this, "Sedang mengunduh halaman mushaf, mohon tunggu…", Toast.LENGTH_SHORT).show()
            }
            return
        }
        prefs.lastPage = page
        lastReadPage = page
        startActivity(Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_PAGE, page))
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
    }
}

// ============================================================================
// 3. UI HIERARCHY & COMPONENT SPECIFICATIONS
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun QuranMainScreen(
    hasPermission: Boolean = true,
    assetsComplete: Boolean = true,
    availablePages: Int = QuranData.TOTAL_PAGES,
    downloadState: AssetDownloader.State = AssetDownloader.State(),
    lastReadPage: Int = 1,
    bookmarks: List<Int> = emptyList(),
    nightMode: Boolean = false,
    pageCurlEnabled: Boolean = true,
    updateState: AppUpdater.UpdateState = AppUpdater.UpdateState(),
    showUpdateDialog: Boolean = false,
    onRequestPermission: () -> Unit = {},
    onStartDownload: () -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onOpenPage: (Int) -> Unit = {},
    onToggleNightMode: (Boolean) -> Unit = {},
    onTogglePageCurl: (Boolean) -> Unit = {},
    onRemoveBookmark: (Int) -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onDownloadUpdate: (AppUpdater.ReleaseInfo) -> Unit = {},
    onInstallReadyUpdate: (java.io.File) -> Unit = {},
    onDismissUpdateDialog: () -> Unit = {}
) {
    val tabs = listOf("SURAT", "JUZ'", "PENANDA")
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()

    var isSearching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showGoToPageDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = QuranColors.SurfacePrimary,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(QuranColors.SurfacePrimary)
            ) {
                // A. Top App Bar
                if (!isSearching) {
                    TopAppBar(
                        title = {
                            Text(
                                text = "Quran",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Normal,
                                color = QuranColors.TextPrimary
                            )
                        },
                        actions = {
                            // 1. Open Book icon - Last Read
                            IconButton(onClick = { onOpenPage(lastReadPage) }) {
                                Icon(
                                    imageVector = Icons.Outlined.MenuBook,
                                    contentDescription = "Terakhir Dibaca (Hal. $lastReadPage)",
                                    tint = QuranColors.IconTint
                                )
                            }
                            // 2. Search icon - Search
                            IconButton(onClick = { isSearching = true }) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "Cari Surat / Halaman",
                                    tint = QuranColors.IconTint
                                )
                            }
                            // 3. Overflow icon - Menu (Titik 3 Pojok)
                            Box {
                                IconButton(onClick = { showOverflowMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Menu",
                                        tint = QuranColors.IconTint
                                    )
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false },
                                    modifier = Modifier.background(QuranColors.SurfacePrimary)
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "Pengaturan",
                                                fontWeight = FontWeight.Medium,
                                                color = QuranColors.TextPrimary
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Outlined.Settings,
                                                contentDescription = null,
                                                tint = QuranColors.IconTint
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showSettingsDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "Cek Update Aplikasi",
                                                color = QuranColors.TextPrimary
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Outlined.SystemUpdate,
                                                contentDescription = null,
                                                tint = QuranColors.PrimaryAccent
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            onCheckUpdates()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Lompat ke halaman…", color = QuranColors.TextPrimary) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Outlined.Numbers,
                                                contentDescription = null,
                                                tint = QuranColors.IconTint
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showGoToPageDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            val surah = QuranData.surahForPage(lastReadPage)
                                            Text(
                                                "Terakhir dibaca (Hal. $lastReadPage - ${surah.name})",
                                                color = QuranColors.TextPrimary
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Outlined.MenuBook,
                                                contentDescription = null,
                                                tint = QuranColors.IconTint
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            onOpenPage(lastReadPage)
                                        }
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = QuranColors.SurfacePrimary,
                            scrolledContainerColor = QuranColors.SurfacePrimary,
                            titleContentColor = QuranColors.TextPrimary,
                            actionIconContentColor = QuranColors.IconTint
                        )
                    )
                } else {
                    // Search Bar Mode
                    TopAppBar(
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    isSearching = false
                                    searchQuery = ""
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Tutup pencarian",
                                    tint = QuranColors.IconTint
                                )
                            }
                        },
                        title = {
                            TextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        text = "Cari surat, arti, atau halaman (1-604)…",
                                        fontSize = 15.sp,
                                        color = QuranColors.TextSecondary
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        val pageNum = searchQuery.trim().toIntOrNull()
                                        if (pageNum != null && pageNum in 1..QuranData.TOTAL_PAGES) {
                                            onOpenPage(pageNum)
                                        }
                                    }
                                ),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    focusedTextColor = QuranColors.TextPrimary,
                                    unfocusedTextColor = QuranColors.TextPrimary,
                                    cursorColor = QuranColors.PrimaryAccent
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        actions = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Hapus",
                                        tint = QuranColors.IconTint
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = QuranColors.SurfacePrimary
                        )
                    )
                }

                // B. Navigation Tab Bar
                TabRow(
                    selectedTabIndex = pagerState.currentPage,
                    containerColor = QuranColors.SurfacePrimary,
                    contentColor = QuranColors.PrimaryAccent,
                    indicator = { tabPositions ->
                        if (pagerState.currentPage in tabPositions.indices) {
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[pagerState.currentPage]),
                                height = 2.5.dp,
                                color = QuranColors.PrimaryAccent
                            )
                        }
                    },
                    divider = {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = QuranColors.DividerColor
                        )
                    }
                ) {
                    tabs.forEachIndexed { index, title ->
                        val isSelected = pagerState.currentPage == index
                        Tab(
                            selected = isSelected,
                            onClick = {
                                scope.launch { pagerState.animateScrollToPage(index) }
                            },
                            text = {
                                Text(
                                    text = title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isSelected) {
                                        QuranColors.PrimaryAccent
                                    } else {
                                        QuranColors.InactiveTabText
                                    }
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(QuranColors.SurfacePrimary)
        ) {
            AnimatedVisibility(visible = !hasPermission || !assetsComplete) {
                AssetSetupBanner(
                    hasPermission = hasPermission,
                    availablePages = availablePages,
                    downloadState = downloadState,
                    onRequestPermission = onRequestPermission,
                    onStartDownload = onStartDownload,
                    onCancelDownload = onCancelDownload
                )
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { tabPage ->
                when (tabPage) {
                    0 -> SuratTabList(
                        searchQuery = searchQuery,
                        onOpenPage = onOpenPage
                    )
                    1 -> JuzTabList(
                        searchQuery = searchQuery,
                        onOpenPage = onOpenPage
                    )
                    2 -> PenandaTabList(
                        lastReadPage = lastReadPage,
                        bookmarks = bookmarks,
                        onOpenPage = onOpenPage,
                        onRemoveBookmark = onRemoveBookmark
                    )
                }
            }
        }
    }

    if (showSettingsDialog) {
        QuranSettingsDialog(
            pageCurlEnabled = pageCurlEnabled,
            nightMode = nightMode,
            hasPermission = hasPermission,
            availablePages = availablePages,
            downloadState = downloadState,
            onTogglePageCurl = onTogglePageCurl,
            onToggleNightMode = onToggleNightMode,
            onCheckUpdates = {
                showSettingsDialog = false
                onCheckUpdates()
            },
            onRequestPermission = {
                showSettingsDialog = false
                onRequestPermission()
            },
            onStartDownload = {
                showSettingsDialog = false
                onStartDownload()
            },
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (showUpdateDialog) {
        AppUpdateDialog(
            updateState = updateState,
            onDownloadUpdate = onDownloadUpdate,
            onInstallReadyUpdate = onInstallReadyUpdate,
            onRetryCheck = onCheckUpdates,
            onDismiss = onDismissUpdateDialog
        )
    }

    if (showGoToPageDialog) {
        GoToPageDialog(
            initialPage = lastReadPage,
            onDismiss = { showGoToPageDialog = false },
            onConfirm = { page ->
                showGoToPageDialog = false
                onOpenPage(page)
            }
        )
    }
}

// ============================================================================
// DIALOG UPDATE GITHUB RELEASE & CHANGELOG
// ============================================================================
@Composable
private fun AppUpdateDialog(
    updateState: AppUpdater.UpdateState,
    onDownloadUpdate: (AppUpdater.ReleaseInfo) -> Unit,
    onInstallReadyUpdate: (java.io.File) -> Unit,
    onRetryCheck: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = QuranColors.SurfacePrimary,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    tint = QuranColors.PrimaryAccent
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = when (updateState.status) {
                        AppUpdater.Status.CHECKING -> "Memeriksa Update…"
                        AppUpdater.Status.AVAILABLE -> "Update Tersedia!"
                        AppUpdater.Status.UP_TO_DATE -> "Aplikasi Sudah Terbaru"
                        AppUpdater.Status.DOWNLOADING -> "Mengunduh Update…"
                        AppUpdater.Status.READY_TO_INSTALL -> "Siap Di-install"
                        AppUpdater.Status.ERROR -> "Gagal Memeriksa Update"
                        AppUpdater.Status.IDLE -> "Cek Update"
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = QuranColors.TextPrimary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (updateState.status) {
                    AppUpdater.Status.CHECKING, AppUpdater.Status.IDLE -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.5.dp,
                                color = QuranColors.PrimaryAccent
                            )
                            Text(
                                text = "Menghubungi GitHub Release mundiah-art/FihaQuran…",
                                fontSize = 14.sp,
                                color = QuranColors.TextSecondary
                            )
                        }
                    }

                    AppUpdater.Status.AVAILABLE, AppUpdater.Status.UP_TO_DATE -> {
                        val rel = updateState.release
                        Text(
                            text = "Versi terpasang: v${BuildConfig.VERSION_NAME}",
                            fontSize = 13.sp,
                            color = QuranColors.TextSecondary
                        )
                        if (rel != null) {
                            Text(
                                text = "Versi terbaru di GitHub: ${rel.tagName}" +
                                    if (rel.apkSizeBytes > 0) " (${formatMb(rel.apkSizeBytes)})" else "",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (rel.isNewer) QuranColors.PrimaryAccent else QuranColors.TextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Changelog / Catatan Rilis:",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = QuranColors.TextPrimary
                            )
                            Surface(
                                color = Color(0xFFF5F7F9),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 200.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = rel.changelog,
                                        fontSize = 12.5.sp,
                                        color = QuranColors.TextPrimary
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Anda sudah menggunakan versi terbaru FihaQuran.",
                                fontSize = 14.sp,
                                color = QuranColors.TextPrimary
                            )
                        }
                    }

                    AppUpdater.Status.DOWNLOADING -> {
                        val done = updateState.downloadedBytes
                        val total = updateState.totalBytes
                        Text(
                            text = "Mengunduh ${updateState.release?.tagName ?: "APK"}: ${formatMb(done)}" +
                                if (total > 0) " / ${formatMb(total)}" else "",
                            fontSize = 14.sp,
                            color = QuranColors.TextPrimary
                        )
                        if (total > 0) {
                            LinearProgressIndicator(
                                progress = { (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = QuranColors.PrimaryAccent
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = QuranColors.PrimaryAccent
                            )
                        }
                    }

                    AppUpdater.Status.READY_TO_INSTALL -> {
                        Text(
                            text = "File update ${updateState.release?.tagName ?: ""} selesai diunduh. Tekan \"Install Sekarang\" jika jendela instalasi belum terbuka.",
                            fontSize = 14.sp,
                            color = QuranColors.TextPrimary
                        )
                    }

                    AppUpdater.Status.ERROR -> {
                        Text(
                            text = updateState.errorMessage,
                            fontSize = 13.5.sp,
                            color = Color(0xFFD32F2F)
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (updateState.status) {
                AppUpdater.Status.AVAILABLE -> {
                    val rel = updateState.release
                    if (rel != null) {
                        Button(
                            onClick = { onDownloadUpdate(rel) },
                            colors = ButtonDefaults.buttonColors(containerColor = QuranColors.PrimaryAccent),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text("Update Sekarang")
                        }
                    }
                }
                AppUpdater.Status.UP_TO_DATE -> {
                    val rel = updateState.release
                    if (rel != null && rel.apkDownloadUrl.isNotEmpty()) {
                        TextButton(onClick = { onDownloadUpdate(rel) }) {
                            Text("UNDUH ULANG", color = QuranColors.PrimaryAccent)
                        }
                    }
                }
                AppUpdater.Status.READY_TO_INSTALL -> {
                    val file = updateState.apkFile
                    if (file != null) {
                        Button(
                            onClick = { onInstallReadyUpdate(file) },
                            colors = ButtonDefaults.buttonColors(containerColor = QuranColors.PrimaryAccent),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text("Install Sekarang")
                        }
                    }
                }
                AppUpdater.Status.ERROR -> {
                    TextButton(onClick = onRetryCheck) {
                        Text("COBA LAGI", color = QuranColors.PrimaryAccent)
                    }
                }
                else -> {}
            }
        },
        dismissButton = {
            if (updateState.status != AppUpdater.Status.DOWNLOADING) {
                TextButton(onClick = onDismiss) {
                    Text("TUTUP", color = QuranColors.TextSecondary)
                }
            }
        }
    )
}

// ============================================================================
// DIALOG PENGATURAN (Dari Menu Titik 3 Pojok Kanan Atas)
// ============================================================================
@Composable
private fun QuranSettingsDialog(
    pageCurlEnabled: Boolean,
    nightMode: Boolean,
    hasPermission: Boolean,
    availablePages: Int,
    downloadState: AssetDownloader.State,
    onTogglePageCurl: (Boolean) -> Unit,
    onToggleNightMode: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onRequestPermission: () -> Unit,
    onStartDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = QuranColors.SurfacePrimary,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    tint = QuranColors.PrimaryAccent
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Pengaturan",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Medium,
                    color = QuranColors.TextPrimary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Toggle Efek Membalik Kertas (Interactive Page Curl)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onTogglePageCurl(!pageCurlEnabled) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoStories,
                        contentDescription = null,
                        tint = QuranColors.PrimaryAccent,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Efek Membalik Kertas",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = QuranColors.TextPrimary
                        )
                        Text(
                            text = "Lipatan kertas 3D interaktif mengikuti tarikan jari seperti membalik buku fisik",
                            fontSize = 12.sp,
                            color = QuranColors.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = pageCurlEnabled,
                        onCheckedChange = onTogglePageCurl,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = QuranColors.PrimaryAccent
                        )
                    )
                }

                HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)

                // 2. Toggle Mode Malam
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleNightMode(!nightMode) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DarkMode,
                        contentDescription = null,
                        tint = QuranColors.IconTint,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mode Malam Mushaf",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = QuranColors.TextPrimary
                        )
                        Text(
                            text = "Latar halaman gelap untuk kenyamanan membaca di malam hari",
                            fontSize = 12.sp,
                            color = QuranColors.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = nightMode,
                        onCheckedChange = onToggleNightMode,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = QuranColors.PrimaryAccent
                        )
                    )
                }

                HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)

                // 3. Cek Pembaruan Aplikasi (GitHub Release + Changelog)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onCheckUpdates() }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = QuranColors.PrimaryAccent,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Cek Update Aplikasi (v${BuildConfig.VERSION_NAME})",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = QuranColors.TextPrimary
                        )
                        Text(
                            text = "Periksa rilis terbaru & changelog dari GitHub serta update langsung",
                            fontSize = 12.sp,
                            color = QuranColors.TextSecondary
                        )
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)

                // 4. Info Penyimpanan Assets Mushaf
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Penyimpanan Halaman Mushaf",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = QuranColors.TextPrimary
                    )
                    Text(
                        text = "Path: ${Storage.pagesDir.absolutePath}",
                        fontSize = 12.sp,
                        color = QuranColors.TextSecondary
                    )
                    Text(
                        text = "Status: $availablePages / ${QuranData.TOTAL_PAGES} halaman terunduh",
                        fontSize = 12.sp,
                        color = if (availablePages == QuranData.TOTAL_PAGES) QuranColors.PrimaryAccent else QuranColors.TextSecondary
                    )

                    if (!hasPermission) {
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onRequestPermission,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Berikan Izin Penyimpanan", color = QuranColors.PrimaryAccent)
                        }
                    } else if (availablePages < QuranData.TOTAL_PAGES &&
                        downloadState.phase != AssetDownloader.Phase.DOWNLOADING &&
                        downloadState.phase != AssetDownloader.Phase.EXTRACTING
                    ) {
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onStartDownload,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Unduh Halaman Mushaf Sekarang", color = QuranColors.PrimaryAccent)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("SELESAI", fontWeight = FontWeight.Medium, color = QuranColors.PrimaryAccent)
            }
        }
    )
}

// ============================================================================
// TAB 0: "SURAT" (Interleaved JuzHeader & SurahItem)
// ============================================================================
@Composable
private fun SuratTabList(
    searchQuery: String,
    onOpenPage: (Int) -> Unit
) {
    val q = searchQuery.trim().lowercase()
    val filteredItems = remember(q) {
        if (q.isEmpty()) {
            QuranData.INTERLEAVED_SURAH_AND_JUZ
        } else {
            val numberQuery = q.toIntOrNull()
            buildList {
                if (numberQuery != null && numberQuery in 1..QuranData.TOTAL_PAGES) {
                    val s = QuranData.surahForPage(numberQuery)
                    add(
                        QuranListItem.JuzHeader(
                            juzNumber = QuranData.juzForPage(numberQuery),
                            title = "Buka Halaman $numberQuery (Surat ${s.name} • Juz' ${QuranData.juzForPage(numberQuery)})",
                            page = numberQuery
                        )
                    )
                }
                QuranData.SURAHS.filter { surah ->
                    surah.number.toString() == q ||
                        surah.name.lowercase().contains(q) ||
                        surah.translation.lowercase().contains(q) ||
                        surah.page.toString() == q
                }.forEach { add(it) }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(QuranColors.SurfacePrimary)
    ) {
        items(
            items = filteredItems,
            key = { item ->
                when (item) {
                    is QuranListItem.JuzHeader -> "juz_${item.juzNumber}_${item.page}_${item.title}"
                    is QuranListItem.SurahItem -> "surah_${item.number}"
                }
            }
        ) { item ->
            when (item) {
                is QuranListItem.JuzHeader -> JuzHeaderRow(
                    item = item,
                    onClick = { onOpenPage(item.page) }
                )
                is QuranListItem.SurahItem -> SurahItemRow(
                    item = item,
                    onClick = { onOpenPage(item.page) }
                )
            }
        }
    }
}

// ============================================================================
// TAB 1: "JUZ'" (30 Juz beserta daftar surat di setiap Juz)
// ============================================================================
@Composable
private fun JuzTabList(
    searchQuery: String,
    onOpenPage: (Int) -> Unit
) {
    val q = searchQuery.trim().lowercase()
    val juzItems = remember(q) {
        if (q.isEmpty()) {
            QuranData.JUZ_HEADERS
        } else {
            QuranData.JUZ_HEADERS.filter {
                it.title.lowercase().contains(q) ||
                    it.juzNumber.toString() == q ||
                    it.page.toString() == q
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(QuranColors.SurfacePrimary)
    ) {
        items(
            items = juzItems,
            key = { "juz_only_${it.juzNumber}" }
        ) { juz ->
            val startSurah = QuranData.surahForPage(juz.page)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(QuranColors.SurfacePrimary)
                    .clickable { onOpenPage(juz.page) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = juz.juzNumber.toString(),
                        modifier = Modifier.width(40.dp),
                        fontSize = 18.sp,
                        color = QuranColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = juz.title,
                            fontSize = 16.sp,
                            color = QuranColors.TextPrimary
                        )
                        Text(
                            text = "Mulai di Surat ${startSurah.name} (${startSurah.translation})",
                            modifier = Modifier.padding(top = 2.dp),
                            fontSize = 13.sp,
                            color = QuranColors.TextSecondary
                        )
                    }

                    Text(
                        text = juz.page.toString(),
                        fontSize = 14.sp,
                        color = QuranColors.TextSecondary,
                        textAlign = TextAlign.End
                    )
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = QuranColors.DividerColor
                )
            }
        }
    }
}

// ============================================================================
// TAB 2: "PENANDA" (Terakhir Dibaca & Daftar Bookmark)
// ============================================================================
@Composable
private fun PenandaTabList(
    lastReadPage: Int,
    bookmarks: List<Int>,
    onOpenPage: (Int) -> Unit,
    onRemoveBookmark: (Int) -> Unit
) {
    val lastReadSurah = QuranData.surahForPage(lastReadPage)
    val lastReadJuz = QuranData.juzForPage(lastReadPage)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(QuranColors.SurfacePrimary)
    ) {
        item(key = "header_last_read") {
            JuzHeaderRow(
                item = QuranListItem.JuzHeader(0, "Terakhir Dibaca", lastReadPage),
                onClick = { onOpenPage(lastReadPage) }
            )
        }

        item(key = "item_last_read") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(QuranColors.SurfacePrimary)
                    .clickable { onOpenPage(lastReadPage) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.width(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MenuBook,
                            contentDescription = null,
                            tint = QuranColors.PrimaryAccent
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Surat ${lastReadSurah.name} (${lastReadSurah.translation})",
                            fontSize = 16.sp,
                            color = QuranColors.TextPrimary
                        )
                        Text(
                            text = "Halaman $lastReadPage • Juz' $lastReadJuz",
                            modifier = Modifier.padding(top = 2.dp),
                            fontSize = 13.sp,
                            color = QuranColors.TextSecondary
                        )
                    }
                    Text(
                        text = lastReadPage.toString(),
                        fontSize = 14.sp,
                        color = QuranColors.TextSecondary
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)
            }
        }

        item(key = "header_bookmarks") {
            JuzHeaderRow(
                item = QuranListItem.JuzHeader(0, "Penanda Halaman (${bookmarks.size})", bookmarks.size),
                showPageNumber = false
            )
        }

        if (bookmarks.isEmpty()) {
            item(key = "empty_bookmarks") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        tint = QuranColors.InactiveTabText,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Belum ada penanda halaman",
                        fontSize = 15.sp,
                        color = QuranColors.TextPrimary
                    )
                    Text(
                        text = "Ketuk ikon penanda di pojok kanan atas saat membaca mushaf untuk menyimpan halaman.",
                        fontSize = 13.sp,
                        color = QuranColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        } else {
            items(
                items = bookmarks,
                key = { "bm_$it" }
            ) { page ->
                val surah = QuranData.surahForPage(page)
                val juz = QuranData.juzForPage(page)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(QuranColors.SurfacePrimary)
                        .clickable { onOpenPage(page) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bookmark,
                                contentDescription = null,
                                tint = QuranColors.PrimaryAccent
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Surat ${surah.name} (${surah.translation})",
                                fontSize = 16.sp,
                                color = QuranColors.TextPrimary
                            )
                            Text(
                                text = "Halaman $page • Juz' $juz",
                                modifier = Modifier.padding(top = 2.dp),
                                fontSize = 13.sp,
                                color = QuranColors.TextSecondary
                            )
                        }
                        Text(
                            text = page.toString(),
                            fontSize = 14.sp,
                            color = QuranColors.TextSecondary,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        IconButton(onClick = { onRemoveBookmark(page) }) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Hapus penanda",
                                tint = QuranColors.TextSecondary
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)
                }
            }
        }
    }
}

// ============================================================================
// ITEM LAYOUTS (Exact Specification)
// ============================================================================
@Composable
fun JuzHeaderRow(
    item: QuranListItem.JuzHeader,
    showPageNumber: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(QuranColors.SectionHeader)
            .let { mod -> if (onClick != null) mod.clickable(onClick = onClick) else mod }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = item.title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = QuranColors.TextPrimary
        )
        if (showPageNumber) {
            Text(
                text = item.page.toString(),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = QuranColors.TextPrimary
            )
        }
    }
}

@Composable
fun SurahItemRow(
    item: QuranListItem.SurahItem,
    onClick: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(QuranColors.SurfacePrimary)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.number.toString(),
                modifier = Modifier.width(40.dp),
                fontSize = 18.sp,
                color = QuranColors.TextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Surat ${item.name} (${item.translation})",
                    fontSize = 16.sp,
                    color = QuranColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.type} - ${item.ayahCount} ayat",
                    modifier = Modifier.padding(top = 2.dp),
                    fontSize = 13.sp,
                    color = QuranColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = item.page.toString(),
                fontSize = 14.sp,
                color = QuranColors.TextSecondary,
                textAlign = TextAlign.End
            )
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = QuranColors.DividerColor
        )
    }
}

// ============================================================================
// ASSET DOWNLOAD BANNER & DIALOGS
// ============================================================================
@Composable
private fun AssetSetupBanner(
    hasPermission: Boolean,
    availablePages: Int,
    downloadState: AssetDownloader.State,
    onRequestPermission: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit
) {
    Surface(
        color = Color(0xFFE3F2FD),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (!hasPermission) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = QuranColors.PrimaryAccent
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Izin Penyimpanan (/sdcard/FihaQuran)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = QuranColors.TextPrimary
                        )
                        Text(
                            text = "Diperlukan agar 604 halaman mushaf tersimpan permanen di memori internal.",
                            fontSize = 12.sp,
                            color = QuranColors.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = QuranColors.PrimaryAccent),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text("Izinkan", fontSize = 13.sp)
                    }
                }
            } else {
                val isRunning = downloadState.phase == AssetDownloader.Phase.DOWNLOADING ||
                    downloadState.phase == AssetDownloader.Phase.EXTRACTING

                if (isRunning) {
                    val statusText = if (downloadState.phase == AssetDownloader.Phase.DOWNLOADING) {
                        if (downloadState.done == 0L) "Menghubungkan ke GitHub Release…"
                        else "Mengunduh Mushaf: ${formatMb(downloadState.done)}" +
                            if (downloadState.total > 0) " / ${formatMb(downloadState.total)}" else ""
                    } else {
                        "Mengekstrak halaman: ${downloadState.done} / ${downloadState.total}"
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = QuranColors.TextPrimary
                        )
                        TextButton(onClick = onCancelDownload) {
                            Text("Batal", fontSize = 12.sp, color = QuranColors.PrimaryAccent)
                        }
                    }

                    if (downloadState.total > 0) {
                        LinearProgressIndicator(
                            progress = { (downloadState.done.toFloat() / downloadState.total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = QuranColors.PrimaryAccent
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = QuranColors.PrimaryAccent
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = null,
                            tint = QuranColors.PrimaryAccent
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Unduh Halaman Mushaf ($availablePages / 604)",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = QuranColors.TextPrimary
                            )
                            val subtitle = if (downloadState.phase == AssetDownloader.Phase.ERROR) {
                                "Gagal: ${downloadState.message}"
                            } else {
                                "Unduh 604 halaman (~58 MB) ke /sdcard/FihaQuran/pages"
                            }
                            Text(
                                text = subtitle,
                                fontSize = 12.sp,
                                color = if (downloadState.phase == AssetDownloader.Phase.ERROR) Color(0xFFD32F2F) else QuranColors.TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onStartDownload,
                            colors = ButtonDefaults.buttonColors(containerColor = QuranColors.PrimaryAccent),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text("Unduh", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = QuranColors.DividerColor)
}

@Composable
private fun GoToPageDialog(
    initialPage: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var text by remember { mutableStateOf(initialPage.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = QuranColors.SurfacePrimary,
        title = {
            Text("Lompat ke Halaman", fontSize = 18.sp, color = QuranColors.TextPrimary)
        },
        text = {
            Column {
                Text(
                    text = "Masukkan nomor halaman mushaf (1 – ${QuranData.TOTAL_PAGES}):",
                    fontSize = 14.sp,
                    color = QuranColors.TextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter { ch -> ch.isDigit() } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            val p = text.toIntOrNull()
                            if (p != null && p in 1..QuranData.TOTAL_PAGES) onConfirm(p)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val p = text.toIntOrNull()
                    if (p != null && p in 1..QuranData.TOTAL_PAGES) onConfirm(p)
                }
            ) {
                Text("BUKA", color = QuranColors.PrimaryAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("BATAL", color = QuranColors.TextSecondary)
            }
        }
    )
}

@Preview(showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
fun QuranMainScreenPreview() {
    MaterialTheme {
        QuranMainScreen()
    }
}
