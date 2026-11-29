# FihaQuran

Aplikasi Al-Qur'an (**Mushaf Madinah 604 halaman, 15 baris standar hafalan**) untuk Android yang dirancang khusus untuk kenyamanan tilawah dan kemudahan para penghafal Al-Qur'an (*Huffaz*).

Gambar halaman dan data stabilo disimpan di penyimpanan publik:

```text
/sdcard/FihaQuran/
├── pages/          # Halaman Mushaf Madinah Classic (1405H) (page001.png ... page604.png)
├── v2_1421h/pages/ # Halaman Mushaf Madinah V2 (1421H) (page001.png ... page604.png)
└── highlights/     # Data coretan stabilo kuas organik per halaman
```

Folder ini **tetap aman walau aplikasi di-uninstall atau di-update**, sehingga tidak perlu mengunduh ulang halaman mushaf dan tanda stabilo hafalan tidak pernah hilang.

---

## 🌟 Keunggulan FihaQuran Dibanding Aplikasi Al-Qur'an Lain

### 1. 🖌️ Stabilo Kuas Organik Sekali Sapu (*Single-Stroke Guided Brush*)
- **Sekali Sapu Langsung Rapi:** Cukup sapu jari sekali saja pada potongan kalimat atau kata yang sulit/rawan lupa. Kuas otomatis meratakan tinggi dan jalurnya mengikuti baris kaligrafi mushaf dengan tekstur stabilo organik (4 pilihan warna: **Kuning, Hijau, Biru, Merah Muda**).
- **Palet Kuas Melayang (*Floating Brush Pill*):** Palet stabilo berbentuk kapsul ramping 1 baris yang bisa digeser bebas dengan jari atau dipindah ke atas/bawah layar (`⇅`), sehingga tidak pernah menutupi baris ayat yang sedang dicoret.

### 2. 🔍 Deteksi Otomatis Ayat Mirip (*Mutasyabihat*) Sesuai Frasa yang Distabilo
- **100% Offline & Instan:** Begitu Anda menstabilo sebuah kalimat lalu mengetuk coretan tersebut, otomatis muncul daftar **Ayat Mirip (Mutasyabihat)** yang beririsan tepat dengan kata/frasa yang Anda tandai.
- **Sorot Kata Merah & Loncat Halaman:** Kata-kata yang sama/mirip otomatis diberi **warna merah** di dalam teks Arab berfont *Amiri Quran*, lengkap dengan nama surat, nomor ayat, nomor halaman, dan tombol untuk langsung melompat ke halaman ayat yang mirip tersebut.

### 3. 📖 Dua Pilihan Edisi Mushaf Madinah Resmi (Classic 1405H & V2 1421H)
- **Classic (1405H):** Mushaf Madinah klasik yang sangat familiar bagi para penghafal.
- **V2 1421H Madani (KFGQPC):** Cetakan baru Kompleks Percetakan Al-Qur'an Raja Fahd dengan **bingkai kepala surah hijau zamrud (`#004D40`)** dan **lingkaran nomor ayat hijau sage (`#E0F2F1`)** yang sejuk di mata, lengkap dengan pratinjau perbandingan langsung (Halaman 604) dan konfirmasi unduh paket penuh.

### 4. 📄 Efek Membalik Kertas 3D (*Interactive 3D Page Curl*) Bebas Jitter
- Sensasi membuka lembaran mushaf fisik dengan lipatan kertas 3D dan bayangan dinamis yang mengikuti jari secara *real-time*.
- Tersedia juga tombol cepat di bar atas pembaca untuk berganti ke **Mode Geser Standar (*Swipe*)**.

### 5. 🔢 Penomoran Halaman Khusus Penghafal (*1–20 per Juz*)
- Di bagian bawah setiap halaman mushaf, selain menampilkan nomor halaman total (`١` – `٦٠٤`), FihaQuran juga menampilkan **urutan halaman di dalam Juz (`١ / ٢٠` s.d. `٢٠ / ٢٠`)**, dengan Surat Al-Fatihah (Hal. 1) sebagai `٠ / ٢٠` sehingga halaman Juz 1 (Al-Baqarah hal. 2–21) pas bernomor `1–20` seperti mushaf pojok standar tahfiz.

### 6. 🌙 Mode Malam (*Dark Mode*) Penuh & Seragam
- Mode gelap menyeluruh mulai dari daftar Surat, Juz', Penanda, halaman Pengaturan, Popup Mutasyabihat, hingga lembar halaman Mushaf agar mata tidak cepat lelah saat membaca di tempat redup.

### 7. ⚡ Ringan, 100% Gratis, Tanpa Iklan & Bisa Update Sendiri
- **Buka Instan (`0 ms`):** Tanpa *splash screen* lama, tanpa iklan, tanpa pelacak, dan tanpa perlu login akun.
- **In-App Updater Otomatis:** Mengecek pembaruan langsung dari GitHub Release di latar belakang, menampilkan *Changelog* Bahasa Indonesia, serta mengunduh dan menginstal pembaruan APK langsung dari dalam aplikasi.

---

## 📦 Unduh APK

APK rilis terbaru dapat diunduh langsung melalui halaman **[GitHub Releases](https://github.com/mundiah-art/FihaQuran/releases/latest)**.

---

## 🗂️ Struktur Proyek

```text
app/src/main/java/com/fiha/quran/
├── MainActivity.kt         # Daftar Surat, Juz', Penanda & Stabilo, Pencarian, In-App Update
├── ReaderActivity.kt       # Layar pembaca mushaf, mode stabilo kuas, & navigasi halaman
├── PageCurlReader.kt       # Engine animasi lipatan kertas 3D (Interactive Page Curl)
├── QpcV2PageRenderer.kt    # Renderer & pengunduh paket penuh Mushaf Madinah V2 (1421H)
├── HighlightManager.kt     # Engine stabilo kuas organik & penyimpanan coretan
├── StrokeVerseMapper.kt    # Pemetaan posisi coretan stabilo ke baris, kata, dan ayat
├── MutashabihatEngine.kt   # Pencarian & pencocokan frasa ayat mirip (Mutasyabihat) offline
├── QuranTextRepository.kt  # Repositori teks Al-Qur'an Utsmani & pemetaan halaman/ayat
├── StrokeInfoUi.kt         # Bottom Sheet detail ayat yang distabilo & daftar Mutasyabihat
├── SettingsActivity.kt     # Pengaturan pembaca, pemilih tipe halaman (Classic / V2), & profil
├── AssetDownloader.kt      # Pengunduh (mendukung resume) + ekstraktor zip halaman mushaf
├── AppUpdater.kt           # Pemeriksa & penginstal update otomatis dari GitHub Releases
├── Storage.kt              # Manajemen path penyimpanan publik /sdcard/FihaQuran
├── QuranData.kt            # Data 114 Surah & 30 Juz beserta halaman awalnya
└── Prefs.kt                # Penyimpanan preferensi halaman terakhir, mode malam, & penanda
```

---

## 👨‍💻 Pembuat Aplikasi
**M. Maimun Murod** — Pengembang FihaQuran
