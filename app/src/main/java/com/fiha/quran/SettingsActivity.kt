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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Person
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Halaman Pengaturan Penuh (Full-Screen Activity) lengkap dengan:
 * - Pengaturan Pembaca Mushaf (Efek Membalik Kertas 3D & Mode Malam)
 * - Status Stabilo Kuas & Penyimpanan Assets Mushaf
 * - Cek Update Aplikasi dari GitHub Release
 * - Profil Pembuat Aplikasi (M. Maimun Murod) dengan Logo Platform (Saweria, Facebook, WhatsApp)
 * - Lisensi & Kredit Sumber Data Terbuka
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
                    onCancelDownload = { AssetDownloader.cancel() },
                    onOpenExternalUrl = { url -> openExternalLink(url) }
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

    private fun openExternalLink(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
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
    onCancelDownload: () -> Unit,
    onOpenExternalUrl: (String) -> Unit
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
            SettingsSectionHeader("STABILO KUAS & DETEKSI MUTASYABIHAT")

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
                        text = "Stabilo Kuas Organik & Ayat Mirip",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = QuranColors.TextPrimary
                    )
                    Text(
                        text = "Sapu sekali pada kalimat ayat untuk menandai dan melihat daftar ayat lain yang mirip (Mutasyabihat).\n" +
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
            SettingsSectionHeader("PEMBARUAN APLIKASI")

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

            // ==================== SEKSI 5: PROFIL PEMBUAT APLIKASI (AUTHOR) ====================
            SettingsSectionHeader("PEMBUAT APLIKASI & KONTAK")

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background( Color(0xFFE3F2FD)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = null,
                            tint = QuranColors.PrimaryAccent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "M. Maimun Murod",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = QuranColors.TextPrimary
                        )
                        Text(
                            text = "Pengembang FihaQuran • Hubungi atau dukung melalui platform di bawah ini:",
                            fontSize = 12.5.sp,
                            color = QuranColors.TextSecondary,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }

                // 3 Tombol Logo Platform (Tanpa menampilkan URL mentah atau nomor langsung)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Logo Saweria
                    PlatformLogoCard(
                        label = "Saweria",
                        borderColor = Color(0xFFF9A825),
                        bgColor = Color(0xFFFFFDE7),
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenExternalUrl("https://saweria.co/mailadut") }
                    ) {
                        SaweriaLogoIcon(modifier = Modifier.size(32.dp))
                    }

                    // 2. Logo Facebook
                    PlatformLogoCard(
                        label = "Facebook",
                        borderColor = Color(0xFF1877F2),
                        bgColor = Color(0xFFEFF6FF),
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenExternalUrl("https://www.facebook.com/share/1A4M33pJ25/") }
                    ) {
                        FacebookLogoIcon(modifier = Modifier.size(32.dp))
                    }

                    // 3. Logo WhatsApp
                    PlatformLogoCard(
                        label = "WhatsApp",
                        borderColor = Color(0xFF25D366),
                        bgColor = Color(0xFFE8F8EE),
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenExternalUrl("https://wa.me/6281331990503") }
                    ) {
                        WhatsAppLogoIcon(modifier = Modifier.size(32.dp))
                    }
                }
            }

            // ==================== SEKSI 6: LISENSI & SUMBER DATA TERBUKA ====================
            SettingsSectionHeader("LISENSI & SUMBER TERBUKA")

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = QuranColors.IconTint,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LicenseItem(
                            title = "Quran Mutashabihat Data",
                            detail = "Karya Qari Idrees Al-Asim & Waqar144 (github.com/Waqar144/Quran_Mutashabihat_Data) • Lisensi: CC0 1.0 Universal (Public Domain)."
                        )
                        LicenseItem(
                            title = "Mushaf Madinah Page Generator & Text API",
                            detail = "King Fahd Glorious Quran Printing Complex & Quran.com (github.com/quran/quran.com-images) • Open Source."
                        )
                        LicenseItem(
                            title = "Amiri Quran Font",
                            detail = "Khaled Hosny (Amiri Project) • Lisensi: SIL Open Font License 1.1 (OFL-1.1)."
                        )
                        LicenseItem(
                            title = "Android Jetpack Compose & Material 3",
                            detail = "Google / Android Open Source Project • Lisensi: Apache License 2.0."
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = QuranColors.DividerColor)
            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

@Composable
private fun PlatformLogoCard(
    label: String,
    borderColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    logo: @Composable () -> Unit
) {
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, borderColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            logo()
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = QuranColors.TextPrimary,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SaweriaLogoIcon(modifier: Modifier = Modifier) {
    // Logo khas Saweria: Lencana bulat kuning keemasan dengan ikon koin/hati dukungan
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Lingkaran dasar kuning emas Saweria
        drawCircle(
            color = Color(0xFFFAB005),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.5f)
        )
        // Lingkaran aksen dalam
        drawCircle(
            color = Color(0xFFFFD43B),
            radius = w * 0.37f,
            center = Offset(w * 0.5f, h * 0.5f)
        )
        // Huruf 'S' koin Saweria bergaya tebal di tengah
        val sPath = Path().apply {
            moveTo(w * 0.61f, h * 0.35f)
            cubicTo(w * 0.55f, h * 0.27f, w * 0.37f, h * 0.28f, w * 0.37f, h * 0.39f)
            cubicTo(w * 0.37f, h * 0.50f, w * 0.63f, h * 0.49f, w * 0.63f, h * 0.61f)
            cubicTo(w * 0.63f, h * 0.72f, w * 0.44f, h * 0.73f, w * 0.38f, h * 0.64f)
        }
        drawPath(
            path = sPath,
            color = Color(0xFF212529),
            style = Stroke(width = w * 0.105f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun FacebookLogoIcon(modifier: Modifier = Modifier) {
    // Logo resmi Facebook: Lingkaran biru #1877F2 dengan huruf 'f' putih khas
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawCircle(
            color = Color(0xFF1877F2),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.5f)
        )
        val fPath = Path().apply {
            // Batang vertikal + lengkung atas huruf 'f'
            moveTo(w * 0.63f, h * 0.27f)
            lineTo(w * 0.56f, h * 0.27f)
            cubicTo(w * 0.49f, h * 0.27f, w * 0.47f, h * 0.31f, w * 0.47f, h * 0.38f)
            lineTo(w * 0.47f, h * 0.82f)
            // Palang ngang huruf 'f'
            moveTo(w * 0.37f, h * 0.51f)
            lineTo(w * 0.61f, h * 0.51f)
        }
        drawPath(
            path = fPath,
            color = Color.White,
            style = Stroke(width = w * 0.115f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun WhatsAppLogoIcon(modifier: Modifier = Modifier) {
    // Logo resmi WhatsApp: Balon chat hijau #25D366 dengan gagang telepon putih di tengah
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val center = Offset(w * 0.5f, h * 0.48f)
        val r = w * 0.44f

        // Ekor balon chat di kiri bawah
        val tail = Path().apply {
            moveTo(w * 0.14f, h * 0.87f)
            lineTo(w * 0.22f, h * 0.67f)
            lineTo(w * 0.36f, h * 0.79f)
            close()
        }
        drawPath(tail, color = Color(0xFF25D366))
        drawCircle(color = Color(0xFF25D366), radius = r, center = center)

        // Ring putih tipis balon WhatsApp
        drawCircle(
            color = Color.White,
            radius = r * 0.82f,
            center = center,
            style = Stroke(width = w * 0.055f)
        )

        // Lengkungan gagang telepon putih di dalam balon
        val phonePath = Path().apply {
            moveTo(w * 0.38f, h * 0.37f)
            cubicTo(w * 0.35f, h * 0.45f, w * 0.42f, h * 0.57f, w * 0.53f, h * 0.62f)
            cubicTo(w * 0.58f, h * 0.64f, w * 0.62f, h * 0.61f, w * 0.64f, h * 0.57f)
        }
        drawPath(
            path = phonePath,
            color = Color.White,
            style = Stroke(width = w * 0.095f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun LicenseItem(
    title: String,
    detail: String
) {
    Column {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = QuranColors.TextPrimary
        )
        Text(
            text = detail,
            fontSize = 12.5.sp,
            color = QuranColors.TextSecondary,
            modifier = Modifier.padding(top = 1.dp)
        )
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
