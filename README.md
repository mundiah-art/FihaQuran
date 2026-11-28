# FihaQuran

Aplikasi Al-Qur'an (Mushaf Madinah 604 halaman) untuk Android. Ditulis dengan Kotlin murni, **tanpa AndroidX/Compose**, jadi APK-nya sangat kecil.

Gambar halaman **tidak dimasukkan ke APK**. Saat pertama dibuka, aplikasi mengunduhnya ke:

```
/sdcard/FihaQuran/pages/page001.png ... page604.png
```

Folder ini tetap ada walau aplikasi di-uninstall, jadi tidak perlu unduh ulang.

## Fitur
- Baca per halaman: geser **ke kanan** untuk halaman berikutnya (arah baca mushaf)
- Daftar Surah, Juz, dan Tanda (bookmark)
- Otomatis lanjut dari halaman terakhir dibaca
- Mode malam (warna dibalik)
- Ketuk layar untuk menyembunyikan atau menampilkan bar (layar penuh)
- Unduhan assets bisa dilanjutkan bila terputus

## Cara pakai (lewat GitHub)

### 1. Push ke GitHub
Buat repo kosong `FihaQuran` di GitHub, lalu dari Termux:

```bash
cd ~/FihaQuran
git init -b main
git add .
git commit -m "Initial FihaQuran"
git remote add origin https://github.com/USERNAME/FihaQuran.git
git push -u origin main
```

### 2. Generate assets (sekali saja)
Buka tab **Actions → Generate Quran Assets → Run workflow**.
Workflow ini menjalankan generator [quran/quran.com-images](https://github.com/quran/quran.com-images), lalu membuat Release bertag `quran-assets` berisi `quran-pages.zip`.

### 3. Ambil APK
Workflow **Build APK** jalan otomatis setiap kali ada push ke `main`. APK-nya ada di halaman run tersebut, bagian **Artifacts**.
Kalau ingin APK masuk ke Release, buat tag:

```bash
git tag v1.0.0 && git push origin v1.0.0
```

URL assets diisi otomatis sesuai nama repo (`github.com/<owner>/<repo>/releases/download/quran-assets/quran-pages.zip`).

### 4. (Disarankan) Keystore tetap
Tanpa keystore, APK ditandatangani *debug key* yang **berubah tiap build**, sehingga update harus uninstall dulu (assets di `/sdcard/FihaQuran` tetap aman). Supaya bisa update langsung:

```bash
keytool -genkeypair -v -keystore fiha.jks -alias fiha -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 fiha.jks   # salin hasilnya
```

Lalu isi di **Settings → Secrets and variables → Actions**: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Assets manual (alternatif)
Kalau generator gagal, salin 604 gambar halaman mushaf apa saja ke `/sdcard/FihaQuran/pages/` dengan nama `page001.png` – `page604.png`, lalu tekan **Cek ulang** di aplikasi.
Bisa juga upload zip sendiri ke Release `quran-assets` dengan nama `quran-pages.zip`. Nama file di dalam zip boleh apa saja asal mengandung nomor halaman, misalnya `1.png` atau `page_001.png`.

## Struktur
```
app/src/main/java/com/fiha/quran/
├── MainActivity.kt     # izin penyimpanan + unduh assets
├── ReaderActivity.kt   # pembaca halaman
├── IndexActivity.kt    # daftar Surah / Juz / Tanda
├── AssetDownloader.kt  # unduh (resume) + ekstrak zip
├── Storage.kt          # path /sdcard/FihaQuran
├── QuranData.kt        # nama surah, halaman awal surah & juz
├── Prefs.kt            # halaman terakhir, mode malam, tanda
└── Ui.kt
```
