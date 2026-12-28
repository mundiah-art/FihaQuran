### Update Penting — Apa yang Baru di FihaQuran v1.9.0

• **📖 Balik Halaman Jauh Lebih Lancar & Responsif (Sekali Geser Langsung Kebalik)**:
  Perbaikan menyeluruh pada responsivitas gestur balik halaman (*Page Curl*): geseran dari tepi maupun tengah layar kini langsung berpindah dalam 1× tarikan, animasi bisa langsung dilanjutkan saat membalik beberapa halaman beruntun tanpa sentuhan terbuang, serta penghapusan alokasi berulang di Canvas agar animasi tetap mulus 60–120fps.
• **📚 Referensi Mutasyabihat Kini Memakai 9 Kitab Klasik + Rujukan Huffaz**:
  Panel **Ayat Mirip (Mutasyabihat)** kini merujuk pada **9 kitab klasik mutasyabihat** (*al-Abbad, al-Kisa'i, Hidayatul Murtab, Fathurrahman, Durratut Tanzil, Milak at-Ta'wil, Kasyful Ma'ani, al-Kirmani, al-Buhairi*) beserta **Rujukan Kitab Huffaz**, didukung database SQLite terindeks (`mutashabihat.db`) yang jauh lebih cepat dan hemat RAM, lengkap dengan **Mode Full Mutasyabihat** (ketuk langsung ayat bertanda di halaman mushaf).
• **✨ Tampilan Mushaf Lebih Bersih & Estetis**:
  Tombol toggle **Mode Full Mutasyabihat** kini disatukan rapi sebagai ikon kompak di Top Bar (tidak lagi melayang permanen di atas mushaf), sehingga saat membaca halaman mushaf tampil bersih penuh layaknya mushaf cetak.
• **⚡ Optimasi Performa, Memori & Keamanan Data**:
  - Menghapus operasi baca disk sinkron di UI thread saat menggulir, membalik halaman, dan menggunakan slider Juz.
  - Caching poligon kuas stabilo organik, *DashPathEffect*, dan bayangan jilidan buku untuk menekan beban CPU/GC saat animasi.
  - Penyimpanan coretan stabilo kini memakai *atomic write* (`.tmp` → `renameTo`) agar lebih aman dari korup, serta penghematan RAM hingga 4× pada analisis tata letak halaman.
