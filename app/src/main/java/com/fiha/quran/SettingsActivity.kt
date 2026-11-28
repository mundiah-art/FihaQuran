package com.fiha.quran

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Halaman Pengaturan Penuh (Full-Screen Activity) menggantikan popup dialog mengambang.
 */
class SettingsActivity : ComponentActivity(), AssetDownloader.Listener {

    private lateinit var prefs: Prefs
    private var pageCurlEnabled by mutableStateOf(true)
    private var nightMode by mutableStateOf(false)
    private var hasPermission by mutableStateOf(false)
    private var availablePages by mutableIntStateOf(0)
    private var highlightedPagesCount by mutableIntStateOf(0)
    private var downloadState by mutableStateOf(AssetDownloader.state)
    private var updateState by mutableStateOf(AppUpdater.UpdateState())
    private var showUpdateDialog by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        refreshState()

        setContent {
            MaterialTheme {
                FullScreenSettingsView(
                    pageCurlEnabled = pageCurlEnabled,
                    nightMode = nightMode,
                    hasPermission = hasPermission,
                    availablePages = availablePages,
                    highlightedPagesCount = highlightedPagesCount,
                    downloadState = downloadState,
                    onBack = { finish() },
                    onTogglePageCurl = { enabled ->
                        prefs.pageCurlEnabled = enabled
                        pageCurlEnabled = enabled
                    },
                    onToggleNightMode = { enabled ->
                        prefs.nightMode = enabled
                        nightMode = enabled
                    },
                    onCheckUpdates = {
                        showUpdateDialog = true
                        AppUpdater.checkForUpdates(BuildConfig.VERSION_NAME) { st ->
                            updateState = st
                        }
                    },
                    onRequestPermission = { requestStoragePermission() },
                    onStartDownload = {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        AssetDownloader.start(BuildConfig.ASSETS_URL)
                        downloadState = AssetDownloader.state
                    },
                    onCancelDownload = { AssetDownloader.cancel() }
                )

                if (showUpdateDialog) {
                    AppUpdateDialog(
                        updateState = updateState,
                        onDownloadUpdate = { rel ->
                            AppUpdater.downloadAndInstall(this@SettingsActivity, rel) { st ->
                                updateState = st
                            }
                        },
                        onInstallReadyUpdate = { file ->
                            AppUpdater.installApk(this@SettingsActivity, file)
                        },
                        onRetryCheck = {
                            AppUpdater.checkForUpdates(BuildConfig.VERSION_NAME) { st ->
                                updateState = st
                            }
                        },
                        onDismiss = {
                            if (updateState.status != AppUpdater.Status.DOWNLOADING) {
                                showUpdateDialog = false
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AssetDownloader.listener = this
        refreshState()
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
        pageCurlEnabled = prefs.pageCurlEnabled
        nightMode = prefs.nightMode
        hasPermission = Storage.hasPermission(this)
        availablePages = if (hasPermission) Storage.availableCount() else 0
        highlightedPagesCount = if (hasPermission) HighlightManager.listHighlightedPages().size else 0
        downloadState = AssetDownloader.state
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullScreenSettingsView(
    pageCurlEnabled: Boolean,
    nightMode: Boolean,
    hasPermission: Boolean,
    availablePages: Int,
    highlightedPagesCount: Int,
    downloadState: AssetDownloader.State,
    onBack: () -> Unit,
    onTogglePageCurl: (Boolean) -> Unit,
    onToggleNightMode: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onRequestPermission: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit
) {
    Scaffold(
        containerColor = QuranColors.SurfacePrimary,
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Kembali",
                                tint = QuranColors.IconTint
                            )
                        }
                    },
                    title = {
                        Text(
                            text = "Pengaturan",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Normal,
                            color = QuranColors.TextPrimary
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = QuranColors.SurfacePrimary
                    )
                )
                HorizontalDivider(thickness = 1.dp, color = QuranColors.DividerColor)
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .background(QuranColors.SurfacePrimary)
        ) {
            // ==================== SEKSI 1: TAMPILAN & PEMBACA MUSHAF ====================
            SettingsSectionHeader("TAMPILAN & PEMBACA MUSHAF")

            // 1. Toggle Efek Membalik Kertas (Interactive Page Curl)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTogglePageCurl(!pageCurlEnabled) }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoStories,
                    contentDescription = null,
                    tint = QuranColors.PrimaryAccent,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Efek Membalik Kertas (3D Page Curl)",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = QuranColors.TextPrimary
                    )
                    Text(
                        text = "Lipatan lembaran kertas interaktif mengikuti jari dengan bayangan buku fisik. Matikan untuk geser datar standar.",
                        fontSize = 13.sp,
                        color = QuranColors.TextSecondary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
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

            // 2. Toggle Mode Malam Mushaf
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleNightMode(!nightMode) }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.DarkMode,
                    contentDescription = null,
                    tint = QuranColors.IconTint,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Mode Malam Mushaf",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = QuranColors.TextPrimary
                    )
                    Text(
                        text = "Latar belakang halaman gelap dengan teks terang agar mata tidak cepat lelah di tempat redup.",
                        fontSize = 13.sp,
                        color = QuranColors.TextSecondary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = nightMode,
                    onCheckedChange = onToggleNightMode,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = QuranColors.PrimaryAccent
                    )
                )
            }

            // ==================== SEKSI 2: HAFALAN & STABILO KUAS ====================
            SettingsSectionHeader("STABILO KUAS & CATATAN HAFALAN")

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Brush,
                    contentDescription = null,
                    tint = QuranColors.PrimaryAccent,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Stabilo Kuas Organik Sekali Sapu",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = QuranColors.TextPrimary
                    )
                    Text(
                        text = "Ketuk ikon kuas di atas layar baca, lalu sapu sekali pada kalimat ayat yang mirip (mutasyabihat) atau sulit.\n" +
                            "• Halaman bertanda stabilo: $highlightedPagesCount halaman\n" +
                            "• Lokasi file: ${HighlightManager.highlightsDir.absolutePath}",
                        fontSize = 13.sp,
                        color = QuranColors.TextSecondary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }

            // ==================== SEKSI 3: PENYIMPANAN ASSETS MUSHAF ====================
            SettingsSectionHeader("PENYIMPANAN HALAMAN MUSHAF")

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = QuranColors.IconTint,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Status Halaman: $availablePages / ${QuranData.TOTAL_PAGES} Halaman",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Normal,
                            color = QuranColors.TextPrimary
                        )
                        Text(
                            text = "Path: ${Storage.pagesDir.absolutePath}\nFolder publik ini tetap aman walau aplikasi di-uninstall.",
                            fontSize = 13.sp,
                            color = QuranColors.TextSecondary,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }

                val isDownloading = downloadState.phase == AssetDownloader.Phase.DOWNLOADING ||
                    downloadState.phase == AssetDownloader.Phase.EXTRACTING

                if (!hasPermission) {
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = QuranColors.PrimaryAccent),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Berikan Izin Penyimpanan")
                    }
                } else if (isDownloading) {
                    val label = if (downloadState.phase == AssetDownloader.Phase.DOWNLOADING) {
                        "Mengunduh: ${formatMb(downloadState.done)}" +
                            if (downloadState.total > 0) " / ${formatMb(downloadState.total)}" else ""
                    } else {
                        "Mengekstrak: ${downloadState.done} / ${downloadState.total} halaman"
                    }
                    Text(label, fontSize = 13.sp, color = QuranColors.PrimaryAccent)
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
                    OutlinedButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Batalkan Unduhan", color = QuranColors.TextPrimary)
                    }
                } else if (availablePages < QuranData.TOTAL_PAGES) {
                    Button(
                        onClick = onStartDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = QuranColors.PrimaryAccent),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unduh 604 Halaman Mushaf (~58 MB)")
                    }
                } else {
                    OutlinedButton(
                        onClick = onStartDownload,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = QuranColors.PrimaryAccent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Periksa / Unduh Ulang Assets Mushaf", color = QuranColors.PrimaryAccent)
                    }
                }
            }

            // ==================== SEKSI 4: PEMBARUAN APLIKASI ====================
            SettingsSectionHeader("PEMBARUAN & TENTANG APLIKASI")

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCheckUpdates() }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    tint = QuranColors.PrimaryAccent,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Cek Update Aplikasi",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = QuranColors.TextPrimary
                    )
                    Text(
                        text = "Versi terpasang: v${BuildConfig.VERSION_NAME} (Kode ${BuildConfig.VERSION_CODE})\nKetuk untuk memeriksa rilis terbaru & changelog dari GitHub.",
                        fontSize = 13.sp,
                        color = QuranColors.TextSecondary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(QuranColors.SectionHeader)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = QuranColors.TextPrimary
        )
    }
}
